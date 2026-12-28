package com.imperial.client.modules;

import com.imperial.client.Friends;
import com.imperial.client.ImperialClient;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;

/**
 * Panic button that doesn't log: at low health with an enemy close, it turns directly AWAY from the nearest one,
 * pitches up, and throws an ender pearl from your hotbar, then restores your slot. Cooldown so it doesn't spam.
 */
public final class PearlEscape extends Module {
    public static double health = 8.0;  // trigger at or below this many hp
    public static double enemyRange = 7.0;
    private int cd;

    public PearlEscape() { super("pearl_escape", "PearlEscape", Category.COMBAT); }
    @Override public boolean persist() { return false; }

    @Override public void onTick(Minecraft mc) {
        var p = mc.player;
        if (p == null || mc.level == null || mc.gameMode == null || mc.getConnection() == null || p.isDeadOrDying()) return;
        if (cd > 0) { cd--; return; }
        if (p.getHealth() > health) return;
        Player t = null; double bd = enemyRange * enemyRange;
        for (Player o : mc.level.players()) {
            if (o == p || o.isSpectator() || !o.isAlive() || Friends.isFriend(o)) continue;
            double d = p.distanceToSqr(o);
            if (d < bd) { bd = d; t = o; }
        }
        if (t == null) return;
        var inv = p.getInventory();
        int slot = -1;
        for (int i = 0; i < 9; i++) if (inv.getItem(i).is(Items.ENDER_PEARL)) { slot = i; break; }
        if (slot == -1) { ImperialClient.notify(mc, "PearlEscape: no pearl in hotbar"); cd = 100; return; }
        double dx = p.getX() - t.getX(), dz = p.getZ() - t.getZ();
        p.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
        p.setXRot(-25f);
        int orig = inv.getSelectedSlot();
        inv.setSelectedSlot(slot);
        mc.getConnection().send(new ServerboundSetCarriedItemPacket(slot));
        mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
        p.swing(InteractionHand.MAIN_HAND);
        inv.setSelectedSlot(orig);
        mc.getConnection().send(new ServerboundSetCarriedItemPacket(orig));
        cd = 40;
    }
}
