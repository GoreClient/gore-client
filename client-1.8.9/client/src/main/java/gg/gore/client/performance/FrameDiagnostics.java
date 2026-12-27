package gg.gore.client.performance;

import java.io.BufferedWriter;
import java.io.IOException;
import java.lang.management.BufferPoolMXBean;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.List;

/** Optional process-local sampling. No files or management beans are opened on a normal launch. */
public final class FrameDiagnostics implements AutoCloseable {
    private static final String HEADER = "elapsed_ns,heap_used_bytes,heap_committed_bytes,gc_count,gc_time_ms,"
        + "client_thread_allocated_bytes,direct_buffer_bytes,mapped_buffer_bytes,celeritas_native_bytes,"
        + "longest_frame_interval_ns,click_frames,longest_click_to_swap_ns";
    private final BufferedWriter output;
    private final List<GarbageCollectorMXBean> collectors = ManagementFactory.getGarbageCollectorMXBeans();
    private final List<BufferPoolMXBean> buffers = ManagementFactory.getPlatformMXBeans(BufferPoolMXBean.class);
    private final java.lang.management.ThreadMXBean threads = ManagementFactory.getThreadMXBean();
    private final FramePhaseDiagnostics phases;
    private final long clientThread = Thread.currentThread().getId();
    private final Method celeritasNativeBytes = findCeleritasCounter();
    private final long started = System.nanoTime();
    private long next = started;
    private long previous, longestInterval;
    private long clickRead, longestClickDelay;
    private int clickFrames;

    private FrameDiagnostics(BufferedWriter output, boolean measurePhases) {
        this.output = output;
        phases = measurePhases ? new FramePhaseDiagnostics(threads) : null;
    }

    public void clickRead() {
        if (clickRead == 0L) clickRead = System.nanoTime();
    }

    public void beforeSwap() {
        if (clickRead == 0L) return;
        longestClickDelay = Math.max(longestClickDelay, System.nanoTime() - clickRead);
        clickRead = 0L;
        clickFrames++;
    }

    public static FrameDiagnostics open() {
        String path = System.getProperty("gore.diagnostics.path");
        if (path == null) return null;
        try {
            BufferedWriter output = Files.newBufferedWriter(Paths.get(path), StandardOpenOption.CREATE_NEW);
            try {
                boolean measurePhases = Boolean.getBoolean("gore.diagnostics.phases");
                StringBuilder header = new StringBuilder(HEADER);
                if (measurePhases) FramePhaseDiagnostics.appendHeader(header);
                output.write(header.append('\n').toString());
                return new FrameDiagnostics(output, measurePhases);
            } catch (IOException | RuntimeException error) {
                output.close();
                throw error;
            }
        } catch (IOException | RuntimeException error) {
            System.err.println("Gore: could not start diagnostics: " + error.getMessage());
            return null;
        }
    }

    public boolean sample() {
        long now = System.nanoTime();
        if (previous != 0) longestInterval = Math.max(longestInterval, now - previous);
        previous = now;
        if (now - next < 0) return true;
        next = now + 1_000_000_000L;
        Runtime vm = Runtime.getRuntime();
        long gcCount = 0, gcTime = 0, direct = -1, mapped = -1;
        for (GarbageCollectorMXBean gc : collectors) {
            gcCount += Math.max(0, gc.getCollectionCount());
            gcTime += Math.max(0, gc.getCollectionTime());
        }
        for (BufferPoolMXBean buffer : buffers) {
            if (buffer.getName().equals("direct")) direct = buffer.getMemoryUsed();
            if (buffer.getName().equals("mapped")) mapped = buffer.getMemoryUsed();
        }
        long allocated = threads instanceof com.sun.management.ThreadMXBean
            ? ((com.sun.management.ThreadMXBean) threads).getThreadAllocatedBytes(clientThread) : -1;
        try {
            StringBuilder line = new StringBuilder().append((now - started) + ","
                + (vm.totalMemory() - vm.freeMemory()) + "," + vm.totalMemory()
                + "," + gcCount + "," + gcTime + "," + allocated + "," + direct + "," + mapped + ","
                + celeritasNativeBytes() + "," + longestInterval + "," + clickFrames + "," + longestClickDelay);
            if (phases != null) phases.appendAndReset(line);
            output.write(line.append('\n').toString());
            output.flush();
            longestInterval = 0;
            clickFrames = 0;
            longestClickDelay = 0L;
            return true;
        } catch (IOException error) {
            System.err.println("Gore: diagnostics stopped: " + error.getMessage());
            close();
            return false;
        }
    }

    @Override
    public void close() {
        if (phases != null) phases.close();
        try {
            output.close();
        } catch (IOException error) {
            System.err.println("Gore: could not close diagnostics: " + error.getMessage());
        }
    }

    private static Method findCeleritasCounter() {
        try {
            return Class.forName("org.embeddedt.embeddium.impl.common.util.NativeBuffer", false,
                FrameDiagnostics.class.getClassLoader()).getMethod("getTotalAllocated");
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return null;
        }
    }

    private long celeritasNativeBytes() {
        try {
            return celeritasNativeBytes == null ? -1 : ((Number) celeritasNativeBytes.invoke(null)).longValue();
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return -1;
        }
    }
}
