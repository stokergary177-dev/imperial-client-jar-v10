package com.imperial.client.modules;

import com.imperial.client.Friends;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;

/**
 * Aerial mace hunter. Whenever you are falling (real fall, not gliding) with an enemy below you and within
 * "reach radius" horizontally, it takes the mace, steers you over the target (air control) and smashes the moment
 * you are in reach, using the REAL fall distance. Works off cliffs, towers, after a wind charge or a firework hop.
 */
public final class Skyfall extends Module {
    public static double radius = 12.0;   // horizontal search radius
    public static double minFall = 3.0;   // need at least this much fall distance
    private static final double REACH = 3.2;
    private int cd, prev = -1;

    public Skyfall() { super("skyfall", "Skyfall", Category.COMBAT); }
    @Override public boolean persist() { return false; }
    @Override protected void onDisable(Minecraft mc) { restore(mc); mc.options.keyUp.setDown(false); }

    private void restore(Minecraft mc) {
        if (mc.player != null && prev != -1) {
            mc.player.getInventory().setSelectedSlot(prev);
            if (mc.getConnection() != null) mc.getConnection().send(new ServerboundSetCarriedItemPacket(prev));
        }
        prev = -1;
    }

    @Override public void onTick(Minecraft mc) {
        var p = mc.player;
        if (p == null || mc.level == null || mc.gameMode == null || mc.screen != null) return;
        if (cd > 0) cd--;
        if (p.onGround() || p.isFallFlying() || p.fallDistance < minFall || p.getDeltaMovement().y > -0.1) {
            if (prev != -1) { restore(mc); mc.options.keyUp.setDown(false); }
            return;
        }
        Player t = null; double bd = radius * radius;
        for (Player o : mc.level.players()) {
            if (o == p || o.isSpectator() || !o.isAlive() || Friends.isFriend(o) || o.getY() > p.getY() + 1) continue;
            double dx = o.getX() - p.getX(), dz = o.getZ() - p.getZ(), d = dx * dx + dz * dz;
            if (d < bd) { bd = d; t = o; }
        }
        if (t == null) return;
        var inv = p.getInventory();
        if (!p.getMainHandItem().is(Items.MACE)) {
            for (int i = 0; i < 9; i++) if (inv.getItem(i).is(Items.MACE)) { if (prev == -1) prev = inv.getSelectedSlot(); inv.setSelectedSlot(i); break; }
            if (!p.getMainHandItem().is(Items.MACE)) return;
        }
        double dx = t.getX() - p.getX(), dz = t.getZ() - p.getZ();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        p.setYRot(p.getYRot() + Mth.clamp(Mth.wrapDegrees(yaw - p.getYRot()), -45f, 45f));
        mc.options.keyUp.setDown(Math.sqrt(bd) > 0.6); // air control toward them
        if (cd == 0 && p.distanceToSqr(t) <= REACH * REACH) {
            mc.gameMode.attack(p, t);
            p.swing(InteractionHand.MAIN_HAND);
            cd = 8;
        }
    }
}
