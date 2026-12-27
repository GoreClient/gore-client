package gg.gore.client.performance;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

public final class FrameCapture {
    private static final int WARMUP_FRAMES = 600;

    private final Path output;
    private final long[] samples;
    private final boolean writeBeforeExit;
    private Object world;
    private long previousFrame;
    private int warmup;
    private int count;

    private FrameCapture(Path output, int frames, boolean writeBeforeExit) {
        this.output = output;
        this.samples = new long[frames];
        this.writeBeforeExit = writeBeforeExit;
    }

    public static FrameCapture configure(boolean writeBeforeExit) {
        int frames = Integer.getInteger("gore.frames", 0);
        if (frames < 1000 || frames > 200000) {
            return null;
        }
        String path = System.getProperty("gore.frames.path");
        Path output = path == null
            ? Paths.get("gore-frames", "frames-" + UUID.randomUUID() + ".csv")
            : Paths.get(path);
        output = output.toAbsolutePath();
        System.out.println("event=gore_frame_capture_armed samples=" + frames + " file=" + output);
        return new FrameCapture(output, frames, writeBeforeExit);
    }

    /** Call once per completed game loop on the client thread. */
    public boolean frame(Object currentWorld, boolean active) {
        if (currentWorld != world || !active) {
            world = currentWorld;
            previousFrame = 0;
            warmup = 0;
            count = 0;
        }
        if (!active) {
            return false;
        }
        long now = System.nanoTime();
        long elapsed = now - previousFrame;
        if (previousFrame == 0 || elapsed <= 0 || warmup < WARMUP_FRAMES) {
            previousFrame = now;
            warmup++;
            return false;
        }
        previousFrame = now;
        samples[count++] = elapsed;
        if (count < samples.length) {
            return false;
        }
        if (writeBeforeExit) {
            write();
        } else {
            new Thread(this::write, "gore-frame-csv").start();
        }
        return true;
    }

    private void write() {
        Path staging = null;
        try {
            Files.createDirectories(output.getParent());
            staging = Files.createTempFile(output.getParent(), ".gore-frames-", ".tmp");
            try (BufferedWriter writer = Files.newBufferedWriter(staging, StandardCharsets.UTF_8)) {
                writer.write("frame,frame_ns\n");
                for (int i = 0; i < samples.length; i++) {
                    writer.write(Integer.toString(i));
                    writer.write(',');
                    writer.write(Long.toString(samples[i]));
                    writer.write('\n');
                }
            }
            Files.move(staging, output, StandardCopyOption.ATOMIC_MOVE);
            System.out.println("event=frame_capture_complete samples=" + samples.length);
        } catch (IOException error) {
            System.err.println("event=frame_capture_failed " + error);
        } finally {
            if (staging != null) {
                try {
                    Files.deleteIfExists(staging);
                } catch (IOException error) {
                    System.err.println("event=frame_capture_cleanup_failed " + error);
                }
            }
        }
    }
}
