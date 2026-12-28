package com.imperial.client.modules;

import com.imperial.client.Friends;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Anti-mace-dive. When a non-friend player near you starts to wind-charge launch (a wind charge goes off at their
 * feet, or they suddenly shoot upward off the ground), it throws one of YOUR wind charges at them to knock them off
 * their line, so they do not land the mace on you. It aims at where they will be, throws from your hotbar, then puts
 * your slot and view back. Works alongside SpearMaceBot or on its own. Needs wind charges in the hotbar.
 */
public final class WindCounter extends Module {
    public static double range = 20.0;
    public static int cooldownTicks = 8;
    private int cd;

    public WindCounter() { super("wind_counter", "WindCounter", Category.COMBAT); }
    @Override public boolean persist() { return false; }

    @Override public void onTick(Minecraft mc) {
        var p = mc.player;
        if (p == null || mc.level == null || mc.gameMode == null || mc.getConnection() == null || p.isDeadOrDying()) return;
        if (cd > 0) { cd--; return; }
        Player t = null; double bd = range * range;
        for (Player o : mc.level.players()) {
            if (o == p || o.isSpectator() || !o.isAlive() || Friends.isFriend(o)) continue;
            double d = p.distanceToSqr(o);
            if (d > bd) continue;
            boolean rising = !o.onGround() && o.getDeltaMovement().y > 0.45;           // shot up off the ground
            boolean charged = false;                                                    // a wind charge blasting at their feet
            for (Entity e : mc.level.getEntities(o, o.getBoundingBox().inflate(2.5, 2.0, 2.5), e -> e.getType() == EntityType.WIND_CHARGE))
                if (e.getY() < o.getY() + 1.0) { charged = true; break; }
            if (rising || charged) { bd = d; t = o; }
        }
        if (t == null) return;
        var inv = p.getInventory();
        int slot = -1;
        for (int i = 0; i < 9 && slot < 0; i++) if (inv.getItem(i).is(Items.WIND_CHARGE)) slot = i;
        if (slot < 0) return;

        Vec3 v = t.getDeltaMovement();
        double lead = Math.min(3.0, Math.sqrt(bd) / 2.0);
        double dx = t.getX() + v.x * lead - p.getX(), dz = t.getZ() + v.z * lead - p.getZ();
        double dy = t.getY() + t.getBbHeight() * 0.3 + Math.max(0, v.y) * lead - p.getEyeY();
        float yaw = p.getYRot(), pitch = p.getXRot();
        p.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
        p.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
        int orig = inv.getSelectedSlot();
        inv.setSelectedSlot(slot);
        mc.getConnection().send(new ServerboundSetCarriedItemPacket(slot));
        mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
        p.swing(InteractionHand.MAIN_HAND);
        inv.setSelectedSlot(orig);
        mc.getConnection().send(new ServerboundSetCarriedItemPacket(orig));
        p.setYRot(yaw); p.setXRot(pitch);
        cd = cooldownTicks;
    }
}
