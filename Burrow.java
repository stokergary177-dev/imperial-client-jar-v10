package com.imperial.client.modules;

import com.imperial.client.ImperialClient;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * One-shot: fakes a jump with packets, places obsidian (or ender chest) in the block you stand in, then turns itself
 * off. Crystals and anchors can no longer hurt you through your own feet block. Needs obsidian/ender chest in the hotbar.
 */
public final class Burrow extends Module {
    public Burrow() { super("burrow", "Burrow", Category.COMBAT); }
    @Override public boolean persist() { return false; }

    @Override protected void onEnable(Minecraft mc) {
        var p = mc.player;
        if (p == null || mc.getConnection() == null || mc.gameMode == null) { setEnabled(false); return; }
        var inv = p.getInventory();
        int slot = -1;
        for (int i = 0; i < 9 && slot < 0; i++) if (inv.getItem(i).is(Items.OBSIDIAN)) slot = i;
        for (int i = 0; i < 9 && slot < 0; i++) if (inv.getItem(i).is(Items.ENDER_CHEST)) slot = i;
        if (slot < 0) { ImperialClient.notify(mc, "Burrow: no obsidian in hotbar"); setEnabled(false); return; }
        BlockPos feet = p.blockPosition();
        if (!p.onGround() || !mc.level.getBlockState(feet).canBeReplaced()) { ImperialClient.notify(mc, "Burrow: stand on solid ground"); setEnabled(false); return; }
        double x = p.getX(), y = p.getY(), z = p.getZ();
        var c = mc.getConnection();
        for (double dy : new double[]{0.42, 0.75, 1.0, 1.16}) c.send(new ServerboundMovePlayerPacket.Pos(x, y + dy, z, false, false));
        int orig = inv.getSelectedSlot();
        inv.setSelectedSlot(slot);
        c.send(new ServerboundSetCarriedItemPacket(slot));
        BlockPos below = feet.below();
        mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(below).add(0, 0.5, 0), Direction.UP, below, false));
        p.swing(InteractionHand.MAIN_HAND);
        inv.setSelectedSlot(orig);
        c.send(new ServerboundSetCarriedItemPacket(orig));
        c.send(new ServerboundMovePlayerPacket.Pos(x, y + 2.34, z, false, false)); // clip up out of the block
        setEnabled(false);
    }
}
