package com.imperial.client.modules;

import com.imperial.client.Friends;
import com.imperial.client.ImperialClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.Random;

/**
 * SpearMaceBot: takes over movement, aim and attacks and fights the nearest non-friend player for you with a
 * spear + mace game plan, like the practice-bot servers. Turn it on, it goes; turn it off and you have the controls back.
 *
 * What it does every tick:
 *   - AIM: turns toward where the enemy is going (velocity lead), turn speed depends on difficulty.
 *   - MOVE: sprints in, holds hit range, strafes left/right on a random rhythm, backs off when too close,
 *           jumps to set up falling mace hits and crits.
 *   - FIGHT: spear pokes on cooldown with sprint-resets. While you are really falling onto them it holds the mace and
 *            smashes. On hard it also does the spear -> mace attribute swap combo (spear hit, instant swap, fake-fall
 *            smash, swap back) like Nutcracker.
 *   - WIND CHARGE DIVE: with a mace and wind charges in the hotbar it blasts itself up (looking down, jumping), steers
 *            over the target and smashes on the way down with the real fall. Without wind charges it jumps instead.
 *   - WEAPONS: needs a spear and a mace in the hotbar (spear alone works as a poker, mace alone as a smasher).
 *
 * Difficulty 1 = easy (slow turning, spear only), 2 = medium, 3 = hard (fast aim with lead, combos, tight spacing).
 * Pair with AutoTotem / AutoGapple / Panic / JumpReset-style modules for survival; the bot does not eat or heal.
 */
public final class SpearMaceBot extends Module {
    public static int difficulty = 3;
    public static double range = 30.0;
    public static double launchDist = 20.0; // starts the wind charge launch as soon as it sees an enemy this close
    public static boolean human = true;   // natural-looking: eased aim with drift, reaction delay, uneven timing, misses
    private static final double REACH = 3.2;
    private final Random rng = new Random();
    private int atkCd, strafeTimer, strafeDir = 1, tapTicks, jumpCd, previous = -1, warn;
    private boolean driving;
    private int launchCd, airTicks;
    private float driftYaw, driftPitch;
    private int reaction;
    private Player lastTarget;

    public SpearMaceBot() { super("spear_mace_bot", "SpearMaceBot", Category.COMBAT); }
    @Override public boolean persist() { return false; }
    @Override protected void onDisable(Minecraft mc) { release(mc); }

    private void release(Minecraft mc) {
        if (mc != null && mc.options != null && driving) {
            var o = mc.options;
            o.keyUp.setDown(false); o.keyDown.setDown(false); o.keyLeft.setDown(false); o.keyRight.setDown(false);
            o.keyJump.setDown(false); o.keySprint.setDown(false);
        }
        driving = false;
    }

    private int turnCap() { return difficulty >= 3 ? 55 : difficulty == 2 ? 28 : 12; }
    private int swingCd() { int b = difficulty >= 3 ? 8 : difficulty == 2 ? 12 : 16; return human ? b + rng.nextInt(4) : b; }

    private static int find(LocalPlayer p, boolean spear) {
        int best = -1, bt = -1;
        for (int i = 0; i < 9; i++) {
            var s = p.getInventory().getItem(i);
            if (spear) { int t = AutoSpear.tier(s); if (t > bt) { bt = t; best = i; } }
            else if (s.is(Items.MACE)) return i;
        }
        return best;
    }

    private static int find2(LocalPlayer p, net.minecraft.world.item.Item item) {
        for (int i = 0; i < 9; i++) if (p.getInventory().getItem(i).is(item)) return i;
        return -1;
    }

    private void select(Minecraft mc, LocalPlayer p, int slot) {
        if (slot < 0 || p.getInventory().getSelectedSlot() == slot) return;
        p.getInventory().setSelectedSlot(slot);
        mc.getConnection().send(new ServerboundSetCarriedItemPacket(slot));
    }

    @Override public void onTick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.gameMode == null || mc.getConnection() == null || p.isDeadOrDying() || mc.screen != null) { release(mc); return; }
        if (atkCd > 0) atkCd--;
        if (jumpCd > 0) jumpCd--;
        if (launchCd > 0) launchCd--;

        Player t = null; double bd = range * range;
        for (Player o : mc.level.players()) {
            if (o == p || o.isSpectator() || !o.isAlive() || Friends.isFriend(o)) continue;
            double d = p.distanceToSqr(o);
            if (d < bd) { bd = d; t = o; }
        }
        if (t == null) { release(mc); return; }
        int spear = find(p, true), mace = find(p, false);
        if (spear < 0 && mace < 0) { if (warn++ % 200 == 0) ImperialClient.notify(mc, "SpearMaceBot: need a spear and/or mace in the hotbar"); release(mc); return; }

        double dist = Math.sqrt(bd);
        var o = mc.options;
        if (human && t != lastTarget) { reaction = 3 + rng.nextInt(6); } // takes a moment to pick up a new target
        lastTarget = t;
        if (human && reaction > 0) { reaction--; return; }
        driving = true;

        // ---- aim with lead
        double lead = difficulty >= 3 ? Math.min(4.0, dist / 2.5) : difficulty == 2 ? 1.5 : 0;
        Vec3 tv = t.getDeltaMovement();
        double ax = t.getX() + tv.x * lead, az = t.getZ() + tv.z * lead;
        double ay = t.getY() + t.getBbHeight() * 0.55;
        double dx = ax - p.getX(), dz = az - p.getZ(), dy = ay - p.getEyeY();
        float wantYaw = (float) Math.toDegrees(Math.atan2(-dx, dz)) + (difficulty < 3 ? (rng.nextFloat() - 0.5f) * 6f : 0f);
        float wantPitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        float cap = turnCap();
        if (human) {
            // slow wandering aim error + proportional easing instead of constant-speed snaps
            driftYaw = Mth.clamp(driftYaw * 0.9f + (rng.nextFloat() - 0.5f) * 1.6f, -3f, 3f);
            driftPitch = Mth.clamp(driftPitch * 0.9f + (rng.nextFloat() - 0.5f) * 1.0f, -2f, 2f);
            float ey = Mth.wrapDegrees(wantYaw + driftYaw - p.getYRot()), ep = Mth.wrapDegrees(wantPitch + driftPitch - p.getXRot());
            float c = cap * (0.7f + rng.nextFloat() * 0.3f);
            p.setYRot(p.getYRot() + Mth.clamp(ey * 0.45f, -c, c));
            p.setXRot(Mth.clamp(p.getXRot() + Mth.clamp(ep * 0.40f, -c, c), -90f, 90f));
        } else {
            p.setYRot(p.getYRot() + Mth.clamp(Mth.wrapDegrees(wantYaw - p.getYRot()), -cap, cap));
            p.setXRot(Mth.clamp(p.getXRot() + Mth.clamp(Mth.wrapDegrees(wantPitch - p.getXRot()), -cap, cap), -90f, 90f));
        }

        // ---- movement
        double hold = difficulty >= 3 ? 2.7 : 3.0;
        boolean tapping = tapTicks-- > 0;
        o.keySprint.setDown(!tapping);
        o.keyUp.setDown(dist > hold && !tapping);
        o.keyDown.setDown(dist < 1.6);
        if (--strafeTimer <= 0) { strafeDir = rng.nextBoolean() ? 1 : -1; strafeTimer = 6 + rng.nextInt(difficulty >= 3 ? 10 : 18); }
        boolean strafe = dist < 7 && difficulty >= 2;
        o.keyLeft.setDown(strafe && strafeDir > 0);
        o.keyRight.setDown(strafe && strafeDir < 0);
        // jump to set up falling mace hits / crits
        boolean jump = p.onGround() && jumpCd == 0 && dist < 7 && dist > 2.0 && mace >= 0 && find2(p, Items.WIND_CHARGE) < 0 && rng.nextInt(difficulty >= 3 ? 6 : 14) == 0;
        o.keyJump.setDown(jump);
        if (jump) jumpCd = 18;

        // ---- wind charge launch + mace dive (the real mace plan)
        int wind = find2(p, Items.WIND_CHARGE);
        boolean airborne = !p.onGround() && !p.isFallFlying();
        if (mace >= 0 && wind >= 0) {
            if (!airborne && launchCd == 0 && dist > 2.5 && dist < launchDist && atkCd == 0 && p.hasLineOfSight(t)) {
                float keep = p.getXRot();
                p.setXRot(90f);                       // blast under our feet
                select(mc, p, wind);
                mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
                p.swing(InteractionHand.MAIN_HAND);
                p.setXRot(keep);
                launchCd = 50; airTicks = 0;
                o.keyJump.setDown(true);              // jump with the blast for extra height
                return;
            }
            if (airborne && airTicks >= 0 && launchCd > 0) {
                airTicks++;
                select(mc, p, mace);
                o.keyUp.setDown(true); o.keySprint.setDown(true);
                boolean falling = p.getDeltaMovement().y < -0.05;
                if (falling && dist <= REACH + 0.5 && atkCd == 0) {
                    mc.gameMode.attack(p, t); p.swing(InteractionHand.MAIN_HAND); // real fall = full smash
                    atkCd = swingCd(); launchCd = Math.min(launchCd, 20);
                }
                return;
            }
        }

        // ---- fight
        if (dist > REACH) { if (spear >= 0) select(mc, p, spear); return; }
        boolean falling = !p.onGround() && p.fallDistance > 1.5 && !p.isFallFlying();
        if (falling && mace >= 0) { // real smash
            select(mc, p, mace);
            if (atkCd == 0) { mc.gameMode.attack(p, t); p.swing(InteractionHand.MAIN_HAND); atkCd = swingCd(); tapTicks = 2; }
            return;
        }
        if (human && rng.nextInt(14) == 0) return; // occasionally hesitates a tick
        if (atkCd > 0 || p.getAttackStrengthScale(0f) < 0.9f) { if (spear >= 0) select(mc, p, spear); return; }

        if (spear >= 0) {
            select(mc, p, spear);
            mc.gameMode.attack(p, t); p.swing(InteractionHand.MAIN_HAND); // spear poke
            if (difficulty >= 3 && mace >= 0) {                           // attribute swap combo, same tick
                select(mc, p, mace);
                MaceSmash.trigger(mc, 22);
                mc.gameMode.attack(p, t); p.swing(InteractionHand.MAIN_HAND);
                select(mc, p, spear);
            }
        } else {
            select(mc, p, mace);
            MaceSmash.trigger(mc, 22);
            mc.gameMode.attack(p, t); p.swing(InteractionHand.MAIN_HAND);
        }
        atkCd = swingCd();
        tapTicks = 2; // sprint reset so the next hit has full knockback
    }
}
