package com.imperial.client.modules;

import com.imperial.client.Friends;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;

/** Smoothly turns your view onto the nearest non-friend player in range while you hold left-click. */
public final class Aimbot extends Module {
    public static double range = 6.0;
    public static double speed = 35.0;       // max degrees per tick
    public static boolean needClick = true;  // only while attack key is held
    public static boolean head = false;      // aim at head instead of chest

    public Aimbot() { super("aimbot", "Aimbot", Category.COMBAT); }
    @Override public boolean persist() { return false; }

    @Override public void onTick(Minecraft mc) {
        var p = mc.player;
        if (p == null || mc.level == null || mc.screen != null) return;
        if (needClick && !mc.options.keyAttack.isDown()) return;
        Player t = null; double bd = range * range;
        for (Player o : mc.level.players()) {
            if (o == p || o.isSpectator() || !o.isAlive() || Friends.isFriend(o)) continue;
            double d = p.distanceToSqr(o);
            if (d < bd) { bd = d; t = o; }
        }
        if (t == null) return;
        double dx = t.getX() - p.getX(), dz = t.getZ() - p.getZ();
        double dy = t.getY() + (head ? t.getEyeHeight() : t.getBbHeight() * 0.6) - p.getEyeY();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        float cap = (float) speed;
        p.setYRot(p.getYRot() + Mth.clamp(Mth.wrapDegrees(yaw - p.getYRot()), -cap, cap));
        p.setXRot(Mth.clamp(p.getXRot() + Mth.clamp(Mth.wrapDegrees(pitch - p.getXRot()), -cap, cap), -90f, 90f));
    }
}
