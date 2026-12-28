package com.imperial.client.modules;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;

/** Breaks every breakable block in a radius around you, a few per tick, nearest first. Skips air, liquids and bedrock. */
public final class Nuker extends Module {
    public static double radius = 4.0;
    public static int perTick = 4;
    public static boolean flatten = false; // only blocks at or above your feet (don't dig down)

    public Nuker() { super("nuker", "Nuker", Category.WORLD); }
    @Override public boolean persist() { return false; }

    @Override public void onTick(Minecraft mc) {
        var p = mc.player;
        if (p == null || mc.level == null || mc.gameMode == null || mc.screen != null) return;
        int r = (int) Math.ceil(radius), done = 0;
        BlockPos base = p.blockPosition();
        BlockPos best;
        for (int n = 0; n < perTick; n++) {
            best = null; double bd = radius * radius;
            for (int x = -r; x <= r; x++) for (int y = -r; y <= r; y++) for (int z = -r; z <= r; z++) {
                BlockPos bp = base.offset(x, y, z);
                if (flatten && bp.getY() < base.getY()) continue;
                var st = mc.level.getBlockState(bp);
                if (st.isAir() || !st.getFluidState().isEmpty() || st.getDestroySpeed(mc.level, bp) < 0) continue;
                double d = p.getEyePosition().distanceToSqr(bp.getX() + .5, bp.getY() + .5, bp.getZ() + .5);
                if (d < bd) { bd = d; best = bp; }
            }
            if (best == null) return;
            mc.gameMode.startDestroyBlock(best, Direction.UP);
            mc.gameMode.continueDestroyBlock(best, Direction.UP);
            p.swing(InteractionHand.MAIN_HAND);
            if (++done >= perTick) return;
        }
    }
}
