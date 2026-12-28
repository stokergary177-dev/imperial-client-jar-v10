package com.imperial.client.modules;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Tiny dependency-free NBT reader (so schematic loading never depends on Minecraft's own NBT classes, which
 * changed shape between versions). Compounds become Map&lt;String,Object&gt;, lists become List&lt;Object&gt;,
 * numbers become their boxed Java type, arrays stay primitive arrays.
 */
final class Nbt {
    private Nbt() {}

    @SuppressWarnings("unchecked")
    static Map<String, Object> readRoot(byte[] data) throws IOException {
        if (data.length > 2 && (data[0] & 0xFF) == 0x1F && (data[1] & 0xFF) == 0x8B) {
            try (GZIPInputStream gz = new GZIPInputStream(new ByteArrayInputStream(data))) { data = gz.readAllBytes(); }
        }
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        int type = in.readUnsignedByte();
        if (type != 10) throw new IOException("not an NBT compound file");
        in.readUTF(); // root name
        return (Map<String, Object>) read(in, 10);
    }

    private static Object read(DataInputStream in, int type) throws IOException {
        switch (type) {
            case 1: return in.readByte();
            case 2: return in.readShort();
            case 3: return in.readInt();
            case 4: return in.readLong();
            case 5: return in.readFloat();
            case 6: return in.readDouble();
            case 7: { byte[] a = new byte[in.readInt()]; in.readFully(a); return a; }
            case 8: return in.readUTF();
            case 9: {
                int t = in.readUnsignedByte(), n = in.readInt();
                List<Object> l = new ArrayList<>(Math.max(0, n));
                for (int i = 0; i < n; i++) l.add(read(in, t));
                return l;
            }
            case 10: {
                Map<String, Object> m = new LinkedHashMap<>();
                while (true) {
                    int t = in.readUnsignedByte();
                    if (t == 0) break;
                    String name = in.readUTF();
                    m.put(name, read(in, t));
                }
                return m;
            }
            case 11: { int[] a = new int[in.readInt()]; for (int i = 0; i < a.length; i++) a[i] = in.readInt(); return a; }
            case 12: { long[] a = new long[in.readInt()]; for (int i = 0; i < a.length; i++) a[i] = in.readLong(); return a; }
            default: throw new IOException("unknown NBT tag type " + type);
        }
    }

    // ---- small typed accessors ----
    @SuppressWarnings("unchecked")
    static Map<String, Object> map(Object o) { return o instanceof Map ? (Map<String, Object>) o : null; }
    @SuppressWarnings("unchecked")
    static List<Object> list(Object o) { return o instanceof List ? (List<Object>) o : null; }
    static int i(Object o) { return o instanceof Number n ? n.intValue() : 0; }
    static String s(Object o) { return o instanceof String str ? str : null; }
}
