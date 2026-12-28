package com.imperial.client.modules;

import com.imperial.client.ImperialClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/**
 * The pro pearl trick in one keypress: throws an ender pearl straight UP, then instantly throws a wind charge at it
 * in flight so the blast hits the pearl. Bind it (or toggle it; it switches itself off when done).
 *
 * "delay" = ticks to wait after the pearl leaves your hand before the wind charge goes out (0 = the very next tick).
 * "pitch" = how steep the pearl goes (-90 = straight up).
 * The wind charge is aimed at wherever the pearl is each tick, retrying for a few ticks if it hasn't spawned yet.
 * Needs an ender pearl and a wind charge in the hotbar. Slot and view are restored afterwards.
 */
public final class PearlCatch extends Module {
    public static int delay = 0;
    public static double pitchUp = 90.0;
    private int phase, wait, prevSlot;
    private float yaw, pitch;

    public PearlCatch() { super("pearl_catch", "PearlCatch", Category.COMBAT); }
    @Override public boolean persist() { return false; }

    private static int slot(LocalPlayer p, Item it) {
        for (int i = 0; i < 9; i++) if (p.getInventory().getItem(i).is(it)) return i;
        return -1;
    }

    private void use(Minecraft mc, LocalPlayer p, int slot) {
        p.getInventory().setSelectedSlot(slot);
        mc.getConnection().send(new ServerboundSetCarriedItemPacket(slot));
        mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
        p.swing(InteractionHand.MAIN_HAND);
    }

    private void finish(Minecraft mc, LocalPlayer p) {
        p.getInventory().setSelectedSlot(prevSlot);
        mc.getConnection().send(new ServerboundSetCarriedItemPacket(prevSlot));
        p.setYRot(yaw); p.setXRot(pitch);
        setEnabled(false);
    }

    @Override protected void onEnable(Minecraft mc) {
        var p = mc.player;
        if (p == null || mc.gameMode == null || mc.getConnection() == null) { setEnabled(false); return; }
        int pearl = slot(p, Items.ENDER_PEARL);
        if (pearl < 0 || slot(p, Items.WIND_CHARGE) < 0) { ImperialClient.notify(mc, "PearlCatch: need an ender pearl AND a wind charge in the hotbar"); setEnabled(false); return; }
        prevSlot = p.getInventory().getSelectedSlot();
        yaw = p.getYRot(); pitch = p.getXRot();
        p.setXRot((float) -pitchUp);
        use(mc, p, pearl);
        phase = 1; wait = 0;
    }

    @Override public void onTick(Minecraft mc) {
        var p = mc.player;
        if (p == null || phase != 1) return;
        wait++;
        if (wait <= delay) return;
        if (wait > delay + 8) { finish(mc, p); return; }
        Entity pearl = null; double bd = 100;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e.getType() != EntityType.ENDER_PEARL) continue;
            double d = p.distanceToSqr(e);
            if (d < bd) { bd = d; pearl = e; }
        }
        if (pearl == null) return; // not spawned yet, try again next tick
        int w = slot(p, Items.WIND_CHARGE);
        if (w < 0) { finish(mc, p); return; }
        double dx = pearl.getX() - p.getX(), dy = pearl.getY() - p.getEyeY(), dz = pearl.getZ() - p.getZ();
        p.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
        p.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
        use(mc, p, w);
        finish(mc, p);
    }
}
