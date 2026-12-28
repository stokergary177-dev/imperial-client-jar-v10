package com.imperial.client.modules;

import com.imperial.client.Friends;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Bow / crossbow aimbot. While you are drawing a bow (or holding a loaded crossbow) it picks the nearest non-friend
 * player in range and aims where an arrow will actually meet them: it simulates the arrow (3 blocks/tick, gravity
 * 0.05, drag 0.99) for every pitch and aims at the target's predicted position (their current velocity carried
 * forward), so it handles distance drop and moving targets. It only steers your view; you still release the shot.
 * Full-draw speed is assumed, so shoot at full draw. Idea from the wurst/meteor-addon bow aimbots, written fresh.
 */
public final class BowAimbot extends Module {
    public static double range = 70.0;
    public static double lead = 1.0;      // 0 = aim at where they are, 1 = full prediction
    public static double turnRate = 60.0; // max degrees per tick
    private static final double SPEED = 3.0, GRAVITY = 0.05, DRAG = 0.99;

    public BowAimbot() { super("bow_aimbot", "BowAimbot", Category.COMBAT); }
    @Override public boolean persist() { return false; }

    @Override public void onTick(Minecraft mc) {
        var p = mc.player;
        if (p == null || mc.level == null || mc.screen != null) return;
        boolean bow = p.isUsingItem() && p.getUseItem().is(Items.BOW);
        boolean xbow = p.getMainHandItem().is(Items.CROSSBOW) || p.getOffhandItem().is(Items.CROSSBOW);
        if (!bow && !(xbow && (p.isUsingItem() || net.minecraft.world.item.CrossbowItem.isCharged(p.getMainHandItem())))) return;

        Player t = null; double bd = range * range;
        for (Player o : mc.level.players()) {
            if (o == p || o.isSpectator() || !o.isAlive() || Friends.isFriend(o)) continue;
            double d = p.distanceToSqr(o);
            if (d < bd) { bd = d; t = o; }
        }
        if (t == null) return;

        Vec3 eye = p.getEyePosition(), vel = t.getDeltaMovement();
        Vec3 base = new Vec3(t.getX(), t.getY() + t.getBbHeight() * 0.5, t.getZ());
        float bestYaw = p.getYRot(), bestPitch = p.getXRot();
        double bestErr = Double.MAX_VALUE;
        for (float pitch = -80f; pitch <= 60f; pitch += 0.5f) {
            // yaw toward the target's current position is good enough for the trajectory search; refine below
            double dx0 = base.x - eye.x, dz0 = base.z - eye.z;
            float yaw = (float) Math.toDegrees(Math.atan2(-dx0, dz0));
            double cy = Math.cos(Math.toRadians(pitch)), sy = Math.sin(Math.toRadians(pitch));
            double yr = Math.toRadians(yaw);
            Vec3 v = new Vec3(-Math.sin(yr) * cy * SPEED, -sy * SPEED, Math.cos(yr) * cy * SPEED);
            Vec3 pos = eye;
            for (int tick = 1; tick <= 80; tick++) {
                pos = pos.add(v);
                v = new Vec3(v.x * DRAG, v.y * DRAG - GRAVITY, v.z * DRAG);
                Vec3 tp = base.add(vel.scale(tick * lead));
                double err = pos.distanceToSqr(tp);
                if (err < bestErr) { bestErr = err; bestPitch = pitch; bestYaw = (float) Math.toDegrees(Math.atan2(-(tp.x - eye.x), tp.z - eye.z)); }
                if (pos.y < eye.y - 120) break;
            }
        }
        float cap = (float) turnRate;
        p.setYRot(p.getYRot() + Mth.clamp(Mth.wrapDegrees(bestYaw - p.getYRot()), -cap, cap));
        p.setXRot(Mth.clamp(p.getXRot() + Mth.clamp(Mth.wrapDegrees(bestPitch - p.getXRot()), -cap, cap), -90f, 90f));
    }
}
