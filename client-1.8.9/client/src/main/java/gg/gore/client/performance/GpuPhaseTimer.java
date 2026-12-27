package gg.gore.client.performance;

import gg.gore.client.performance.FramePhaseDiagnostics.Phase;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL33;

/**
 * GPU time per frame phase from GL_TIMESTAMP queries, read back {@link #LAG} frames later so it never stalls.
 * Every begin/end pair is summed, so a phase entered several times a frame is counted span by span.
 * Enable with -Dgore.gpuTimer=true; prints average GPU/CPU-wall microseconds per phase every 2000 frames.
 */
public final class GpuPhaseTimer {
    public static final boolean ENABLED = Boolean.getBoolean("gore.gpuTimer");
    private static final int LAG = 4;
    private static final int MARKERS = 96;
    private static final Phase[] PHASES = Phase.values();
    private static int[][] queries;
    private static int[][] tags;
    private static final int[] used = new int[LAG];
    private static final long[] open = new long[PHASES.length];
    private static final long[] sum = new long[PHASES.length];
    private static final long[] hits = new long[PHASES.length];
    private static final long[] cpuOpen = new long[PHASES.length];
    private static final long[] cpuSum = new long[PHASES.length];
    private static Thread owner;
    private static int frame;
    private static int reported;

    private GpuPhaseTimer() {}

    private static boolean ready() {
        if (!ENABLED) return false;
        if (owner == null) {
            owner = Thread.currentThread();
            queries = new int[LAG][MARKERS];
            tags = new int[LAG][MARKERS];
            for (int[] ring : queries) for (int i = 0; i < ring.length; i++) ring[i] = GL15.glGenQueries();
        }
        return owner == Thread.currentThread();
    }

    static void beginFrame() {
        if (!ready()) return;
        frame++;
        collect(frame % LAG);
        mark(Phase.FRAME, true);
    }

    static void endFrame() {
        if (!ready()) return;
        mark(Phase.FRAME, false);
        if (frame - reported >= 2000) report();
    }

    static void mark(Phase phase, boolean start) {
        if (!ready()) return;
        int pi = phase.ordinal();
        long now = System.nanoTime();
        if (start) { if (cpuOpen[pi] == 0) cpuOpen[pi] = now; }
        else if (cpuOpen[pi] != 0) { cpuSum[pi] += now - cpuOpen[pi]; cpuOpen[pi] = 0; }
        int ring = frame % LAG;
        int n = used[ring];
        if (n == MARKERS) return;
        GL33.glQueryCounter(queries[ring][n], GL33.GL_TIMESTAMP);
        tags[ring][n] = start ? phase.ordinal() + 1 : -(phase.ordinal() + 1);
        used[ring] = n + 1;
    }

    private static void collect(int ring) {
        int n = used[ring];
        used[ring] = 0;
        java.util.Arrays.fill(open, -1);
        for (int i = 0; i < n; i++) {
            long time = GL33.glGetQueryObjectui64(queries[ring][i], GL15.GL_QUERY_RESULT);
            int tag = tags[ring][i];
            int p = Math.abs(tag) - 1;
            if (tag > 0) {
                if (open[p] < 0) open[p] = time;
            } else if (open[p] >= 0) {
                if (time > open[p]) {
                    sum[p] += time - open[p];
                    hits[p]++;
                }
                open[p] = -1;
            }
        }
    }

    private static void report() {
        int frames = frame - reported;
        reported = frame;
        StringBuilder line = new StringBuilder("event=gore_gpu_phases frames=").append(frames);
        for (Phase phase : PHASES) {
            int p = phase.ordinal();
            if (hits[p] == 0) continue;
            line.append(' ').append(phase.column).append('=')
                .append(String.format("%.1f", sum[p] / 1000.0 / frames)).append('/')
                .append(String.format("%.1f", cpuSum[p] / 1000.0 / frames));
            cpuSum[p] = 0;
            sum[p] = 0;
            hits[p] = 0;
        }
        System.out.println(line);
    }
}
