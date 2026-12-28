package com.imperial.client.modules;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A loaded build: a list of non-air blocks with positions relative to the schematic's own corner (0,0,0), each with
 * its full blockstate string like "minecraft:oak_stairs[facing=north,half=bottom]".
 * Reads Sponge .schem (v2 and v3), vanilla structure .nbt, and Litematica .litematic (all regions merged).
 */
public final class Schematic {
    public record Entry(int x, int y, int z, String state) {}

    public final String name;
    public final List<Entry> blocks = new ArrayList<>();
    public int width, height, length;

    private Schematic(String name) { this.name = name; }

    private static boolean isAir(String state) {
        return state.startsWith("minecraft:air") || state.startsWith("minecraft:cave_air") || state.startsWith("minecraft:void_air");
    }

    private void add(int x, int y, int z, String state) {
        if (state == null || isAir(state)) return;
        blocks.add(new Entry(x, y, z, state));
        width = Math.max(width, x + 1);
        height = Math.max(height, y + 1);
        length = Math.max(length, z + 1);
    }

    /** "minecraft:name" + "[k=v,...]" from a palette compound {Name, Properties}. */
    private static String stateOf(Object paletteEntry) {
        Map<String, Object> m = Nbt.map(paletteEntry);
        if (m == null) return null;
        String name = Nbt.s(m.get("Name"));
        Map<String, Object> props = Nbt.map(m.get("Properties"));
        if (props == null || props.isEmpty()) return name;
        StringBuilder sb = new StringBuilder(name).append('[');
        boolean first = true;
        for (var e : new TreeMap<>(props).entrySet()) {
            if (!first) sb.append(',');
            sb.append(e.getKey()).append('=').append(e.getValue());
            first = false;
        }
        return sb.append(']').toString();
    }

    public static Schematic load(Path file) throws IOException {
        String fn = file.getFileName().toString();
        String base = fn.contains(".") ? fn.substring(0, fn.lastIndexOf('.')) : fn;
        Map<String, Object> root = Nbt.readRoot(Files.readAllBytes(file));
        Schematic s = new Schematic(base);
        if (root.containsKey("Regions")) s.loadLitematic(root);
        else if (root.containsKey("Schematic") || root.containsKey("BlockData")) s.loadSponge(root);
        else if (root.containsKey("palette") && root.containsKey("blocks")) s.loadStructure(root);
        else throw new IOException("unrecognised schematic format (expected .schem, .nbt or .litematic)");
        if (s.blocks.isEmpty()) throw new IOException("schematic has no blocks");
        return s;
    }

    // ---------------- Sponge .schem ----------------
    private void loadSponge(Map<String, Object> root) throws IOException {
        Map<String, Object> sc = Nbt.map(root.get("Schematic"));
        if (sc == null) sc = root;
        int w = Nbt.i(sc.get("Width")), h = Nbt.i(sc.get("Height")), l = Nbt.i(sc.get("Length"));
        Map<String, Object> palette, blocksTag = Nbt.map(sc.get("Blocks"));
        byte[] data;
        if (blocksTag != null) { palette = Nbt.map(blocksTag.get("Palette")); data = (byte[]) blocksTag.get("Data"); } // v3
        else { palette = Nbt.map(sc.get("Palette")); data = (byte[]) sc.get("BlockData"); }                           // v2
        if (palette == null || data == null) throw new IOException("bad .schem: no palette/data");
        String[] byId = new String[palette.size() + 1];
        for (var e : palette.entrySet()) {
            int id = Nbt.i(e.getValue());
            if (id >= byId.length) { String[] n = new String[id + 1]; System.arraycopy(byId, 0, n, 0, byId.length); byId = n; }
            byId[id] = e.getKey();
        }
        int pos = 0, idx = 0, total = w * h * l;
        while (pos < data.length && idx < total) {
            int value = 0, shift = 0;
            while (true) {
                int b = data[pos++] & 0xFF;
                value |= (b & 0x7F) << shift;
                if ((b & 0x80) == 0) break;
                shift += 7;
            }
            int x = idx % w, z = (idx / w) % l, y = idx / (w * l);
            add(x, y, z, value < byId.length ? byId[value] : null);
            idx++;
        }
        width = Math.max(width, w); height = Math.max(height, h); length = Math.max(length, l);
    }

    // ---------------- vanilla structure .nbt ----------------
    private void loadStructure(Map<String, Object> root) {
        List<Object> palette = Nbt.list(root.get("palette"));
        List<String> states = new ArrayList<>();
        for (Object o : palette) states.add(stateOf(o));
        for (Object o : Nbt.list(root.get("blocks"))) {
            Map<String, Object> b = Nbt.map(o);
            List<Object> p = Nbt.list(b.get("pos"));
            int st = Nbt.i(b.get("state"));
            add(Nbt.i(p.get(0)), Nbt.i(p.get(1)), Nbt.i(p.get(2)), st < states.size() ? states.get(st) : null);
        }
    }

    // ---------------- Litematica .litematic ----------------
    private void loadLitematic(Map<String, Object> root) throws IOException {
        Map<String, Object> regions = Nbt.map(root.get("Regions"));
        // first pass: find the minimum corner across regions so everything lands at non-negative coordinates
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        for (Object ro : regions.values()) {
            Map<String, Object> r = Nbt.map(ro), pos = Nbt.map(r.get("Position")), size = Nbt.map(r.get("Size"));
            minX = Math.min(minX, Nbt.i(pos.get("x")) + Math.min(0, Nbt.i(size.get("x")) + 1));
            minY = Math.min(minY, Nbt.i(pos.get("y")) + Math.min(0, Nbt.i(size.get("y")) + 1));
            minZ = Math.min(minZ, Nbt.i(pos.get("z")) + Math.min(0, Nbt.i(size.get("z")) + 1));
        }
        for (Object ro : regions.values()) {
            Map<String, Object> r = Nbt.map(ro), pos = Nbt.map(r.get("Position")), size = Nbt.map(r.get("Size"));
            int sx = Nbt.i(size.get("x")), sy = Nbt.i(size.get("y")), sz = Nbt.i(size.get("z"));
            int ax = Math.abs(sx), ay = Math.abs(sy), az = Math.abs(sz);
            int ox = Nbt.i(pos.get("x")) + Math.min(0, sx + 1) - minX;
            int oy = Nbt.i(pos.get("y")) + Math.min(0, sy + 1) - minY;
            int oz = Nbt.i(pos.get("z")) + Math.min(0, sz + 1) - minZ;
            List<Object> paletteTag = Nbt.list(r.get("BlockStatePalette"));
            List<String> palette = new ArrayList<>();
            for (Object o : paletteTag) palette.add(stateOf(o));
            long[] bits = (long[]) r.get("BlockStates");
            if (bits == null) throw new IOException("bad .litematic region: no BlockStates");
            int per = Math.max(2, 32 - Integer.numberOfLeadingZeros(Math.max(1, palette.size() - 1)));
            long mask = (1L << per) - 1;
            long total = (long) ax * ay * az;
            for (long i = 0; i < total; i++) {
                long bitIndex = i * per;
                int li = (int) (bitIndex >>> 6), off = (int) (bitIndex & 63);
                if (li >= bits.length) break;
                long v = (bits[li] >>> off) & mask;
                if (off + per > 64 && li + 1 < bits.length) v |= (bits[li + 1] << (64 - off)) & mask;
                int x = (int) (i % ax), z = (int) ((i / ax) % az), y = (int) (i / ((long) ax * az));
                add(ox + x, oy + y, oz + z, v < palette.size() ? palette.get((int) v) : null);
            }
        }
    }
}
