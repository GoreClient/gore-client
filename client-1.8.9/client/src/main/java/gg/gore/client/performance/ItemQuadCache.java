package gg.gore.client.performance;

import java.util.Arrays;
import java.util.WeakHashMap;
import net.minecraft.client.resource.model.BakedQuad;
import net.minecraft.util.math.Direction;

/** CPU-only retained packed item quad. The caller supplies the live resolved color. */
public final class ItemQuadCache {
    private static final int LIMIT = 4096;
    private final WeakHashMap<BakedQuad, Entry> cache = new WeakHashMap<>();
    private long hits, misses;
    public void clear() { cache.clear(); }
    public long hits() { return hits; }
    public long misses() { return misses; }

    /** Render-owner scratch lifetime: returned data must be consumed immediately and never mutated. */
    public int[] get(BakedQuad quad, int color) {
        if (quad.getClass() != BakedQuad.class) return null;
        int[] source = quad.getVertices();
        Direction face = quad.getFace();
        if (source.length != 28 || face == null) return null;
        Entry entry = cache.get(quad);
        if (entry != null && entry.color == color && entry.face == face && Arrays.equals(entry.source, source)) {
            hits++;
            return entry.packed;
        }
        misses++;
        if (cache.size() >= LIMIT) cache.clear();
        entry = new Entry(source, face, color);
        cache.put(quad, entry);
        return entry.packed;
    }

    private static final class Entry {
        final int[] source, packed;
        final Direction face;
        final int color;
        Entry(int[] data, Direction face, int color) {
            this.source = data.clone(); this.packed = source.clone(); this.face = face; this.color = color;
            int abgr = (color & 0xff00ff00) | (color & 255) << 16 | (color >>> 16 & 255);
            int normal = (face.getOffsetX() * 127 & 255) | (face.getOffsetY() * 127 & 255) << 8
                    | (face.getOffsetZ() * 127 & 255) << 16;
            for (int i = 0; i < 28; i += 7) {
                packed[i + 3] = abgr;
                packed[i + 6] = normal;
            }
        }
    }
}
