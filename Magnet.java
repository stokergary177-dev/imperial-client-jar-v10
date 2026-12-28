package com.imperial.client.modules;

import com.imperial.client.Friends;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;

/**
 * Combo lock: while you hold left-click it chases the nearest enemy and keeps you sprinting at hit range, with an
 * automatic sprint reset (W-tap) after each swing so every hit carries full knockback. Strafes around them at close
 * range so you stay hard to hit back. Lets go of the movement keys the moment it stops.
 */
public final class Magnet extends Module {
    public static double range = 8.0;
    public static double hold = 2.6;        // stop closing in at this distance
    public static boolean strafe = true;
    public static boolean wtap = true;
    private boolean driving; private int tapTicks, strafeDir = 1, flip;

    public Magnet() { super("magnet", "Magnet", Category.COMBAT); }
    @Override public boolean persist() { return false; }
    @Override protected void onDisable(Minecraft mc) { release(mc); }

    private void release(Minecraft mc) {
        if (driving && mc != null && mc.options != null) {
            mc.options.keyUp.setDown(false); mc.options.keyLeft.setDown(false); mc.options.keyRight.setDown(false); mc.options.keySprint.setDown(false);
        }
        driving = false;
    }

    @Override public void onTick(Minecraft mc) {
        var p = mc.player;
        if (p == null || mc.level == null || mc.screen != null || !mc.options.keyAttack.isDown()) { release(mc); return; }
        Player t = null; double bd = range * range;
        for (Player o : mc.level.players()) {
            if (o == p || o.isSpectator() || !o.isAlive() || Friends.isFriend(o)) continue;
            double d = p.distanceToSqr(o);
            if (d < bd) { bd = d; t = o; }
        }
        if (t == null) { release(mc); return; }
        double dx = t.getX() - p.getX(), dz = t.getZ() - p.getZ();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        p.setYRot(p.getYRot() + Mth.clamp(Mth.wrapDegrees(yaw - p.getYRot()), -40f, 40f));
        double dist = Math.sqrt(bd);
        driving = true;
        boolean close = dist <= hold;
        if (wtap && p.swinging && p.swingTime == 1) tapTicks = 2;
        boolean tapping = tapTicks-- > 0;
        mc.options.keyUp.setDown(!close && !tapping);
        mc.options.keySprint.setDown(!tapping);
        if (strafe && close) {
            if (++flip % 12 == 0) strafeDir = -strafeDir;
            mc.options.keyLeft.setDown(strafeDir > 0); mc.options.keyRight.setDown(strafeDir < 0);
        } else { mc.options.keyLeft.setDown(false); mc.options.keyRight.setDown(false); }
    }
}
