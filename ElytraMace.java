package com.imperial.client.modules;

import com.imperial.client.Friends;
import com.imperial.client.ImperialClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Elytra macing loop, with the elytra swap handled for you.
 *
 * Why the swap matters: the mace's smash bonus does not apply while you are gliding. So a dive that ends in a hit
 * with the elytra still on is just a normal hit. This module takes the elytra OFF right before impact and puts it
 * back on afterwards:
 *
 *   DIVE      steer at where the enemy will be, boost with fireworks if slow, hold the mace once close.
 *   SWAPPED   inside "swap distance" it swaps your best chestplate in for the elytra (so you stop gliding and keep
 *             falling at speed), waits until the game says you are no longer gliding, then smashes with the mace.
 *   RELAUNCH  right after the hit it puts the elytra back on and jumps to deploy it again.
 *   CLIMB     boosts back up above the target, then dives again.
 *
 * The hit goes through the normal attack path, so MaceSmash's fake-fall bonus, MaceSwap, Nutcracker and TotemBreak
 * all still fire off it.
 *
 * Needs: elytra worn, a mace in the hotbar, a chestplate anywhere in your inventory (for the swap), and fireworks
 * (offhand or hotbar) if boost is on. With no chestplate to swap to it falls back to hitting while gliding.
 */
public final class ElytraMace extends Module {
    public static double engageRange = 50.0; // start working on an enemy this close
    public static int climbHeight = 30;      // how far above the target to get before diving again
    public static double turnRate = 12.0;    // max degrees turned per tick
    public static boolean boost = true;      // use fireworks for speed
    public static boolean autoAttack = true; // hit the target when in reach
    public static boolean autoSwap = true;   // take the elytra off before the hit, put it back after
    public static int swapDistance = 12;     // start the swap this many blocks out (leave a few ticks for the server)
    private static final double REACH = 3.2;
    private static final List<String> TIERS = List.of("leather", "golden", "chainmail", "copper", "iron", "diamond", "netherite");

    private enum Phase { DIVE, SWAPPED, RELAUNCH, CLIMB }
    private Phase phase = Phase.DIVE;
    private int climbTicks, attackCd, fireCd, notGliding, swapTicks, relaunchTicks, clickCd;
    private boolean jumpForced;
    private int previousSlot = -1;

    public ElytraMace() { super("elytra_mace", "ElytraMace", Category.COMBAT); }
    @Override public boolean persist() { return false; }

    @Override protected void onEnable(Minecraft mc) {
        phase = Phase.DIVE; climbTicks = attackCd = fireCd = notGliding = swapTicks = relaunchTicks = clickCd = 0; jumpForced = false;
    }
    @Override protected void onDisable(Minecraft mc) {
        if (mc != null && mc.options != null && jumpForced) mc.options.keyJump.setDown(false);
        jumpForced = false;
        restoreSlot(mc);
    }

    private void restoreSlot(Minecraft mc) {
        if (mc != null && mc.player != null && previousSlot != -1) {
            mc.player.getInventory().setSelectedSlot(previousSlot);
            if (mc.getConnection() != null) mc.getConnection().send(new ServerboundSetCarriedItemPacket(previousSlot));
        }
        previousSlot = -1;
    }

    // ------------------------------------------------------------------ chest / elytra swapping

    private static boolean wearingElytra(LocalPlayer p) { return p.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA); }

    private static int chestTier(ItemStack s) {
        if (s.isEmpty()) return -1;
        String path = BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();
        if (!path.endsWith("_chestplate")) return -1;
        return Math.max(0, TIERS.indexOf(path.substring(0, path.length() - 11)));
    }

    /** Inventory index (0-35) of your best chestplate, or -1. */
    private static int findChestplate(LocalPlayer p) {
        int best = -1, bestTier = -1;
        for (int i = 0; i < 36; i++) {
            int t = chestTier(p.getInventory().getItem(i));
            if (t > bestTier) { bestTier = t; best = i; }
        }
        return best;
    }

    private static int findElytra(LocalPlayer p) {
        for (int i = 0; i < 36; i++) if (p.getInventory().getItem(i).is(Items.ELYTRA)) return i;
        return -1;
    }

    /** Swaps the chest slot with the item in the given inventory slot: pick it up, swap with worn, put the old piece away. */
    private void swapChest(Minecraft mc, LocalPlayer p, int invIndex) {
        int id = p.inventoryMenu.containerId, slot = invIndex < 9 ? 36 + invIndex : invIndex;
        mc.gameMode.handleInventoryMouseClick(id, slot, 0, ClickType.PICKUP, p);
        mc.gameMode.handleInventoryMouseClick(id, 6, 0, ClickType.PICKUP, p);  // 6 = chest armor slot
        mc.gameMode.handleInventoryMouseClick(id, slot, 0, ClickType.PICKUP, p);
        clickCd = 4;
    }

    // ------------------------------------------------------------------ main loop

    @Override public void onTick(Minecraft mc) {
        var p = mc.player;
        if (p == null || mc.level == null || mc.gameMode == null || mc.getConnection() == null || p.isDeadOrDying()) return;
        if (jumpForced) { mc.options.keyJump.setDown(false); jumpForced = false; }
        if (attackCd > 0) attackCd--;
        if (fireCd > 0) fireCd--;
        if (clickCd > 0) clickCd--;

        Player target = nearest(mc, p);
        if (phase == Phase.SWAPPED) { swapped(mc, p, target); return; }
        if (phase == Phase.RELAUNCH) { relaunch(mc, p); return; }

        if (!p.isFallFlying()) {
            if (++notGliding > 20) restoreSlot(mc);
            return;
        }
        notGliding = 0;
        if (target == null) return;

        double dist = p.distanceTo(target);
        double speed = p.getDeltaMovement().length();

        // --- phase switching ---
        if (phase == Phase.DIVE && nearGround(mc, p) && dist > 8) startClimb();
        if (phase == Phase.CLIMB && (p.getY() >= target.getY() + climbHeight || ++climbTicks > 80)) phase = Phase.DIVE;

        // --- steering ---
        float wantYaw, wantPitch;
        if (phase == Phase.DIVE) {
            double t = Math.min(10.0, dist / Math.max(0.6, speed)); // ticks until we get there
            Vec3 tv = target.getDeltaMovement();
            double tx = target.getX() + tv.x * t, tz = target.getZ() + tv.z * t;
            double ty = target.getY() + target.getBbHeight() * 0.5 + Math.max(0, tv.y) * t;
            double dx = tx - p.getX(), dy = ty - p.getEyeY(), dz = tz - p.getZ();
            wantYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            wantPitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
            wantPitch = Mth.clamp(wantPitch, -60f, 85f);
        } else {
            double dx = target.getX() - p.getX(), dz = target.getZ() - p.getZ();
            wantYaw = (float) Math.toDegrees(Math.atan2(-dx, dz)); // stay lined up while gaining height
            wantPitch = -50f;
        }
        float yawCap = (float) turnRate, pitchCap = (float) (turnRate * 0.8);
        p.setYRot(p.getYRot() + Mth.clamp(Mth.wrapDegrees(wantYaw - p.getYRot()), -yawCap, yawCap));
        p.setXRot(p.getXRot() + Mth.clamp(Mth.wrapDegrees(wantPitch - p.getXRot()), -pitchCap, pitchCap));

        // --- speed ---
        if (boost && fireCd == 0 && (phase == Phase.CLIMB ? speed < 1.4 : speed < 1.0)) useFirework(mc, p);

        // --- weapon, swap, attack ---
        if (phase != Phase.DIVE) return;
        if (dist < 18) holdMace(mc, p);

        boolean canSwap = autoSwap && wearingElytra(p) && findChestplate(p) >= 0;
        if (canSwap) {
            if (dist <= swapDistance && clickCd == 0 && autoAttack) {
                swapChest(mc, p, findChestplate(p)); // elytra off: the gliding stops, the fall (and speed) carries on
                phase = Phase.SWAPPED;
                swapTicks = 0;
            }
            return;
        }
        // no chestplate to swap to: hit while still gliding (no smash bonus, but still a hit)
        if (autoAttack && attackCd == 0 && p.distanceToSqr(target) <= REACH * REACH && p.getMainHandItem().is(Items.MACE)) {
            mc.gameMode.attack(p, target);
            p.swing(InteractionHand.MAIN_HAND);
            attackCd = 6;
            startClimb();
        }
    }

    /** Elytra is off. Wait until you are really not gliding, then smash. */
    private void swapped(Minecraft mc, LocalPlayer p, Player target) {
        swapTicks++;
        holdMace(mc, p);
        if (swapTicks > 50 || p.onGround() || target == null) { enterRelaunch(); return; }
        boolean off = !p.isFallFlying() && !wearingElytra(p);
        if (off && attackCd == 0 && p.distanceToSqr(target) <= REACH * REACH && p.getMainHandItem().is(Items.MACE)) {
            mc.gameMode.attack(p, target); // normal attack path: MaceSmash fake-fall + real fall distance both apply
            p.swing(InteractionHand.MAIN_HAND);
            attackCd = 6;
            enterRelaunch();
        }
    }

    private void enterRelaunch() { phase = Phase.RELAUNCH; relaunchTicks = 0; }

    /** After the hit: elytra back on, then jump in the air to deploy it. */
    private void relaunch(Minecraft mc, LocalPlayer p) {
        if (++relaunchTicks > 120) { phase = Phase.DIVE; return; }
        if (!wearingElytra(p)) {
            if (clickCd > 0) return;
            int e = findElytra(p);
            if (e < 0) { ImperialClient.notify(mc, "ElytraMace: no elytra to put back on"); phase = Phase.DIVE; return; }
            swapChest(mc, p, e);
            return;
        }
        if (p.isFallFlying()) { startClimb(); return; }
        // elytra on but not gliding: tap jump (on the ground it hops, in the air while falling it opens the elytra)
        if (p.onGround() || p.getDeltaMovement().y < 0.0) { mc.options.keyJump.setDown(true); jumpForced = true; }
    }

    private void startClimb() { phase = Phase.CLIMB; climbTicks = 0; }

    private Player nearest(Minecraft mc, LocalPlayer p) {
        Player best = null;
        double bestD = engageRange * engageRange;
        for (Player o : mc.level.players()) {
            if (o == p || o.isSpectator() || !o.isAlive() || Friends.isFriend(o)) continue;
            double d = p.distanceToSqr(o);
            if (d < bestD) { bestD = d; best = o; }
        }
        return best;
    }

    /** Solid ground within 7 blocks straight below you. */
    private static boolean nearGround(Minecraft mc, LocalPlayer p) {
        BlockPos base = p.blockPosition();
        for (int i = 1; i <= 7; i++)
            if (!mc.level.getBlockState(base.below(i)).getCollisionShape(mc.level, base.below(i)).isEmpty()) return true;
        return false;
    }

    private void holdMace(Minecraft mc, LocalPlayer p) {
        if (p.getMainHandItem().is(Items.MACE)) return;
        var inv = p.getInventory();
        for (int i = 0; i < 9; i++) {
            if (!inv.getItem(i).is(Items.MACE)) continue;
            if (previousSlot == -1) previousSlot = inv.getSelectedSlot();
            inv.setSelectedSlot(i); // the game syncs the slot to the server before the next action
            return;
        }
    }

    private void useFirework(Minecraft mc, LocalPlayer p) {
        if (p.getOffhandItem().is(Items.FIREWORK_ROCKET)) {
            mc.gameMode.useItem(p, InteractionHand.OFF_HAND);
            p.swing(InteractionHand.OFF_HAND);
            fireCd = 25;
            return;
        }
        var inv = p.getInventory();
        for (int i = 0; i < 9; i++) {
            if (!inv.getItem(i).is(Items.FIREWORK_ROCKET)) continue;
            int original = inv.getSelectedSlot();
            inv.setSelectedSlot(i);
            mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
            p.swing(InteractionHand.MAIN_HAND);
            inv.setSelectedSlot(original);
            mc.getConnection().send(new ServerboundSetCarriedItemPacket(original));
            fireCd = 25;
            return;
        }
    }
}
