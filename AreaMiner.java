package com.imperial.client.modules;

import com.imperial.client.ImperialClient;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * Mines out a box for you. Define the box, then switch the module on:
 *   /areaminer size <sideways> <up> <forward>   box in front of you: centred left-right on you, <up> blocks up from your
 *                                               feet (negative = down), <forward> blocks the way you are facing
 *   /areaminer pos1   and   /areaminer pos2     use two exact corners (stand on each and run it)
 *   /areaminer info     /areaminer clear
 * It stays inside the box: mines everything it can reach (highest first, so you are never standing on the next block),
 * walks to the rest, pillars up with cobble/dirt/etc. from your hotbar when the rest is overhead, switches to the
 * fastest tool, skips anything touching lava, and turns itself off when the box is clear. Bedrock and fluids are left.
 * Moving the mouse / pressing keys yourself fights it; let it run.
 */
public final class AreaMiner extends Module {
    public static int maxVolume = 60000;
    private static final double REACH = 4.4;
    private static final Set<Item> FILL = Set.of(Items.COBBLESTONE, Items.DIRT, Items.NETHERRACK, Items.COBBLED_DEEPSLATE,
            Items.STONE, Items.TUFF, Items.ANDESITE, Items.DIORITE, Items.GRANITE, Items.BLACKSTONE);

    private static BlockPos pos1, pos2, boxMin, boxMax;
    private static AreaMiner instance;

    private final List<BlockPos> todo = new ArrayList<>();
    private final Set<Long> skipped = new HashSet<>();
    private BlockPos current;
    private int previousSlot = -1, ticks, lastProgress, total;
    private Vec3 lastPos = Vec3.ZERO;

    public AreaMiner() { super("area_miner", "AreaMiner", Category.WORLD); instance = this; }
    @Override public boolean persist() { return false; }

    // ---------- box setup ----------

    private static void setBox(BlockPos a, BlockPos b) {
        boxMin = new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()));
        boxMax = new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ()));
    }

    private static long volume() {
        if (boxMin == null) return 0;
        return (long) (boxMax.getX() - boxMin.getX() + 1) * (boxMax.getY() - boxMin.getY() + 1) * (boxMax.getZ() - boxMin.getZ() + 1);
    }

    private static boolean inBox(BlockPos b) {
        return boxMin != null && b.getX() >= boxMin.getX() && b.getX() <= boxMax.getX()
                && b.getY() >= boxMin.getY() && b.getY() <= boxMax.getY()
                && b.getZ() >= boxMin.getZ() && b.getZ() <= boxMax.getZ();
    }

    public static void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) ->
                dispatcher.register(ClientCommandManager.literal("areaminer")
                        .then(ClientCommandManager.literal("size")
                                .then(ClientCommandManager.argument("sideways", IntegerArgumentType.integer(1, 200))
                                        .then(ClientCommandManager.argument("up", IntegerArgumentType.integer(-200, 200))
                                                .then(ClientCommandManager.argument("forward", IntegerArgumentType.integer(1, 200))
                                                        .executes(ctx -> {
                                                            Minecraft mc = Minecraft.getInstance();
                                                            if (mc.player == null) return 0;
                                                            int w = IntegerArgumentType.getInteger(ctx, "sideways");
                                                            int up = IntegerArgumentType.getInteger(ctx, "up");
                                                            int fw = IntegerArgumentType.getInteger(ctx, "forward");
                                                            BlockPos base = mc.player.blockPosition();
                                                            Direction f = mc.player.getDirection();
                                                            int fx = f.getStepX(), fz = f.getStepZ();
                                                            int rx = -fz, rz = fx; // your right-hand side
                                                            int left = w / 2, rightN = w - left - 1;
                                                            BlockPos a = base.offset(fx - rx * left, 0, fz - rz * left);
                                                            BlockPos b = base.offset(fx * fw + rx * rightN, 0, fz * fw + rz * rightN);
                                                            int y0 = up >= 0 ? base.getY() : base.getY() + up;
                                                            int y1 = up >= 0 ? base.getY() + up - 1 : base.getY() - 1;
                                                            if (up == 0) { y0 = base.getY(); y1 = base.getY(); }
                                                            setBox(new BlockPos(a.getX(), y0, a.getZ()), new BlockPos(b.getX(), y1, b.getZ()));
                                                            return report(ctx.getSource(), "Box set");
                                                        })))))
                        .then(ClientCommandManager.literal("pos1").executes(ctx -> {
                            Minecraft mc = Minecraft.getInstance();
                            pos1 = mc.player.blockPosition();
                            if (pos2 != null) setBox(pos1, pos2);
                            return report(ctx.getSource(), "Corner 1 = " + pos1.toShortString());
                        }))
                        .then(ClientCommandManager.literal("pos2").executes(ctx -> {
                            Minecraft mc = Minecraft.getInstance();
                            pos2 = mc.player.blockPosition();
                            if (pos1 != null) setBox(pos1, pos2);
                            return report(ctx.getSource(), "Corner 2 = " + pos2.toShortString());
                        }))
                        .then(ClientCommandManager.literal("info").executes(ctx -> report(ctx.getSource(), "Box")))
                        .then(ClientCommandManager.literal("clear").executes(ctx -> {
                            pos1 = pos2 = boxMin = boxMax = null;
                            ctx.getSource().sendFeedback(Component.literal("[IMPERIAL] AreaMiner box cleared"));
                            return 1;
                        }))));
    }

    private static int report(net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource src, String what) {
        String msg = boxMin == null ? what + " (set the second corner or use /areaminer size)"
                : what + ": " + boxMin.toShortString() + " to " + boxMax.toShortString() + "  (" + volume() + " blocks"
                + (volume() > maxVolume ? " - TOO BIG, max " + maxVolume : "") + ")";
        src.sendFeedback(Component.literal("[IMPERIAL] AreaMiner " + msg));
        return 1;
    }

    // ---------- run ----------

    private static boolean minable(Minecraft mc, BlockPos pos) {
        BlockState s = mc.level.getBlockState(pos);
        return !s.isAir() && s.getFluidState().isEmpty() && !s.is(Blocks.BEDROCK) && s.getDestroySpeed(mc.level, pos) >= 0;
    }

    private static boolean nearLava(Minecraft mc, BlockPos pos) {
        for (Direction d : Direction.values())
            if (mc.level.getBlockState(pos.relative(d)).getFluidState().is(FluidTags.LAVA)) return true;
        return false;
    }

    @Override protected void onEnable(Minecraft mc) {
        if (boxMin == null) { ImperialClient.notify(mc, "AreaMiner: no box. Use /areaminer size <sideways> <up> <forward>"); setEnabled(false); return; }
        if (volume() > maxVolume) { ImperialClient.notify(mc, "AreaMiner: box too big (" + volume() + " blocks, max " + maxVolume + ")"); setEnabled(false); return; }
        todo.clear();
        skipped.clear();
        current = null;
        for (int x = boxMin.getX(); x <= boxMax.getX(); x++)
            for (int z = boxMin.getZ(); z <= boxMax.getZ(); z++)
                for (int y = boxMin.getY(); y <= boxMax.getY(); y++) {
                    BlockPos bp = new BlockPos(x, y, z);
                    if (mc.level.hasChunkAt(bp) && minable(mc, bp)) todo.add(bp);
                }
        total = todo.size();
        ticks = 0;
        lastProgress = 0;
        lastPos = mc.player.position();
        ImperialClient.notify(mc, "AreaMiner: " + total + " blocks to mine");
        if (total == 0) setEnabled(false);
    }

    @Override protected void onDisable(Minecraft mc) {
        if (mc == null) return;
        mc.options.keyUp.setDown(false);
        mc.options.keyJump.setDown(false);
        if (mc.player != null && previousSlot != -1) mc.player.getInventory().setSelectedSlot(previousSlot);
        previousSlot = -1;
        todo.clear();
        current = null;
    }

    private void stopMoving(Minecraft mc) {
        mc.options.keyUp.setDown(false);
        mc.options.keyJump.setDown(false);
    }

    @Override public void onTick(Minecraft mc) {
        var p = mc.player;
        if (mc.screen != null || mc.gameMode == null || p.isDeadOrDying()) { stopMoving(mc); return; }
        ticks++;
        if (ticks % 40 == 0) todo.removeIf(b -> skipped.contains(b.asLong()) || !minable(mc, b));
        if (todo.isEmpty()) {
            stopMoving(mc);
            ImperialClient.notify(mc, "AreaMiner: area cleared");
            setEnabled(false);
            return;
        }

        if (current != null && (!minable(mc, current) || skipped.contains(current.asLong()) || reachDist(p, current) > REACH)) {
            if (!minable(mc, current)) lastProgress = ticks;
            current = null;
        }
        if (current == null) current = pickInReach(mc);

        if (current != null) {
            stopMoving(mc);
            mine(mc, current);
        } else {
            BlockPos far = nearest(mc);
            if (far == null) { stopMoving(mc); return; }
            approach(mc, far);
        }

        // stuck detection: no block mined and barely moved for 6 seconds -> give up on that target
        if (p.position().distanceToSqr(lastPos) > 1.0) { lastPos = p.position(); lastProgress = ticks; }
        if (ticks - lastProgress > 120) {
            BlockPos bad = current != null ? current : nearest(mc);
            if (bad != null) skipped.add(bad.asLong());
            current = null;
            lastProgress = ticks;
            lastPos = p.position();
        }
    }

    private static double reachDist(net.minecraft.world.entity.Entity p, BlockPos b) {
        return p.getEyePosition().distanceTo(Vec3.atCenterOf(b));
    }

    /** Highest block in reach first (so you do not remove your own footing), then the closest. */
    private BlockPos pickInReach(Minecraft mc) {
        var p = mc.player;
        Vec3 eye = p.getEyePosition();
        BlockPos best = null;
        double bestD = 0;
        for (int i = 0; i < todo.size(); i++) {
            BlockPos b = todo.get(i);
            double d = eye.distanceToSqr(b.getX() + .5, b.getY() + .5, b.getZ() + .5);
            if (d > REACH * REACH) continue;
            if (skipped.contains(b.asLong()) || !minable(mc, b)) continue;
            if (nearLava(mc, b)) { skipped.add(b.asLong()); continue; }
            if (best == null || b.getY() > best.getY() || (b.getY() == best.getY() && d < bestD)) { best = b; bestD = d; }
        }
        return best;
    }

    private BlockPos nearest(Minecraft mc) {
        Vec3 eye = mc.player.getEyePosition();
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (BlockPos b : todo) {
            if (skipped.contains(b.asLong())) continue;
            double d = eye.distanceToSqr(b.getX() + .5, b.getY() + .5, b.getZ() + .5);
            if (d < bestD) { bestD = d; best = b; }
        }
        return best;
    }

    private void mine(Minecraft mc, BlockPos pos) {
        var p = mc.player;
        BlockState state = mc.level.getBlockState(pos);
        int bestSlot = p.getInventory().getSelectedSlot();
        float bestSpeed = p.getInventory().getItem(bestSlot).getDestroySpeed(state);
        for (int i = 0; i < 9; i++) {
            float sp = p.getInventory().getItem(i).getDestroySpeed(state);
            if (sp > bestSpeed + 0.01f) { bestSpeed = sp; bestSlot = i; }
        }
        if (bestSlot != p.getInventory().getSelectedSlot()) {
            if (previousSlot == -1) previousSlot = p.getInventory().getSelectedSlot();
            p.getInventory().setSelectedSlot(bestSlot);
        }
        Direction face = Direction.getApproximateNearest(p.getX() - (pos.getX() + .5), p.getEyeY() - (pos.getY() + .5), p.getZ() - (pos.getZ() + .5));
        mc.gameMode.continueDestroyBlock(pos, face);
        p.swing(InteractionHand.MAIN_HAND);
    }

    /** Nothing in reach: walk toward the closest remaining block, or pillar up / dig down to it. */
    private void approach(Minecraft mc, BlockPos tgt) {
        var p = mc.player;
        double dx = tgt.getX() + .5 - p.getX(), dz = tgt.getZ() + .5 - p.getZ();
        double horiz = Math.sqrt(dx * dx + dz * dz);

        if (horiz <= 1.8 && tgt.getY() > p.getY() + 1) { pillar(mc); return; }

        if (horiz <= 1.8 && tgt.getY() < p.getY() - 2) { // dig straight down, if the floor is inside the box
            BlockPos under = p.blockPosition().below();
            if (inBox(under) && minable(mc, under) && !nearLava(mc, under)) { stopMoving(mc); mine(mc, under); return; }
        }

        p.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
        mc.options.keyUp.setDown(horiz > 0.5);
        mc.options.keyJump.setDown(p.horizontalCollision && p.onGround());
    }

    private void pillar(Minecraft mc) {
        var p = mc.player;
        mc.options.keyUp.setDown(false);
        int slot = -1;
        for (int i = 0; i < 9 && slot == -1; i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (!s.isEmpty() && FILL.contains(s.getItem())) slot = i;
        }
        if (slot == -1) {
            if (ticks % 100 == 0) ImperialClient.notify(mc, "AreaMiner: need cobblestone/dirt in your hotbar to climb");
            mc.options.keyJump.setDown(false);
            return;
        }
        mc.options.keyJump.setDown(p.onGround());
        BlockPos cell = new BlockPos((int) Math.floor(p.getX()), (int) Math.floor(p.getY()) - 1, (int) Math.floor(p.getZ()));
        if (!p.onGround() && mc.level.getBlockState(cell).canBeReplaced()) {
            if (previousSlot == -1) previousSlot = p.getInventory().getSelectedSlot();
            p.getInventory().setSelectedSlot(slot);
            mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND,
                    new BlockHitResult(new Vec3(cell.getX() + 0.5, cell.getY(), cell.getZ() + 0.5), Direction.UP, cell.below(), false));
            p.swing(InteractionHand.MAIN_HAND);
        }
    }

    @Override public void onHud(GuiGraphics g, Minecraft mc, float delta) {
        String s = "AreaMiner: " + todo.size() + " / " + total + " blocks left";
        Projector pr = ImperialClient.PROJECTOR;
        g.drawString(mc.font, s, pr.width() / 2 - mc.font.width(s) / 2, 20, 0xFFFFD700, true);
    }
}
