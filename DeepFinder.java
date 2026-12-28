package com.imperial.client.modules;

import com.imperial.client.Friends;
import com.imperial.client.ImperialClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * Finds players hiding underground. Every player your game knows about (the server sends everyone inside its
 * entity-tracking distance, which is usually well past render distance) is drawn through the terrain with their
 * depth below the surface, a tracer line, and a list on the right with coordinates. A chat alert fires the first
 * time someone is seen deeper than "min depth".
 *
 * Limit: the server only tells your client about players it tracks near you. A player outside that distance is not
 * in the game's data at all, so no client can draw them. Combine with TrailTracker / NewChunks for farther clues.
 * In the Nether and End there is no "surface", so everyone is just listed with coordinates.
 */
public final class DeepFinder extends Module {
    public static double minDepth = 6;

    private record Entry(String name, Vec3 pos, int depth, double dist) {}
    private final List<Entry> entries = new ArrayList<>();
    private final Set<String> alerted = new HashSet<>();
    private int ticks;

    public DeepFinder() { super("deep_finder", "DeepFinder", Category.WORLD); }

    @Override protected void onDisable(Minecraft mc) { entries.clear(); alerted.clear(); }

    private static int depth(Minecraft mc, Player o) {
        if (mc.level.dimension() != Level.OVERWORLD) return 0;
        BlockPos bp = o.blockPosition();
        int surface = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING, bp.getX(), bp.getZ());
        return Math.max(0, surface - bp.getY());
    }

    @Override public void onTick(Minecraft mc) {
        if (ticks++ % 5 != 0) return;
        List<Entry> next = new ArrayList<>();
        Set<String> deepNow = new HashSet<>();
        for (Player o : mc.level.players()) {
            if (o == mc.player || o.isSpectator()) continue;
            int d = depth(mc, o);
            String name = o.getName().getString();
            next.add(new Entry(name, o.position(), d, mc.player.distanceTo(o)));
            if (d >= minDepth) {
                deepNow.add(name);
                if (alerted.add(name) && !Friends.isFriend(o))
                    ImperialClient.notify(mc, "DeepFinder: " + name + " underground at " + (int) o.getX() + ", " + o.getBlockY() + ", " + (int) o.getZ() + " (" + d + " deep)");
            }
        }
        alerted.retainAll(deepNow); // seen on the surface again -> alert again next time they dig in
        next.sort(Comparator.comparingDouble(Entry::dist));
        synchronized (entries) { entries.clear(); entries.addAll(next); }
    }

    @Override public void onHud(GuiGraphics g, Minecraft mc, float delta) {
        Projector pr = ImperialClient.PROJECTOR;
        int y = 125, right = pr.width() - 4;
        List<Entry> copy;
        synchronized (entries) { copy = new ArrayList<>(entries); }
        String header = "DeepFinder (" + copy.size() + ")";
        g.drawString(mc.font, header, right - mc.font.width(header), y, 0xFF55FFFF, true);
        y += 11;
        int shown = 0;
        for (Entry e : copy) {
            boolean deep = e.depth() >= minDepth;
            int color = deep ? 0xFF55FFFF : 0xFFFFFFFF;
            if (shown++ < 8) {
                String line = String.format(Locale.ROOT, "%s  %d %d %d%s  %.0fm", e.name(), (int) e.pos().x, (int) e.pos().y, (int) e.pos().z,
                        deep ? "  v" + e.depth() : "", e.dist());
                g.drawString(mc.font, line, right - mc.font.width(line), y, color, true);
                y += 10;
            }
            AABB box = new AABB(e.pos().x - 0.3, e.pos().y, e.pos().z - 0.3, e.pos().x + 0.3, e.pos().y + 1.8, e.pos().z + 0.3);
            if (pr.drawBox(g, box, color, deep ? 0x2055FFFF : 0x10FFFFFF)) {
                double[] top = pr.project(e.pos().x, e.pos().y + 2.1, e.pos().z);
                if (top != null) {
                    String label = e.name() + (deep ? "  " + e.depth() + " deep" : "") + "  Y" + (int) e.pos().y;
                    g.drawString(mc.font, label, (int) top[0] - mc.font.width(label) / 2, (int) top[1] - 8, color, true);
                }
            }
            if (deep) pr.drawTracer(g, e.pos().x, e.pos().y + 0.9, e.pos().z, 0xFF55FFFF);
        }
    }
}
