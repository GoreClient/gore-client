package gg.gore.client.performance;

import java.lang.invoke.MethodHandle;
import java.nio.ByteBuffer;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/** Bench-only comparison of the indexed path and compatibility-profile multi-draw quads. */
public final class TerrainArrayTrial {
    public static final boolean ENABLED = Boolean.getBoolean("gore.trial.arrayQuads");
    public static final boolean CACHE = Boolean.getBoolean("gore.trial.cachedQuads");
    public static boolean opaqueTerrain;
    public static Packet active;
    private static final int CAPACITY = 4096;
    private static final int CONVERT_QUADS = 32;
    private static MethodHandle submit;
    private static MethodHandle getInt, getAddress, bufferAddress;
    private static ByteBuffer storage;
    private static long firstAddress, countAddress;
    private static long batches, quads;
    private static long cached;

    private TerrainArrayTrial() {}

    public static boolean shouldDraw() {
        return ENABLED && opaqueTerrain && (PipelineTrial.mode & CONVERT_QUADS) != 0;
    }

    public static boolean draw(int primitive, long counts, int type, long offsets, int size, long bases) {
        if (!shouldDraw() || size > CAPACITY ||
            size <= 0 || primitive != GL11.GL_TRIANGLES || type != GL11.GL_UNSIGNED_INT) return false;
        try {
            if (submit == null) {
                storage = BufferUtils.createByteBuffer(CAPACITY * 8);
                bufferAddress = PipelineTrial.find("system.MemoryUtil", "memAddress", long.class, ByteBuffer.class);
                getInt = PipelineTrial.find("system.MemoryUtil", "memGetInt", int.class, long.class);
                getAddress = PipelineTrial.find("system.MemoryUtil", "memGetAddress", long.class, long.class);
                firstAddress = (long) bufferAddress.invokeExact(storage);
                countAddress = firstAddress + CAPACITY * 4L;
                submit = PipelineTrial.find("opengl.GL14C", "nglMultiDrawArrays", void.class,
                    int.class, long.class, long.class, int.class);
            }
            if (active != null && active.ready) {
                if (active.size != size || active.indexCounts != counts || active.indexBases != bases ||
                    active.indexOffsets != offsets) return false;
                submit.invokeExact(GL11.GL_QUADS, active.first, active.counts, size);
                cached++;
                return true;
            }
            int sum = 0;
            for (int i = 0; i < size; i++) {
                long offset = (long) getAddress.invokeExact(offsets + i * 8L);
                int count = (int) getInt.invokeExact(counts + i * 4L);
                if (offset != 0L || count < 0 || count % 6 != 0) return false;
                int base = (int) getInt.invokeExact(bases + i * 4L);
                storage.putInt(i * 4, base);
                storage.putInt(CAPACITY * 4 + i * 4, count / 6 * 4);
                sum += count / 6;
            }
            if (active != null) {
                active.storage = BufferUtils.createByteBuffer(size * 8);
                for (int i = 0; i < size; i++) {
                    active.storage.putInt(i * 4, storage.getInt(i * 4));
                    active.storage.putInt(size * 4 + i * 4, storage.getInt(CAPACITY * 4 + i * 4));
                }
                long data = (long) bufferAddress.invokeExact(active.storage);
                active.first = data;
                active.counts = data + size * 4L;
                active.size = size;
                active.indexCounts = counts;
                active.indexBases = bases;
                active.indexOffsets = offsets;
                active.ready = true;
            }
            submit.invokeExact(GL11.GL_QUADS, firstAddress, countAddress, size);
            batches++;
            quads += sum;
            return true;
        } catch (Throwable error) {
            throw new IllegalStateException("Array quad trial failed", error);
        }
    }

    static void report() {
        if (batches == 0 && cached == 0) return;
        System.out.println("event=gore_gl_array batches=" + batches + " quads=" + quads + " cached=" + cached);
        batches = quads = cached = 0;
    }

    public static final class Packet {
        private ByteBuffer storage;
        private long first, counts, indexCounts, indexBases, indexOffsets;
        private int size;
        private boolean ready;
    }
}
