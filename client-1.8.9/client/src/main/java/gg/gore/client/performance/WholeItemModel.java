package gg.gore.client.performance;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.VertexFormat;
import net.minecraft.client.resource.model.BakedModel;
import net.minecraft.client.resource.model.BasicBakedModel;
import net.minecraft.client.resource.model.BakedQuad;
import net.minecraft.item.*;
import net.minecraft.resource.Identifier;
import net.minecraft.util.math.Direction;

/** Exact base-model draw only. No texture, transform, lighting, overlay or GL state ownership. */
public final class WholeItemModel {
    private static final int SLOTS = 128, MIN = 6, MAX = 64, WORDS = 28, STRIDE = 7;
    private static final Direction[] DIRECTIONS = Direction.values();
    private final Entry[] entries = new Entry[SLOTS];
    private final int[] observed = new int[SLOTS];
    private final boolean[] seen = new boolean[SLOTS];
    private Item[] white;
    private Thread renderOwner;
    private boolean retired;
    private long epoch, hits, builds, fallback;

    public synchronized long hits() { return hits; }
    public synchronized long builds() { return builds; }
    public synchronized long fallback() { return fallback; }
    public synchronized long epoch() { return epoch; }
    public synchronized int retainedPayloadBytes() {
        int bytes = 0;
        for (Entry e : entries) if (e != null && e.words != null) bytes += e.words.length * Integer.BYTES;
        return bytes;
    }
    /** Serialized with append, including publication; no previous-generation entry survives. */
    public synchronized void clear() {
        // A cross-thread reload is not an audited render-thread transition.
        // Retire this owner rather than publishing during the original reload.
        if (renderOwner != null && renderOwner != Thread.currentThread()) retired = true;
        epoch++;
        Arrays.fill(entries, null);
        Arrays.fill(seen, false);
        white = null;
    }
    private boolean reject() { fallback++; return false; }
    private static Item[] certify() {
        // Never infer constancy from a sampled tint result. Exact pinned implementations
        // must inherit Item's audited constant-white method and be the named registry identity.
        String[] ids = {"diamond_sword","iron_pickaxe","apple","glass","bow","golden_apple","stone","book"};
        Class<?>[] classes = {SwordItem.class,PickaxeItem.class,FoodItem.class,BlockItem.class,BowItem.class,
                GoldenAppleItem.class,VariantBlockItem.class,BookItem.class};
        Item[] result = new Item[ids.length];
        try {
            String name = FabricLoader.getInstance().getMappingResolver().mapMethodName("intermediary",
                    "net.minecraft.unmapped.C_98888256","m_73217034","(Lnet/minecraft/unmapped/C_88708284;I)I");
            for (int i = 0; i < ids.length; i++) {
                Item item = Item.REGISTRY.get(new Identifier(ids[i]));
                if (item == null || item.getClass() != classes[i]) continue;
                Method method = classes[i].getMethod(name, ItemStack.class, int.class);
                if (method.getDeclaringClass() == Item.class && method.getReturnType() == int.class)
                    result[i] = item;
            }
        } catch (Exception | LinkageError unavailable) {
            Arrays.fill(result, null);
        }
        return result;
    }
    private boolean constantWhite(ItemStack stack) {
        if (stack == null || stack.getClass() != ItemStack.class || GameRenderer.anaglyphEnabled) return false;
        if (white == null) white = certify();
        Item item = stack.getItem();
        if (item == null) return false;
        for (Item certified : white) if (certified == item) return true;
        return false;
    }
    /** Called only after the original begin. False leaves original buffer and draw ownership untouched. */
    public synchronized boolean append(BufferBuilder buffer, BakedModel model, List<List<BakedQuad>> faces,
                                       List<BakedQuad> general, int color, ItemStack stack,
                                       boolean building, boolean uncolored, int elementIndex, IntBuffer ints) {
        if (retired || renderOwner != null && renderOwner != Thread.currentThread()) return reject();
        if (color != -1 || model == null || model.getClass() != BasicBakedModel.class
                || ByteOrder.nativeOrder() != ByteOrder.LITTLE_ENDIAN
                || buffer.getClass() != BufferBuilder.class || buffer.getVertexCount() != 0
                || !building || uncolored || elementIndex != 0 || ints == null || ints.isReadOnly()
                || !compatible(buffer) || !constantWhite(stack)) return reject();
        if (renderOwner == null) renderOwner = Thread.currentThread();
        int hash = System.identityHashCode(model), slot = hash & (SLOTS - 1);
        Entry e = entries[slot];
        if (e != null && e.epoch == epoch && e.key.get() == model) {
            if (e.words == null || !fits(ints, e.words.length)) return reject();
            if (!walk(faces, general, e.words, true)) {
                entries[slot] = new Entry(model, null, epoch);
                return reject();
            }
            buffer.vertices(e.words);
            hits++;
            return true;
        }
        // Do not allocate packed payload or scan geometry for one-off models.
        if (!seen[slot] || observed[slot] != hash) {
            seen[slot] = true;
            observed[slot] = hash;
            return reject();
        }
        int count = count(faces, general);
        if (count < MIN || count > MAX) {
            entries[slot] = new Entry(model, null, epoch);
            return reject();
        }
        int length = count * WORDS;
        if (!fits(ints, length)) return reject(); // transient capacity is not a negative model
        int[] packed = new int[length];
        if (!walk(faces, general, packed, false)) {
            entries[slot] = new Entry(model, null, epoch);
            return reject();
        }
        buffer.vertices(packed);
        entries[slot] = new Entry(model, packed, epoch);
        builds++;
        return true;
    }
    private static boolean fits(IntBuffer ints, int length) {
        return ints.remaining() >= length && ints.limit() >= length;
    }
    private static boolean compatible(BufferBuilder b) {
        VertexFormat f = b.getFormat();
        return f == DefaultVertexFormat.BLOCK_NORMALS && f.getIntSize() == STRIDE
                && f.getElementCount() == 5 && b.getDrawMode() == 7
                && f.getElement(0) == DefaultVertexFormat.POSITION_ELEMENT
                && f.getElement(1) == DefaultVertexFormat.COLOR_ELEMENT
                && f.getElement(2) == DefaultVertexFormat.UV0_ELEMENT
                && f.getElement(3) == DefaultVertexFormat.NORMAL_ELEMENT
                && f.getElement(4) == DefaultVertexFormat.PADDING_ELEMENT;
    }
    // Real stock BasicBakedModel.Builder uses these exact lists. No custom list methods.
    private static boolean ordinary(Object list) { return list != null && list.getClass() == ArrayList.class; }
    private static int count(List<List<BakedQuad>> faces, List<BakedQuad> general) {
        if (!ordinary(faces) || faces.size() != DIRECTIONS.length || !ordinary(general)) return -1;
        int total = general.size();
        if (total > MAX) return -1;
        for (Direction d : DIRECTIONS) {
            Object value = faces.get(d.ordinal());
            if (!ordinary(value)) return -1;
            int n = ((List<?>)value).size();
            if (n > MAX - total) return -1;
            total += n;
        }
        return total;
    }
    private static boolean walk(List<List<BakedQuad>> faces, List<BakedQuad> general, int[] packed, boolean compare) {
        if (!ordinary(faces) || faces.size() != DIRECTIONS.length) return false;
        int pos = 0;
        for (int face = 0; face <= DIRECTIONS.length; face++) {
            Object value = face == DIRECTIONS.length ? general : faces.get(DIRECTIONS[face].ordinal());
            if (!ordinary(value)) return false;
            List<?> list = (List<?>)value;
            int n = list.size();
            if (n > (packed.length - pos) / WORDS) return false;
            for (int q = 0; q < n; q++) {
                Object raw = list.get(q);
                if (raw == null || raw.getClass() != BakedQuad.class) return false;
                BakedQuad quad = (BakedQuad)raw;
                Direction d = quad.getFace();
                int[] data = quad.getVertices();
                if (d == null || data == null || data.length != WORDS) return false;
                int normal = (d.getOffsetX() * 127 & 255) | (d.getOffsetY() * 127 & 255) << 8
                        | (d.getOffsetZ() * 127 & 255) << 16;
                // Every tinted and untinted vertex is white only under constantWhite above.
                // Position, UV, face normal and order are validated on every replay.
                for (int v = 0; v < WORDS; v += STRIDE, pos += STRIDE) {
                    if (compare) {
                        if (packed[pos] != data[v] || packed[pos+1] != data[v+1] || packed[pos+2] != data[v+2]
                                || packed[pos+4] != data[v+4] || packed[pos+5] != data[v+5] || packed[pos+6] != normal)
                            return false;
                    } else {
                        packed[pos] = data[v]; packed[pos+1] = data[v+1]; packed[pos+2] = data[v+2];
                        packed[pos+3] = -1; packed[pos+4] = data[v+4]; packed[pos+5] = data[v+5]; packed[pos+6] = normal;
                    }
                }
            }
        }
        return pos == packed.length;
    }
    private static final class Entry {
        final WeakReference<BakedModel> key;
        final int[] words;
        final long epoch;
        Entry(BakedModel model, int[] words, long epoch) {
            this.key = new WeakReference<>(model); this.words = words; this.epoch = epoch;
        }
    }
}
