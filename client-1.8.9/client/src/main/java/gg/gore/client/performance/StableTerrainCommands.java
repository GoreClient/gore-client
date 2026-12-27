package gg.gore.client.performance;

import java.lang.invoke.MethodHandle;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL32;
import org.lwjgl.opengl.GL33;

/** Filters opaque commands after sampling an unchanged view. Draws the full stream while it gathers results. */
public final class StableTerrainCommands {
    public static final boolean ENABLED = (Boolean.getBoolean("gore.trial.stableTerrain")
        && "bench".equals(System.getProperty("gore.benchmark.world")) || Boolean.getBoolean("gore.performance.maxFps"))
        && !Boolean.getBoolean("gore.performance.terrainIndirect")
        && !"false".equals(System.getProperty("gore.performance.deferredSky"))
        && Integer.getInteger("gore.trial.terrainShader", 0) == 0;
    private static final int RECORD_AFTER = 96;
    private static final int MAX_BATCHES = 64;
    private static final int MAX_PER_BATCH = 1024;
    private static final int QUERY_BUDGET = 10;
    private static final int APPLY_PROFILE_MODE = 16;

    private static final List<Batch> snapshots = new ArrayList<>();
    private static MethodHandle multiDraw, getInt, getAddress, bufferAddress, passName, passDiscard, passSorted, vertexFetch;
    private static final TerrainLifetime LIFE=new TerrainLifetime();
    private static Object matrices, camera;
    private static Object pass;
    private static int width, height;
    private static int stable, cursor, nextBatch, budget;
    private static boolean running, resample, expectedSolid, loggedPipeline;
    private static long sampled, compacted, avoided, resets;
    public static Object owner;

    private StableTerrainCommands() {}

    /** GameRenderer HEAD runs even when the world pass will not be called. */
    public static void onRenderBegin(Minecraft game) {
        if (!ENABLED || !LIFE.active() || !LIFE.onOwner()) return;
        if (!LIFE.matches(game.world) || !RenderOptions.Feature.STABLE_TERRAIN.enabled()
                || !RenderOptions.Feature.DEFER_SKY.enabled()) retire();
    }

    private static void retire() {
        if (!LIFE.active() || !LIFE.onOwner()) return;
        running=false;
        resample=true;
        stable=cursor=nextBatch=budget=0;
        owner=pass=matrices=camera=null;
        // On interrupted context transitions keep only query names and scalars.
        for (Batch batch:snapshots) {
            batch.owner=null;
            batch.result=null;
        }
        boolean names=!snapshots.isEmpty();
        Object token=names ? gg.gore.client.studio.MotionTrail.terrainGeneration(true) : null;
        TerrainLifetime.Decision action=LIFE.detach(token,names);
        if (action==TerrainLifetime.Decision.DELETE) {
            try { clear(); } finally { snapshots.clear(); }
        } else if (action==TerrainLifetime.Decision.FORGET) {
            // Context replacement: a numeric query name may have been recycled.
            snapshots.clear();
        }
    }

    public static void begin(Object newMatrices, Object renderPass, Object newCamera) {
        if (!ENABLED || !LIFE.onOwner()) return;
        running = false;
        if (!TerrainArrayTrial.opaqueTerrain) return;
        if (!RenderOptions.Feature.STABLE_TERRAIN.enabled() || !RenderOptions.Feature.DEFER_SKY.enabled()) {
            retire();
            resample = true;
            return;
        }
        try {
            if (passName == null) {
                Class<?> type = renderPass.getClass();
                java.lang.invoke.MethodHandles.Lookup lookup = java.lang.invoke.MethodHandles.publicLookup();
                passName = lookup.unreflect(type.getMethod("name")).asType(java.lang.invoke.MethodType.methodType(String.class, Object.class));
                passDiscard = lookup.unreflect(type.getMethod("supportsFragmentDiscard")).asType(java.lang.invoke.MethodType.methodType(boolean.class, Object.class));
                passSorted = lookup.unreflect(type.getMethod("isSorted")).asType(java.lang.invoke.MethodType.methodType(boolean.class, Object.class));
                vertexFetch = lookup.unreflect(type.getMethod("vertexFetchMode"))
                    .asType(java.lang.invoke.MethodType.methodType(Enum.class, Object.class));
            }
            if (renderPass != pass) {
                pass = renderPass;
                expectedSolid = "solid".equals((String) passName.invokeExact(renderPass)) &&
                    !(boolean) passDiscard.invokeExact(renderPass) && !(boolean) passSorted.invokeExact(renderPass) &&
                    ((Enum<?>) vertexFetch.invokeExact(renderPass)).name().equals("ATTRIBUTES");
            }
            if (!expectedSolid) return;
            Minecraft game = Minecraft.getInstance();
            if (game.world == null || game.world.dimension.getId() != 0 || game.screen != null ||
                game.options.perspective != 0 || game.options.anaglyph || game.options.fboEnable ||
                game.options.getCloudRenderMode() != 0) {
                invalidate();
                return;
            }
            if (LIFE.active() && !LIFE.matches(game.world)) retire();
            if (!LIFE.claim(game.world)) return;
            if (!snapshots.isEmpty() && !LIFE.current(gg.gore.client.studio.MotionTrail.terrainGeneration(false))) {
                retire();
                return;
            }
            if (resample || width != game.width || height != game.height ||
                !newMatrices.equals(matrices) || !newCamera.equals(camera)) {
                clear();
                resample = false;
                // LIFE owns only a weak identity; camera values are cleared on detach.
                matrices = newMatrices;
                camera = newCamera;
                width = game.width;
                height = game.height;
                stable = 0;
                return;
            }
            if (stable < RECORD_AFTER) {
                stable++;
                return;
            }
            if (snapshots.isEmpty() && !LIFE.record(gg.gore.client.studio.MotionTrail.terrainGeneration(false))) return;
            if (multiDraw == null) {
                multiDraw = PipelineTrial.find("opengl.GL32C", "nglMultiDrawElementsBaseVertex",
                    void.class, int.class, long.class, int.class, long.class, int.class, long.class);
                getInt = PipelineTrial.find("system.MemoryUtil", "memGetInt", int.class, long.class);
                getAddress = PipelineTrial.find("system.MemoryUtil", "memGetAddress", long.class, long.class);
                bufferAddress = PipelineTrial.find("system.MemoryUtil", "memAddress", long.class, ByteBuffer.class);
            }
            cursor = 0;
            budget = QUERY_BUDGET;
            running = true;
        } catch (Throwable unsupported) {
            if (unsupported instanceof VirtualMachineError) throw (VirtualMachineError) unsupported;
            invalidate();
        }
    }

    public static void end() {
        if (!running) return;
        running = false;
        if (stable == RECORD_AFTER && !snapshots.isEmpty()) {
            stable++;
        } else if (cursor != snapshots.size()) {
            invalidate();
        }
    }

    public static void invalidate() {
        if (!ENABLED || resample) return;
        resample = true;
        running = false;
        resets++;
    }

    private static void clear() {
        for (Batch batch : snapshots) batch.releaseQueries();
        snapshots.clear();
        nextBatch = 0;
    }

    private static boolean applying() {
        return !PipelineTrial.PROFILE || (PipelineTrial.mode & APPLY_PROFILE_MODE) != 0;
    }

    public static boolean skipEmpty(Object batchOwner) {
        if (!running || !applying() || stable == RECORD_AFTER || cursor >= snapshots.size()) return false;
        Batch snapshot = snapshots.get(cursor);
        if (snapshot.owner != batchOwner || snapshot.result == null || snapshot.retained != 0) return false;
        cursor++;
        compacted++;
        avoided += snapshot.size;
        return true;
    }

    public static boolean draw(int primitive, long counts, int type, long offsets, int size, long bases) {
        if (!running) return false;
        if (owner == null || primitive != GL11.GL_TRIANGLES || type != GL11.GL_UNSIGNED_INT ||
            size < 1 || size > MAX_PER_BATCH || cursor >= MAX_BATCHES) {
            invalidate();
            return false;
        }
        if (stable == RECORD_AFTER) {
            // This pass must start from the normal opaque depth state.
            if (cursor == 0) {
                boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
                boolean writes = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
                boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
                boolean alpha = GL11.glIsEnabled(GL11.GL_ALPHA_TEST);
                boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
                if (PipelineTrial.PROFILE && !loggedPipeline) {
                    System.out.println("event=gore_gl_stable_state depth=" + depth + " writes=" + writes +
                        " blend=" + blend + " alpha=" + alpha + " scissor=" + scissor +
                        " depthFunction=" + GL11.glGetInteger(GL11.GL_DEPTH_FUNC) +
                        " blendSrc=" + GL11.glGetInteger(GL11.GL_BLEND_SRC) +
                        " blendDst=" + GL11.glGetInteger(GL11.GL_BLEND_DST));
                    loggedPipeline = true;
                }
                // Blending can't change whether an opaque command reached the depth test or wrote depth.
                if (!depth || !writes || alpha || scissor) {
                    invalidate();
                    return false;
                }
            }
            snapshots.add(new Batch(owner, counts, offsets, bases, size));
            cursor++;
            return false;
        }
        int position = cursor++;
        if (position >= snapshots.size()) {
            invalidate();
            return false;
        }
        Batch batch = snapshots.get(position);
        if (batch.owner != owner || batch.counts != counts || batch.offsets != offsets ||
            batch.bases != bases || batch.size != size) {
            invalidate();
            return false;
        }
        try {
            if (position == nextBatch && budget > 0) {
                if (batch.sampledCommands == size) {
                    // The GPU may be working on a previous frame. Keep the full stream until the last query is ready.
                    if (GL15.glGetQueryObjecti(batch.queries[size - 1], GL15.GL_QUERY_RESULT_AVAILABLE) != 0) {
                        batch.readMask();
                        nextBatch++;
                        if (PipelineTrial.PROFILE) System.out.println("event=gore_gl_stable_mask batch=" + position +
                            " kept=" + batch.retained + " size=" + size + " ready=" + batch.readyQueries);
                    }
                } else {
                    if (!batch.sample(primitive, type)) {
                        invalidate();
                        return false;
                    }
                    return true;
                }
            }
            if (batch.result == null || batch.retained == size || !applying()) return false;
            if (batch.retained > 0) {
                multiDraw.invokeExact(primitive, batch.resultCounts, type, batch.resultOffsets,
                    batch.retained, batch.resultBases);
            }
            compacted++;
            avoided += size - batch.retained;
            return true;
        } catch (Throwable error) {
            invalidate();
            throw new IllegalStateException("Stable terrain draw failed", error);
        }
    }

    public static void report() {
        if (!ENABLED) return;
        System.out.println("event=gore_gl_stable tested=" + sampled + " batches=" + compacted +
            " avoided=" + avoided + " resets=" + resets + " retained=" + nextBatch +
            "/" + snapshots.size() + " stable=" + stable);
        sampled = compacted = avoided = resets = 0;
    }

    private static final class Batch {
        Object owner; // Cleared even if GL deletion is deferred.
        final long counts, offsets, bases;
        final int size;
        final int[] queries;
        int sampledCommands, retained, readyQueries;
        ByteBuffer result;
        long resultOffsets, resultCounts, resultBases;

        Batch(Object owner, long counts, long offsets, long bases, int size) {
            this.owner = owner;
            this.counts = counts;
            this.offsets = offsets;
            this.bases = bases;
            this.size = size;
            this.queries = new int[size];
        }

        boolean sample(int primitive, int type) throws Throwable {
            if (GL15.glGetQueryi(GL33.GL_ANY_SAMPLES_PASSED, GL15.GL_CURRENT_QUERY) != 0 ||
                GL15.glGetQueryi(GL15.GL_SAMPLES_PASSED, GL15.GL_CURRENT_QUERY) != 0) return false;
            int first = sampledCommands;
            int stop = first + Math.min(budget, size - first);
            if (first > 0) multiDraw.invokeExact(primitive, counts, type, offsets, first, bases);
            for (int i = first; i < stop; i++) {
                int count = (int) getInt.invokeExact(counts + i * 4L);
                long offset = (long) getAddress.invokeExact(offsets + i * 8L);
                int base = (int) getInt.invokeExact(bases + i * 4L);
                int query = queries[i] = GL15.glGenQueries();
                GL15.glBeginQuery(GL33.GL_ANY_SAMPLES_PASSED, query);
                try {
                    GL32.glDrawElementsBaseVertex(primitive, count, type, offset, base);
                } finally {
                    GL15.glEndQuery(GL33.GL_ANY_SAMPLES_PASSED);
                }
            }
            if (stop < size) {
                multiDraw.invokeExact(primitive, counts + stop * 4L, type,
                    offsets + stop * 8L, size - stop, bases + stop * 4L);
            }
            sampledCommands = stop;
            sampled += stop - first;
            budget -= stop - first;
            return true;
        }

        void readMask() throws Throwable {
            result = BufferUtils.createByteBuffer(size * 16);
            long address = (long) bufferAddress.invokeExact(result);
            resultOffsets = address;
            resultCounts = address + size * 8L;
            resultBases = address + size * 12L;
            for (int i = 0; i < size; i++) {
                // A result that is not ready is treated as visible. Never wait for query completion.
                boolean ready = GL15.glGetQueryObjecti(queries[i], GL15.GL_QUERY_RESULT_AVAILABLE) != 0;
                if (ready) readyQueries++;
                boolean visible = !ready || GL15.glGetQueryObjecti(queries[i], GL15.GL_QUERY_RESULT) != 0;
                if (!visible) continue;
                result.putLong(retained * 8, (long) getAddress.invokeExact(offsets + i * 8L));
                result.putInt(size * 8 + retained * 4, (int) getInt.invokeExact(counts + i * 4L));
                result.putInt(size * 12 + retained * 4, (int) getInt.invokeExact(bases + i * 4L));
                retained++;
            }
            releaseQueries();
        }

        void releaseQueries() {
            for (int i = 0; i < queries.length; i++) {
                if (queries[i] != 0) {
                    int query=queries[i];
                    queries[i]=0;
                    GL15.glDeleteQueries(query);
                }
            }
        }
    }
}
