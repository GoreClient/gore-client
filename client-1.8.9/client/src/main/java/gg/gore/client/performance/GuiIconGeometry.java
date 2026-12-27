package gg.gore.client.performance;

import com.google.common.collect.ImmutableList;
import java.lang.ref.WeakReference;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.VertexFormat;
import net.minecraft.client.resource.model.BakedQuad;
import net.minecraft.util.math.Direction;

/** One complete un-tinted GUI model stream, in vanilla face and general-quad order. */
public final class GuiIconGeometry {
    private static final int SLOTS = 128, MIN_QUADS = 6, MAX_QUADS = 128;
    private static final int WORDS = 28, STRIDE = 7;
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final Class<?> EMPTY = Collections.emptyList().getClass();
    private static final Class<?> SINGLE = Collections.singletonList(0).getClass();
    private static final Class<?> ARRAY_LIST_VIEW = Arrays.asList(0).getClass();
    private static final Class<?> IMMUTABLE_EMPTY = ImmutableList.of().getClass();
    private static final Class<?> IMMUTABLE_SINGLE = ImmutableList.of(0).getClass();
    private static final Class<?> IMMUTABLE_REGULAR = ImmutableList.of(0, 1).getClass();
    private final Entry[] entries = new Entry[SLOTS];
    // First observation uses a primitive only: a stream of one-off models does not
    // allocate snapshots or inspect vertices. Colliding identity hashes can only
    // affect admission; the actual cache always uses reference identity.
    private final int[] seen = new int[SLOTS];
    private final boolean[] observed = new boolean[SLOTS];
    private long hits, builds, fallback;

    public long hits() { return hits; }
    public long builds() { return builds; }
    public long fallback() { return fallback; }
    public int retainedPayloadBytes() {
        int size = 0;
        for (Entry e : entries) if (e != null && e.words != null) size += e.words.length * 4;
        return size;
    }
    public void clear() {
        Arrays.fill(entries, null);
        Arrays.fill(observed, false);
    }

    /** The caller has already begun the original empty model buffer. False leaves it untouched. */
    public boolean append(BufferBuilder buffer, Object model, List<List<BakedQuad>> faces,
                          List<BakedQuad> general, boolean building, boolean uncolored,
                          int elementIndex, IntBuffer ints) {
        if (model == null || ByteOrder.nativeOrder() != ByteOrder.LITTLE_ENDIAN
                || buffer.getClass() != BufferBuilder.class || buffer.getVertexCount() != 0
                || !building || uncolored || elementIndex != 0 || ints == null
                || !compatible(buffer)) return reject();
        int hash = System.identityHashCode(model);
        int slot = hash & (SLOTS - 1);
        Entry e = entries[slot];
        if (e != null && e.key.get() == model) {
            if (e.words == null) return reject();
            if (!fits(ints, e.words.length)) return reject();
            if (!matches(faces, general, e.words)) {
                // Mutation may be animation or unusual pack data. Stay on the
                // original renderer until the next resource generation.
                entries[slot] = new Entry(model, null);
                return reject();
            }
            buffer.vertices(e.words);
            hits++;
            return true;
        }
        if (!observed[slot] || seen[slot] != hash) {
            observed[slot] = true;
            seen[slot] = hash;
            return reject();
        }
        int count = count(faces, general);
        if (count < MIN_QUADS || count > MAX_QUADS) {
            entries[slot] = new Entry(model, null);
            return reject();
        }
        if (!fits(ints, count * WORDS)) return reject();
        int[] packed = new int[count * WORDS];
        if (!walk(faces, general, packed, false)) {
            entries[slot] = new Entry(model, null);
            return reject();
        }
        buffer.vertices(packed);
        entries[slot] = new Entry(model, packed);
        builds++;
        return true;
    }

    private boolean reject() { fallback++; return false; }
    private static boolean fits(IntBuffer ints, int words) {
        return ints.remaining() >= words && ints.limit() >= words;
    }
    private static boolean compatible(BufferBuilder buffer) {
        VertexFormat f = buffer.getFormat();
        return f == DefaultVertexFormat.BLOCK_NORMALS && f.getIntSize() == STRIDE
                && f.getElementCount() == 5 && buffer.getDrawMode() == 7
                && f.getElement(0) == DefaultVertexFormat.POSITION_ELEMENT
                && f.getElement(1) == DefaultVertexFormat.COLOR_ELEMENT
                && f.getElement(2) == DefaultVertexFormat.UV0_ELEMENT
                && f.getElement(3) == DefaultVertexFormat.NORMAL_ELEMENT
                && f.getElement(4) == DefaultVertexFormat.PADDING_ELEMENT;
    }
    private static boolean ordinary(List<?> list) {
        if (list == null) return false;
        Class<?> type = list.getClass();
        return type == ArrayList.class || type == EMPTY || type == SINGLE
                || type == ARRAY_LIST_VIEW || type == IMMUTABLE_EMPTY
                || type == IMMUTABLE_SINGLE || type == IMMUTABLE_REGULAR;
    }
    private static boolean ordinaryFaces(List<?> faces) {
        return ordinary(faces) && faces.size() == DIRECTIONS.length;
    }
    private static int count(List<List<BakedQuad>> faces, List<BakedQuad> general) {
        if (!ordinaryFaces(faces) || !ordinary(general)) return -1;
        int count = general.size();
        if (count > MAX_QUADS) return -1;
        for (Direction d : DIRECTIONS) {
            Object value = faces.get(d.ordinal());
            if (!(value instanceof List) || !ordinary((List<?>) value)) return -1;
            int n = ((List<?>) value).size();
            if (n > MAX_QUADS - count) return -1;
            count += n;
        }
        return count;
    }
    private static boolean matches(List<List<BakedQuad>> faces, List<BakedQuad> general, int[] packed) {
        return walk(faces, general, packed, true);
    }
    private static boolean walk(List<List<BakedQuad>> faces, List<BakedQuad> general,
                                int[] packed, boolean compare) {
        if (!ordinaryFaces(faces)) return false;
        int pos = 0;
        for (int face = 0; face <= DIRECTIONS.length; face++) {
            Object value = face == DIRECTIONS.length ? general : faces.get(DIRECTIONS[face].ordinal());
            if (!(value instanceof List) || !ordinary((List<?>) value)) return false;
            List<?> quads = (List<?>) value;
            int size = quads.size();
            if (size > (packed.length - pos) / WORDS) return false;
            for (int q = 0; q < size; q++) {
                Object raw = quads.get(q);
                if (raw == null || raw.getClass() != BakedQuad.class) return false;
                BakedQuad quad = (BakedQuad) raw;
                // Never cache calls to Item.getDisplayColor (NBT, metadata, custom
                // item and anaglyph decisions remain completely in vanilla).
                if (quad.hasTint() || quad.getFace() == null) return false;
                int[] data = quad.getVertices();
                if (data == null || data.length != WORDS) return false;
                Direction d = quad.getFace();
                int normal = (d.getOffsetX() * 127 & 255)
                        | (d.getOffsetY() * 127 & 255) << 8
                        | (d.getOffsetZ() * 127 & 255) << 16;
                for (int v = 0; v < WORDS; v += STRIDE, pos += STRIDE) {
                    if (compare) {
                        if (packed[pos] != data[v] || packed[pos+1] != data[v+1]
                                || packed[pos+2] != data[v+2] || packed[pos+4] != data[v+4]
                                || packed[pos+5] != data[v+5] || packed[pos+6] != normal) return false;
                    } else {
                        packed[pos] = data[v]; packed[pos+1] = data[v+1]; packed[pos+2] = data[v+2];
                        packed[pos+3] = -1; packed[pos+4] = data[v+4]; packed[pos+5] = data[v+5];
                        packed[pos+6] = normal;
                    }
                }
            }
        }
        return pos == packed.length;
    }
    private static final class Entry {
        final WeakReference<Object> key;
        final int[] words;
        Entry(Object model, int[] words) {
            this.key = new WeakReference<>(model);
            this.words = words;
        }
    }
}
