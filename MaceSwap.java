package com.imperial.client.modules;

import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Items;

/**
 * Attribute swap. When you hit something while holding a spear (or anything that is not a mace), the hotbar
 * jumps to a mace for exactly that hit, so the server works out the damage with the mace in your hand, and then
 * jumps straight back to what you were really holding at the end of the same tick. Pair with MaceSmash (it
 * recognises the swap and still sends the fake fall) for smash damage off a spear click.
 *
 * Needs a mace somewhere in the hotbar. Register AutoSpear's hook BEFORE this one so the spear is already in hand
 * when this swaps (the order is set in ImperialClient).
 */
public final class MaceSwap extends Module {
    private static MaceSwap instance;
    private int restore = -1;

    public MaceSwap() { super("mace_swap", "MaceSwap", Category.COMBAT); instance = this; }
    @Override public boolean persist() { return false; }

    public static void register() {
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            Minecraft mc = Minecraft.getInstance();
            if (instance != null && instance.isEnabled() && level.isClientSide() && player == mc.player) instance.preHit(mc);
            return InteractionResult.PASS;
        });
    }

    private static int maceSlot(Minecraft mc) {
        for (int i = 0; i < 9; i++) if (mc.player.getInventory().getItem(i).is(Items.MACE)) return i;
        return -1;
    }

    /** True if the next hit would be swapped to a mace (MaceSmash uses this so the fake fall still fires). */
    public static boolean willSwap(Minecraft mc) {
        return instance != null && instance.isEnabled() && mc.player != null
                && !mc.player.getMainHandItem().is(Items.MACE) && maceSlot(mc) != -1;
    }

    private void preHit(Minecraft mc) {
        var p = mc.player;
        if (restore != -1 || p.getMainHandItem().is(Items.MACE)) return;
        int m = maceSlot(mc);
        if (m == -1) return;
        restore = p.getInventory().getSelectedSlot();
        // the game syncs the selected slot to the server right before the attack packet goes out
        p.getInventory().setSelectedSlot(m);
    }

    private void putBack(Minecraft mc) {
        if (restore == -1) return;
        int slot = restore;
        restore = -1;
        if (mc.player == null) return;
        mc.player.getInventory().setSelectedSlot(slot);
        if (mc.getConnection() != null) mc.getConnection().send(new ServerboundSetCarriedItemPacket(slot));
    }

    @Override protected void onDisable(Minecraft mc) { putBack(mc); }
    @Override public void onTick(Minecraft mc) { putBack(mc); }
}
