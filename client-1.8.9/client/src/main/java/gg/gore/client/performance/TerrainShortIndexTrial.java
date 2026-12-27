package gg.gore.client.performance;

import java.lang.invoke.MethodHandle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL32;

public final class TerrainShortIndexTrial {
    public static final boolean ENABLED = Boolean.getBoolean("gore.trial.shortIndices")
        && "bench".equals(System.getProperty("gore.benchmark.world"))
        && !Boolean.getBoolean("gore.performance.terrainIndirect");
    private static final int MAX_QUADS = 1 << 14;
    private static MethodHandle countAt, pointerAt, multiDraw;

    private TerrainShortIndexTrial() {}

    public static void build(ByteBuffer indexBuffer, int quads) {
        ByteBuffer indices = indexBuffer.duplicate().order(ByteOrder.nativeOrder());
        for (int quad = 0; quad < Math.min(quads, MAX_QUADS); quad++) {
            int vertex = quad * 4;
            indices.putShort((short) vertex);
            indices.putShort((short) (vertex + 1));
            indices.putShort((short) (vertex + 2));
            indices.putShort((short) (vertex + 2));
            indices.putShort((short) (vertex + 3));
            indices.putShort((short) vertex);
        }
    }

    public static boolean draw(int primitive, long counts, int type, long offsets, int size, long bases) {
        if (!ENABLED || !TerrainArrayTrial.opaqueTerrain ||
            primitive != GL11.GL_TRIANGLES || type != GL11.GL_UNSIGNED_INT) return false;
        try {
            if (multiDraw == null) {
                countAt = PipelineTrial.find("system.MemoryUtil", "memGetInt", int.class, long.class);
                pointerAt = PipelineTrial.find("system.MemoryUtil", "memGetAddress", long.class, long.class);
                multiDraw = PipelineTrial.find("opengl.GL32C", "nglMultiDrawElementsBaseVertex", void.class,
                    int.class, long.class, int.class, long.class, int.class, long.class);
            }
            boolean oversized = false;
            for (int i = 0; i < size; i++) {
                int count = (int) countAt.invokeExact(counts + i * 4L);
                long offset = (long) pointerAt.invokeExact(offsets + i * 8L);
                if (offset != 0 || count < 0 || count % 6 != 0)
                    throw new IllegalStateException("Non-sequential draw encountered during the short index trial");
                oversized |= count > MAX_QUADS * 6;
            }
            if (!oversized) {
                multiDraw.invokeExact(primitive, counts, GL11.GL_UNSIGNED_SHORT, offsets, size, bases);
                return true;
            }
            for (int i = 0; i < size; i++) {
                int quadCount = (int) countAt.invokeExact(counts + i * 4L) / 6;
                int base = (int) countAt.invokeExact(bases + i * 4L);
                while (quadCount > 0) {
                    int drawQuads = Math.min(quadCount, MAX_QUADS);
                    GL32.glDrawElementsBaseVertex(primitive, drawQuads * 6, GL11.GL_UNSIGNED_SHORT, 0L, base);
                    quadCount -= drawQuads;
                    base += drawQuads * 4;
                }
            }
            return true;
        } catch (Throwable error) {
            throw new IllegalStateException("Short terrain index trial failed", error);
        }
    }
}
