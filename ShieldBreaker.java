package com.imperial.client.modules;

import com.imperial.client.Friends;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;

/**
 * Anyone who raises a shield in your range gets axed: in one tick it swaps to your hotbar axe, hits to disable the
 * shield, and swaps back to what you were holding. Pair with Nutcracker / TotemBreak: shield goes down, then the combo lands.
 */
public final class ShieldBreaker extends Module {
    public static double range = 4.0;
    public static int cooldownTicks = 12; // a disabled shield stays down ~5s anyway
    private int cd;

    public ShieldBreaker() { super("shield_breaker", "ShieldBreaker", Category.COMBAT); }
    @Override public boolean persist() { return false; }

    @Override public void onTick(Minecraft mc) {
        var p = mc.player;
        if (p == null || mc.level == null || mc.gameMode == null || mc.getConnection() == null || mc.screen != null) return;
        if (cd > 0) { cd--; return; }
        Player t = null; double bd = range * range;
        for (Player o : mc.level.players()) {
            if (o == p || o.isSpectator() || !o.isAlive() || Friends.isFriend(o) || !o.isBlocking()) continue;
            double d = p.distanceToSqr(o);
            if (d < bd) { bd = d; t = o; }
        }
        if (t == null) return;
        var inv = p.getInventory();
        int axe = -1;
        for (int i = 0; i < 9; i++) {
            var s = inv.getItem(i);
            if (!s.isEmpty() && BuiltInRegistries.ITEM.getKey(s.getItem()).getPath().endsWith("_axe")) { axe = i; }
        }
        if (axe == -1) return;
        int orig = inv.getSelectedSlot();
        inv.setSelectedSlot(axe);
        mc.gameMode.attack(p, t);
        p.swing(InteractionHand.MAIN_HAND);
        inv.setSelectedSlot(orig);
        mc.getConnection().send(new ServerboundSetCarriedItemPacket(orig));
        cd = cooldownTicks;
    }
}
