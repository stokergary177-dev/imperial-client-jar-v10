package com.imperial.client.modules;

import com.imperial.client.Friends;
import com.imperial.client.ImperialClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;

/**
 * Spear lunge air attack, automatic. While you are in the air and an enemy is in range it:
 *   - selects your best spear and keeps it in hand,
 *   - turns you toward the enemy a few degrees per tick (the lunge goes where you look),
 *   - holds right-click for the spear's charge / lunge ("charge" setting),
 *   - jabs them as soon as they are in reach ("jab" setting), on a short cooldown.
 * Everything lets go and your hotbar slot is restored when you land, the enemy is gone or you switch it off.
 *
 * Both halves are separate switches because spear behaviour is the part I could not test: if the lunge does not
 * fire with charge on, or double-fires, flip "charge" / "jab" in settings and see which one your server likes.
 * Works with Nutcracker / TotemBreak (they still fire on their own when you are in their range).
 */
public final class SpearLunge extends Module {
    public static double range = 8.0;        // start lunging at an enemy this close
    public static boolean airOnly = true;    // only while off the ground
    public static boolean charge = true;     // hold right-click (spear charge / lunge)
    public static boolean jab = true;        // left-click jab when in reach
    public static double turnRate = 30.0;    // max degrees turned per tick toward the target
    public static int cooldownTicks = 5;     // gap between jabs
    private static final double REACH = 3.2;

    private int cd, warn, previousSlot = -1;
    private boolean holding;

    public SpearLunge() { super("spear_lunge", "SpearLunge", Category.COMBAT); }
    @Override public boolean persist() { return false; }

    @Override protected void onDisable(Minecraft mc) { release(mc); }

    private void release(Minecraft mc) {
        if (holding && mc != null && mc.options != null) mc.options.keyUse.setDown(false);
        holding = false;
        if (mc != null && mc.player != null && previousSlot != -1) {
            mc.player.getInventory().setSelectedSlot(previousSlot);
            if (mc.getConnection() != null) mc.getConnection().send(new ServerboundSetCarriedItemPacket(previousSlot));
        }
        previousSlot = -1;
    }

    @Override public void onTick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.gameMode == null || p.isDeadOrDying()) return;
        if (cd > 0) cd--;

        Player target = null;
        double best = range * range;
        for (Player o : mc.level.players()) {
            if (o == p || o.isSpectator() || !o.isAlive() || Friends.isFriend(o)) continue;
            double d = p.distanceToSqr(o);
            if (d < best) { best = d; target = o; }
        }
        if (target == null || mc.screen != null || (airOnly && p.onGround())) { release(mc); return; }

        var inv = p.getInventory();
        int spear = -1, bestTier = -1;
        for (int i = 0; i < 9; i++) {
            int t = AutoSpear.tier(inv.getItem(i));
            if (t > bestTier) { bestTier = t; spear = i; }
        }
        if (spear == -1) {
            if (warn++ % 200 == 0) ImperialClient.notify(mc, "SpearLunge: no spear in your hotbar");
            release(mc);
            return;
        }
        if (inv.getSelectedSlot() != spear) {
            if (previousSlot == -1) previousSlot = inv.getSelectedSlot();
            inv.setSelectedSlot(spear);
        }

        // aim: the lunge goes where you look
        double dx = target.getX() - p.getX(), dz = target.getZ() - p.getZ();
        double dy = (target.getY() + target.getBbHeight() * 0.5) - p.getEyeY();
        float wantYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float wantPitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        float cap = (float) turnRate;
        p.setYRot(p.getYRot() + Mth.clamp(Mth.wrapDegrees(wantYaw - p.getYRot()), -cap, cap));
        p.setXRot(Mth.clamp(p.getXRot() + Mth.clamp(Mth.wrapDegrees(wantPitch - p.getXRot()), -cap, cap), -90f, 90f));

        if (charge) { mc.options.keyUse.setDown(true); holding = true; }
        else if (holding) { mc.options.keyUse.setDown(false); holding = false; }

        if (jab && cd == 0 && best <= REACH * REACH) {
            mc.gameMode.attack(p, target);
            p.swing(InteractionHand.MAIN_HAND);
            cd = cooldownTicks;
        }
    }
}
