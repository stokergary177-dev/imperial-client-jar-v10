package com.imperial.client.modules;

import com.imperial.client.ImperialClient;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Items;

/**
 * XP macro: throws experience bottles straight down at your feet, as fast as you set it, and keeps going until you
 * run out. Looks down silently (only the server sees the angle, your camera never moves). If the hotbar runs dry it
 * pulls more bottles in from your inventory. Your slot is put back when you turn it off.
 * Pair with a mending item in hand/armor. Raise "bottles per tick" for speed; a server with a packet-rate limit may
 * kick you if it is set very high.
 */
public final class AutoXP extends Module {
    public static int perTick = 2;

    private int previousSlot = -1, refillCooldown, warn;

    public AutoXP() { super("auto_xp", "AutoXP", Category.PLAYER); }
    @Override public boolean persist() { return false; }

    @Override protected void onDisable(Minecraft mc) {
        if (mc != null && mc.player != null && previousSlot != -1) mc.player.getInventory().setSelectedSlot(previousSlot);
        previousSlot = -1;
    }

    @Override public void onTick(Minecraft mc) {
        var p = mc.player;
        if (mc.screen != null || mc.gameMode == null || p.isDeadOrDying()) return;
        if (refillCooldown > 0) refillCooldown--;

        int slot = -1;
        for (int i = 0; i < 9 && slot == -1; i++) if (p.getInventory().getItem(i).is(Items.EXPERIENCE_BOTTLE)) slot = i;
        if (slot == -1) {
            // pull a stack in from the main inventory into a hotbar slot
            if (refillCooldown == 0) {
                for (int i = 9; i < 36; i++)
                    if (p.getInventory().getItem(i).is(Items.EXPERIENCE_BOTTLE)) {
                        int into = p.getInventory().getSelectedSlot();
                        mc.gameMode.handleInventoryMouseClick(p.inventoryMenu.containerId, i, into, ClickType.SWAP, p);
                        refillCooldown = 5;
                        return;
                    }
            }
            if (warn++ % 100 == 0) ImperialClient.notify(mc, "AutoXP: out of experience bottles");
            return;
        }
        if (previousSlot == -1) previousSlot = p.getInventory().getSelectedSlot();
        if (p.getInventory().getSelectedSlot() != slot) p.getInventory().setSelectedSlot(slot);

        int n = Math.max(1, perTick);
        Rotations.silently(mc, p.getX(), p.getY() - 1, p.getZ(), () -> {
            for (int i = 0; i < n; i++) mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
            p.swing(InteractionHand.MAIN_HAND);
        });
    }
}
