package com.imperial.client.modules;

import com.imperial.client.ImperialClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;

import java.util.*;

/**
 * Ancient debris hunter. Scans every loaded chunk (the game's own palette check skips chunk slices that hold no
 * debris, so it is fast), draws an ESP box on each piece through the terrain, a tracer to the closest, and lists the
 * nearest with coordinates. Chat pings the first time a new piece shows up.
 * Works in any dimension, but debris only generates in the Nether (best around Y 8-22). Turn on Fullbright to see
 * the tunnels. A server running an anti-xray plugin may send decoy blocks, in which case some boxes will be fake.
 */
public final class NetheriteFinder extends Module {
    public static double maxDistance = 128;
    private static final int CHUNKS_PER_TICK = 4;
    private static final long RESCAN_MS = 15_000;

    private final Map<Long, List<BlockPos>> perChunk = new HashMap<>();
    private final Map<Long, Long> scannedAt = new HashMap<>();
    private final Set<Long> announced = new HashSet<>();
    private final List<BlockPos> all = new ArrayList<>();
    private int ticks;

    public NetheriteFinder() { super("netherite_finder", "NetheriteFinder", Category.WORLD); }

    @Override protected void onDisable(Minecraft mc) { perChunk.clear(); scannedAt.clear(); announced.clear(); synchronized (all) { all.clear(); } }

    @Override public void onTick(Minecraft mc) {
        int px = mc.player.chunkPosition().x, pz = mc.player.chunkPosition().z;
        int r = Math.min(mc.options.getEffectiveRenderDistance(), 24);
        long now = System.currentTimeMillis();
        int done = 0;
        outer:
        for (int d = 0; d <= r; d++)
            for (int cx = px - d; cx <= px + d; cx++)
                for (int cz = pz - d; cz <= pz + d; cz++) {
                    if (Math.max(Math.abs(cx - px), Math.abs(cz - pz)) != d) continue;
                    long key = ChunkPos.asLong(cx, cz);
                    Long last = scannedAt.get(key);
                    if (last != null && now - last < RESCAN_MS) continue;
                    ChunkAccess c = mc.level.getChunk(cx, cz, ChunkStatus.FULL, false);
                    if (!(c instanceof LevelChunk lc)) continue;
                    List<BlockPos> found = scan(lc);
                    if (found.isEmpty()) perChunk.remove(key); else perChunk.put(key, found);
                    scannedAt.put(key, now);
                    if (!found.isEmpty() && announced.add(key)) {
                        BlockPos first = found.get(0);
                        ImperialClient.notify(mc, "NetheriteFinder: " + found.size() + " ancient debris near " + first.getX() + ", " + first.getY() + ", " + first.getZ());
                    }
                    if (++done >= CHUNKS_PER_TICK) break outer;
                }
        if (ticks++ % 10 == 0) rebuild(mc);
    }

    private static List<BlockPos> scan(LevelChunk chunk) {
        List<BlockPos> out = new ArrayList<>();
        LevelChunkSection[] sections = chunk.getSections();
        ChunkPos cp = chunk.getPos();
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection s = sections[i];
            if (s == null || s.hasOnlyAir() || !s.maybeHas(st -> st.is(Blocks.ANCIENT_DEBRIS))) continue;
            int baseY = (chunk.getMinSectionY() + i) * 16;
            for (int x = 0; x < 16; x++)
                for (int y = 0; y < 16; y++)
                    for (int z = 0; z < 16; z++)
                        if (s.getBlockState(x, y, z).is(Blocks.ANCIENT_DEBRIS))
                            out.add(new BlockPos(cp.x * 16 + x, baseY + y, cp.z * 16 + z));
        }
        return out;
    }

    private void rebuild(Minecraft mc) {
        List<BlockPos> next = new ArrayList<>();
        for (List<BlockPos> l : perChunk.values())
            for (BlockPos bp : l) if (mc.level.getBlockState(bp).is(Blocks.ANCIENT_DEBRIS)) next.add(bp);
        var pl = mc.player;
        next.sort(Comparator.comparingDouble(b -> pl.distanceToSqr(b.getX() + .5, b.getY() + .5, b.getZ() + .5)));
        synchronized (all) { all.clear(); all.addAll(next); }
    }

    @Override public void onHud(GuiGraphics g, Minecraft mc, float delta) {
        Projector pr = ImperialClient.PROJECTOR;
        List<BlockPos> copy;
        synchronized (all) { copy = new ArrayList<>(all); }
        int y = 225, right = pr.width() - 4, shown = 0;
        String header = "Ancient debris (" + copy.size() + ")";
        g.drawString(mc.font, header, right - mc.font.width(header), y, 0xFFB06A3B, true);
        y += 11;
        boolean tracerDone = false;
        for (BlockPos bp : copy) {
            double dist = pr.distance(bp.getX() + .5, bp.getY() + .5, bp.getZ() + .5);
            if (dist > maxDistance) break; // sorted by distance, the rest are farther
            if (shown++ < 8) {
                String line = String.format(Locale.ROOT, "%d %d %d  %.0fm", bp.getX(), bp.getY(), bp.getZ(), dist);
                g.drawString(mc.font, line, right - mc.font.width(line), y, 0xFFFFFFFF, true);
                y += 10;
            }
            if (pr.drawBox(g, new AABB(bp), 0xFFFF8C3A, 0x40FF8C3A)) {
                double[] top = pr.project(bp.getX() + .5, bp.getY() + 1.4, bp.getZ() + .5);
                if (top != null) {
                    String label = String.format(Locale.ROOT, "debris  %.0fm", dist);
                    g.drawString(mc.font, label, (int) top[0] - mc.font.width(label) / 2, (int) top[1] - 8, 0xFFFFD0A0, true);
                }
            }
            if (!tracerDone) { pr.drawTracer(g, bp.getX() + .5, bp.getY() + .5, bp.getZ() + .5, 0xFFFF8C3A); tracerDone = true; }
        }
    }
}
