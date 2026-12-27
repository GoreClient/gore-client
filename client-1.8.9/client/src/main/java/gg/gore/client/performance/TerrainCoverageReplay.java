package gg.gore.client.performance;

import java.lang.invoke.MethodHandle;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;
import org.lwjgl.opengl.GL33;

/** Bench-only measurement of the potential gain from removing zero-sample commands. */
public final class TerrainCoverageReplay {
    private static final boolean ENABLED = Boolean.getBoolean("gore.trial.coverageReplay")
        && "bench".equals(System.getProperty("gore.benchmark.world"));
    private static final int SAMPLE_FRAME = 7200;
    private static final int APPLY = 16;
    private static final List<Batch> batches = new ArrayList<>();
    private static final FloatBuffer sourceView = BufferUtils.createFloatBuffer(16);
    private static final FloatBuffer sourceProjection = BufferUtils.createFloatBuffer(16);
    private static final FloatBuffer matrix = BufferUtils.createFloatBuffer(16);
    private static MethodHandle multiDraw, bufferAddress;
    private static Entity camera;
    private static Object world;
    private static double x, y, z;
    private static int width, height, cursor, originalProgram;
    private static boolean use, collected, failed, capturedView;
    private static long removed, submitted, frames;

    private TerrainCoverageReplay() {}

    static void frameStart() {
        if (!ENABLED || failed) return;
        cursor = 0;
        Minecraft mc = Minecraft.getInstance();
        int frame = PipelineTrial.frame;
        if (frame == SAMPLE_FRAME) {
            camera = mc.getCamera();
            if (camera == null || mc.world == null || mc.screen != null ||
                mc.options.perspective != 0 || mc.options.anaglyph || mc.options.fboEnable) {
                failed = true;
                return;
            }
            world = mc.world;
            x = camera.x;
            y = camera.y;
            z = camera.z;
            width = mc.width;
            height = mc.height;
        }
        if (frame >= SAMPLE_FRAME && (camera != mc.getCamera() || mc.world != world ||
            camera.x != x || camera.y != y || camera.z != z || mc.screen != null ||
            mc.options.perspective != 0 || mc.options.anaglyph || mc.options.fboEnable ||
            mc.width != width || mc.height != height)) failed = true;
        use = !failed && collected && (PipelineTrial.mode & APPLY) != 0;
    }

    public static void invalidate() {
        // Any geometry change after the probe permanently disables replay for this capture.
        if (ENABLED && PipelineTrial.frame >= SAMPLE_FRAME) {
            failed = true;
            use = false;
        }
    }

    static void frameEnd() {
        if (!ENABLED) return;
        if (use && !failed) frames++;
        if (PipelineTrial.frame == SAMPLE_FRAME + 12 && !batches.isEmpty()) {
            try {
                int input = 0, retained = 0;
                for (Batch batch : batches) {
                    batch.collect();
                    input += batch.size;
                    retained += batch.retained;
                }
                collected = !failed && capturedView;
                System.out.println("event=gore_gl_replay_sample ready=" + collected +
                    " batches=" + batches.size() + " before=" + input + " after=" + retained);
            } catch (Throwable error) {
                failed = true;
                throw new IllegalStateException("Terrain coverage probe failed", error);
            }
        }
    }

    static void report() {
        if (!ENABLED) return;
        System.out.println("event=gore_gl_replay frames=" + frames + " live=" + submitted +
            " removed=" + removed + " failed=" + failed);
        frames = submitted = removed = 0;
    }

    public static boolean draw(int primitive, long counts, int type, long offsets, int size, long bases) {
        if (!ENABLED || failed || (!use && PipelineTrial.frame != SAMPLE_FRAME)) return false;
        if (size < 1 || size > 2048) {
            invalidate();
            return false;
        }
        try {
            if (PipelineTrial.frame == SAMPLE_FRAME) {
                if (!capturedView) {
                    originalProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
                    GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, sourceView);
                    GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, sourceProjection);
                    capturedView = true;
                    multiDraw = PipelineTrial.find("opengl.GL32C", "nglMultiDrawElementsBaseVertex",
                        void.class, int.class, long.class, int.class, long.class, int.class, long.class);
                    bufferAddress = PipelineTrial.find("system.MemoryUtil", "memAddress", long.class, ByteBuffer.class);
                }
                if (primitive != GL11.GL_TRIANGLES || type != GL11.GL_UNSIGNED_INT ||
                    GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM) != originalProgram) return false;
                Batch batch = new Batch(counts, bases, offsets, size);
                for (int i = 0; i < size; i++) {
                    if ((long) PipelineTrial.getAddress.invokeExact(offsets + i * 8L) != 0L) return false;
                }
                batch.sample(primitive, type);
                batches.add(batch);
                return true;
            }
            if (cursor >= batches.size()) return false;
            if (cursor == 0 && (!sameMatrix(GL11.GL_MODELVIEW_MATRIX, sourceView)
                || !sameMatrix(GL11.GL_PROJECTION_MATRIX, sourceProjection))) {
                use = false;
                return false;
            }
            Batch batch = batches.get(cursor++);
            if (batch.counts != counts || batch.bases != bases || batch.offsets != offsets || batch.size != size) {
                invalidate();
                return false;
            }
            if (batch.retained == size) return false;
            if (batch.retained > 0) {
                multiDraw.invokeExact(primitive, batch.filteredCounts, type, batch.filteredOffsets,
                    batch.retained, batch.filteredBases);
            }
            removed += size - batch.retained;
            submitted += batch.retained;
            return true;
        } catch (Throwable error) {
            failed = true;
            throw new IllegalStateException("Terrain coverage replay failed", error);
        }
    }

    private static boolean sameMatrix(int target, FloatBuffer expected) {
        GL11.glGetFloat(target, matrix);
        for (int i = 0; i < 16; i++) {
            if (Float.floatToRawIntBits(matrix.get(i)) != Float.floatToRawIntBits(expected.get(i))) return false;
        }
        return true;
    }

    private static final class Batch {
        final long counts, bases, offsets;
        final int size;
        final int[] queries;
        final int[] elementCounts, baseVertices;
        // Retain the backing allocation for the lifetime of these native pointers.
        final ByteBuffer data;
        long filteredBases, filteredCounts, filteredOffsets;
        int retained;

        Batch(long counts, long bases, long offsets, int size) {
            this.counts = counts;
            this.bases = bases;
            this.offsets = offsets;
            this.size = size;
            this.queries = new int[size];
            this.elementCounts = new int[size];
            this.baseVertices = new int[size];
            this.data = BufferUtils.createByteBuffer(size * 16);
        }

        void sample(int primitive, int type) throws Throwable {
            for (int i = 0; i < size; i++) {
                elementCounts[i] = (int) PipelineTrial.getInt.invokeExact(counts + i * 4L);
                baseVertices[i] = (int) PipelineTrial.getInt.invokeExact(bases + i * 4L);
                int query = queries[i] = GL15.glGenQueries();
                GL15.glBeginQuery(GL33.GL_ANY_SAMPLES_PASSED, query);
                try {
                    GL32.glDrawElementsBaseVertex(primitive, elementCounts[i], type, 0L, baseVertices[i]);
                } finally {
                    GL15.glEndQuery(GL33.GL_ANY_SAMPLES_PASSED);
                }
            }
        }

        void collect() throws Throwable {
            long address = (long) bufferAddress.invokeExact(data);
            filteredOffsets = address;
            filteredCounts = address + size * 8L;
            filteredBases = address + size * 12L;
            for (int i = 0; i < size; i++) {
                boolean visible = GL15.glGetQueryObjecti(queries[i], GL15.GL_QUERY_RESULT_AVAILABLE) == 0 ||
                    GL15.glGetQueryObjecti(queries[i], GL15.GL_QUERY_RESULT) != 0;
                GL15.glDeleteQueries(queries[i]);
                if (visible) {
                    data.putLong(retained * 8, 0L);
                    data.putInt(size * 8 + retained * 4, elementCounts[i]);
                    data.putInt(size * 12 + retained * 4, baseVertices[i]);
                    retained++;
                }
            }
        }
    }
}
