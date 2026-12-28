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

import java.util.ArrayList;
import java.util.List;

/**
 * Boxes in the nearest enemy player with obsidian: a ring at their feet, a ring at head height and a lid on top.
 * Friends are skipped. Needs obsidian in your hotbar (or offhand). Places a few blocks per tick, nearest gaps first,
 * and puts your hotbar slot back when there is nothing left to place.
 *
 * Each block is placed against a real neighbouring block when there is one. With "air place" on, gaps with nothing
 * to click against are placed the same way AirPlace does it (claiming a click on a block that is not there), which a
 * server with a floating-block check will reject.
 */
public final class AutoTrap extends Module {
    public static double range = 6.0;       // how far away a player can be for you to start trapping them
    public static int perTick = 3;          // blocks placed per tick
    public static boolean airPlace = true;
    private static final double PLACE_RANGE = 4.5;

    private int previousSlot = -1, warn;

    public AutoTrap() { super("auto_trap", "AutoTrap", Category.COMBAT); }
    @Override public boolean persist() { return false; }

    @Override protected void onDisable(Minecraft mc) { restore(mc); }

    private void restore(Minecraft mc) {
        if (mc != null && mc.player != null && previousSlot != -1) mc.player.getInventory().setSelectedSlot(previousSlot);
        previousSlot = -1;
    }

    private static List<BlockPos> plan(BlockPos t) {
        Direction[] sides = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
        List<BlockPos> l = new ArrayList<>();
        for (Direction d : sides) l.add(t.relative(d));
        for (Direction d : sides) l.add(t.above().relative(d));
        l.add(t.above(2));
        return l;
    }

    private static boolean canPlace(Minecraft mc, BlockPos pos) {
        if (!mc.level.getBlockState(pos).canBeReplaced()) return false;
        if (mc.player.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) > PLACE_RANGE * PLACE_RANGE) return false;
        return mc.level.isUnobstructed(Blocks.OBSIDIAN.defaultBlockState(), pos, CollisionContext.empty());
    }

    /** The click that places a block at pos, or null if there is nothing to click against and air place is off. */
    private static BlockHitResult clickFor(Minecraft mc, BlockPos pos) {
        for (Direction d : Direction.values()) {
            BlockPos nb = pos.relative(d);
            var st = mc.level.getBlockState(nb);
            if (st.isAir() || st.canBeReplaced() || !st.getFluidState().isEmpty()) continue;
            if (mc.level.getBlockEntity(nb) != null) continue; // chests, furnaces ... would open instead of placing
            Direction face = d.getOpposite();
            Vec3 at = Vec3.atCenterOf(nb).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
            return new BlockHitResult(at, face, nb, false);
        }
        if (!airPlace) return null;
        return new BlockHitResult(new Vec3(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5), Direction.UP, pos.below(), false);
    }

    private InteractionHand obsidianHand(Minecraft mc) {
        var p = mc.player;
        if (p.getOffhandItem().is(Items.OBSIDIAN)) return InteractionHand.OFF_HAND;
        if (p.getMainHandItem().is(Items.OBSIDIAN)) return InteractionHand.MAIN_HAND;
        for (int i = 0; i < 9; i++)
            if (p.getInventory().getItem(i).is(Items.OBSIDIAN)) {
                if (previousSlot == -1) previousSlot = p.getInventory().getSelectedSlot();
                p.getInventory().setSelectedSlot(i);
                return InteractionHand.MAIN_HAND;
            }
        return null;
    }

    @Override public void onTick(Minecraft mc) {
        var p = mc.player;
        if (mc.screen != null || mc.gameMode == null || p.isDeadOrDying()) return;

        Player target = null;
        double best = range * range;
        for (Player o : mc.level.players()) {
            if (o == p || o.isSpectator() || !o.isAlive() || Friends.isFriend(o)) continue;
            double d = p.distanceToSqr(o);
            if (d < best) { best = d; target = o; }
        }
        if (target == null) { restore(mc); return; }

        List<BlockPos> todo = new ArrayList<>();
        for (BlockPos pos : plan(target.blockPosition())) if (canPlace(mc, pos)) todo.add(pos);
        if (todo.isEmpty()) { restore(mc); return; }

        InteractionHand hand = obsidianHand(mc);
        if (hand == null) {
            if (warn++ % 100 == 0) ImperialClient.notify(mc, "AutoTrap: no obsidian in your hotbar");
            return;
        }
        int placed = 0;
        for (BlockPos pos : todo) {
            if (placed >= Math.max(1, perTick)) break;
            BlockHitResult hit = clickFor(mc, pos);
            if (hit == null) continue;
            mc.gameMode.useItemOn(p, hand, hit);
            p.swing(hand);
            placed++;
        }
    }
}
