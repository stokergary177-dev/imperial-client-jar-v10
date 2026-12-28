package com.imperial.client.modules;

import com.imperial.client.Friends;
import com.imperial.client.ImperialClient;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * Drops cobwebs on the nearest enemy (at their feet, and at head height) so they cannot run, jump or fly away.
 * Friends are skipped. Needs cobwebs in your hotbar or offhand; your hotbar slot is put back afterwards.
 * Each web is placed against a real block next to it (the floor under their feet counts), so no air placing.
 */
public final class AutoWeb extends Module {
    public static double range = 5.0;
    private static final double PLACE_RANGE = 4.5;

    private int previousSlot = -1, warn;

    public AutoWeb() { super("auto_web", "AutoWeb", Category.COMBAT); }
    @Override public boolean persist() { return false; }
    @Override protected void onDisable(Minecraft mc) { restore(mc); }

    private void restore(Minecraft mc) {
        if (mc != null && mc.player != null && previousSlot != -1) mc.player.getInventory().setSelectedSlot(previousSlot);
        previousSlot = -1;
    }

    private static boolean canPlace(Minecraft mc, BlockPos pos) {
        if (!mc.level.getBlockState(pos).canBeReplaced()) return false;
        if (mc.level.getBlockState(pos).is(Blocks.COBWEB)) return false;
        if (mc.player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) > PLACE_RANGE * PLACE_RANGE) return false;
        return mc.level.isUnobstructed(Blocks.COBWEB.defaultBlockState(), pos, CollisionContext.empty());
    }

    private static BlockHitResult clickFor(Minecraft mc, BlockPos pos) {
        for (Direction d : Direction.values()) {
            BlockPos nb = pos.relative(d);
            var st = mc.level.getBlockState(nb);
            if (st.isAir() || st.canBeReplaced() || !st.getFluidState().isEmpty()) continue;
            if (mc.level.getBlockEntity(nb) != null) continue;
            Direction face = d.getOpposite();
            Vec3 at = Vec3.atCenterOf(nb).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
            return new BlockHitResult(at, face, nb, false);
        }
        return null;
    }

    private InteractionHand webHand(Minecraft mc) {
        var p = mc.player;
        if (p.getOffhandItem().is(Items.COBWEB)) return InteractionHand.OFF_HAND;
        if (p.getMainHandItem().is(Items.COBWEB)) return InteractionHand.MAIN_HAND;
        for (int i = 0; i < 9; i++)
            if (p.getInventory().getItem(i).is(Items.COBWEB)) {
                if (previousSlot == -1) previousSlot = p.getInventory().getSelectedSlot();
                p.getInventory().setSelectedSlot(i);
                return InteractionHand.MAIN_HAND;
            }
        return null;
    }

    @Override public void onTick(Minecraft mc) {
        var p = mc.player;
        if (p == null || mc.level == null || mc.screen != null || mc.gameMode == null || p.isDeadOrDying()) return;

        Player target = null;
        double best = range * range;
        for (Player o : mc.level.players()) {
            if (o == p || o.isSpectator() || !o.isAlive() || Friends.isFriend(o)) continue;
            double d = p.distanceToSqr(o);
            if (d < best) { best = d; target = o; }
        }
        if (target == null) { restore(mc); return; }

        BlockPos feet = target.blockPosition();
        BlockPos[] spots = {feet, feet.above()};
        BlockPos pos = null;
        BlockHitResult hit = null;
        for (BlockPos s : spots) {
            if (!canPlace(mc, s)) continue;
            BlockHitResult h = clickFor(mc, s);
            if (h != null) { pos = s; hit = h; break; }
        }
        if (pos == null) { restore(mc); return; }

        InteractionHand hand = webHand(mc);
        if (hand == null) {
            if (warn++ % 100 == 0) ImperialClient.notify(mc, "AutoWeb: no cobwebs in your hotbar");
            return;
        }
        mc.gameMode.useItemOn(p, hand, hit);
        p.swing(hand);
    }
}
