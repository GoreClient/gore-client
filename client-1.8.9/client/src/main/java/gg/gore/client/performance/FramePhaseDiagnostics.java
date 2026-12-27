package gg.gore.client.performance;

import java.lang.management.ThreadMXBean;

/** Render-thread-only timing windows for the optional diagnostics CSV. */
public final class FramePhaseDiagnostics {
    public enum Phase {
        FRAME("frame"), TICK("tick"), MOUSE("mouse_update"), TERRAIN_SETUP("terrain_setup"),
        TERRAIN_DRAW("terrain_draw"), CHUNK_PUBLICATION("chunk_publication"), ENTITIES("entities"),
        PARTICLES("particles"), HUD("hud"), ATLAS("atlas_tick"), LIGHTMAP("lightmap"),
        DISPLAY_UPDATE("display_update"), DISPLAY_LIMITER("display_limiter"),
        WORLD("world"), CLEAR("clear"), SKY("sky");

        final String column;

        Phase(String column) {
            this.column = column;
        }
    }

    private static final Phase[] PHASES = Phase.values();
    private static FramePhaseDiagnostics active;
    private final Thread owner = Thread.currentThread();
    private final ThreadMXBean threads;
    private final boolean cpuTiming;
    private final long[] started = new long[PHASES.length];
    private final long[] cpuStarted = new long[PHASES.length];
    private final boolean[] measuring = new boolean[PHASES.length];
    private final long[] wall = new long[PHASES.length];
    private final long[] cpu = new long[PHASES.length];
    private final long[] count = new long[PHASES.length];
    private int frames;
    private boolean sampled;

    FramePhaseDiagnostics(ThreadMXBean threads) {
        this.threads = threads;
        this.cpuTiming = threads.isCurrentThreadCpuTimeSupported() && threads.isThreadCpuTimeEnabled();
        active = this;
    }

    public static void beginFrame() {
        if (GpuPhaseTimer.ENABLED) GpuPhaseTimer.beginFrame();
        FramePhaseDiagnostics recorder = active;
        if (recorder == null || recorder.owner != Thread.currentThread()) return;
        // Sample a rotating frame within each group of 32 to limit observer
        // cost and avoid repeatedly sampling the same periodic work.
        int frame = recorder.frames++;
        recorder.sampled = ((frame + (frame >>> 5)) & 31) == 0;
        begin(Phase.FRAME);
    }

    public static void endFrame() {
        if (GpuPhaseTimer.ENABLED) GpuPhaseTimer.endFrame();
        FramePhaseDiagnostics recorder = active;
        if (recorder == null || recorder.owner != Thread.currentThread()) return;
        end(Phase.FRAME);
        recorder.sampled = false;
    }

    public static void begin(Phase phase) {
        if (GpuPhaseTimer.ENABLED) GpuPhaseTimer.mark(phase, true);
        FramePhaseDiagnostics recorder = active;
        if (recorder == null || !recorder.sampled || recorder.owner != Thread.currentThread()) return;
        int index = phase.ordinal();
        recorder.cpuStarted[index] = recorder.cpuTiming ? recorder.threads.getCurrentThreadCpuTime() : -1;
        recorder.started[index] = System.nanoTime();
        recorder.measuring[index] = true;
    }

    public static void end(Phase phase) {
        if (GpuPhaseTimer.ENABLED) GpuPhaseTimer.mark(phase, false);
        FramePhaseDiagnostics recorder = active;
        if (recorder == null || !recorder.sampled || recorder.owner != Thread.currentThread()) return;
        int index = phase.ordinal();
        if (!recorder.measuring[index]) return;
        recorder.measuring[index] = false;
        recorder.wall[index] += System.nanoTime() - recorder.started[index];
        if (recorder.cpuStarted[index] >= 0) {
            long now = recorder.threads.getCurrentThreadCpuTime();
            if (now >= recorder.cpuStarted[index]) {
                recorder.cpu[index] += now - recorder.cpuStarted[index];
            }
        }
        recorder.count[index]++;
    }

    static void appendHeader(StringBuilder line) {
        for (Phase phase : PHASES) {
            line.append(',').append(phase.column).append("_sample_count");
            line.append(',').append(phase.column).append("_wall_ns");
            line.append(',').append(phase.column).append("_thread_cpu_ns");
        }
    }

    void appendAndReset(StringBuilder line) {
        for (Phase phase : PHASES) {
            int index = phase.ordinal();
            line.append(',').append(count[index]).append(',').append(wall[index])
                .append(',').append(cpuTiming ? cpu[index] : -1);
            count[index] = 0;
            wall[index] = 0;
            cpu[index] = 0;
            measuring[index] = false;
        }
    }

    void close() {
        if (active == this) active = null;
    }
}
