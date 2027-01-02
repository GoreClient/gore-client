package dev.goreclient.port1710.clips;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.WritableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Videos in formats Windows does not make, with the FFmpeg the player already has. Gore never downloads one. */
final class Pipe implements Writer {
    private final ByteBuffer picture;
    private final WritableByteChannel to;
    private final Process process;
    private final Path file, silent, sound;
    private final RandomAccessFile wave;
    private final Export.Plan plan;
    private final String program;
    private final StringBuilder said = new StringBuilder();
    private final boolean hardware;
    private long bytes;

    Pipe(String program, Path file, Export.Plan plan) throws IOException {
        this.program = program; this.file = file; this.plan = plan;
        String name = file.getFileName().toString(), end = name.substring(name.lastIndexOf('.'));
        silent = plan.sound ? file.resolveSibling(name + ".silent.part" + end) : file;
        sound = file.resolveSibling(name + ".wav.part");
        picture = ByteBuffer.allocateDirect(plan.width * plan.height * 3 / 2 * (plan.deep ? 2 : 1));
        List<String> call = new ArrayList<>(Arrays.asList(program, "-hide_banner", "-loglevel", "error", "-y", "-f", "rawvideo", "-pix_fmt", plan.deep ? "p010le" : "nv12",
            "-s", plan.width + "x" + plan.height, "-r", "" + plan.fps, "-color_range", "tv", "-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709", "-i", "-", "-an"));
        String rate = "" + plan.bitrate, ten = plan.deep ? "yuv420p10le" : "yuv420p", gop = "" + Math.max(1, Math.round(plan.spacing * plan.fps));
        switch (plan.format) {
            case Export.PRORES: add(call, "-c:v", "prores_ks", "-profile:v", "3", "-vendor", "apl0", "-pix_fmt", "yuv422p10le"); break;
            case Export.VP9: add(call, "-c:v", "libvpx-vp9", "-b:v", rate, "-row-mt", "1", "-deadline", "realtime", "-cpu-used", "5", "-g", gop, "-pix_fmt", ten); break;
            case Export.FFV1: add(call, "-c:v", "ffv1", "-level", "3", "-slices", "16", "-slicecrc", "1", "-pix_fmt", ten); break;
            case Export.HEVC: add(call, "-c:v", "libx265", "-preset", "fast", "-b:v", rate, "-g", gop, "-tag:v", "hvc1", "-x265-params", "log-level=error", "-pix_fmt", ten); break;
            case Export.AV1: add(call, "-c:v", "libsvtav1", "-preset", "8", "-b:v", rate, "-g", gop, "-pix_fmt", ten); break;
            default: add(call, "-c:v", "libx264", "-preset", "veryfast", "-b:v", rate, "-g", gop, "-pix_fmt", "yuv420p");
        }
        add(call, "-color_range", "tv", "-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709");
        call.add(silent.toString());
        hardware = false;
        process = new ProcessBuilder(call).redirectOutput(ProcessBuilder.Redirect.INHERIT).start();
        listen(process, said);
        to = Channels.newChannel(process.getOutputStream());
        wave = plan.sound ? new RandomAccessFile(sound.toFile(), "rw") : null;
        if (wave != null) { wave.setLength(0); wave.write(new byte[44]); }
    }
    private static void add(List<String> to, String... more) { to.addAll(Arrays.asList(more)); }
    private static void listen(Process p, StringBuilder into) {
        Thread t = new Thread(() -> {
            try (BufferedReader in = new BufferedReader(new InputStreamReader(p.getErrorStream(), StandardCharsets.UTF_8))) {
                for (String line; (line = in.readLine()) != null;) synchronized (into) { if (into.length() < 4000) into.append(line).append('\n'); }
            } catch (IOException gone) { /* it ended */ }
        }, "Gore ffmpeg");
        t.setDaemon(true);
        t.start();
    }
    private IOException trouble() {
        String text;
        synchronized (said) { text = said.toString().trim(); }
        if (!text.isEmpty()) System.err.println("[Gore] ffmpeg: " + text);
        int cut = text.indexOf('\n');
        return new IOException("FFmpeg stopped" + (text.isEmpty() ? "" : ": " + (cut < 0 ? text : text.substring(0, cut))));
    }

    @Override public boolean hardware() { return hardware; }
    @Override public ByteBuffer picture() { picture.clear(); return picture; }
    @Override public void pictureDone() throws IOException {
        picture.clear();
        try { while (picture.hasRemaining()) to.write(picture); }
        catch (IOException gone) { ends(5); throw trouble(); }
    }
    @Override public void sound(byte[] pcm, int count) throws IOException { if (wave != null) { wave.write(pcm, 0, count); bytes += count; } }

    @Override public void close() throws IOException {
        to.close();
        if (!ends(600) || process.exitValue() != 0) { end(); throw trouble(); }
        if (wave == null) return;
        ByteBuffer head = ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        int size = (int) Math.min(bytes, 0xffffffffL - 36);
        head.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(size + 36).put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short) 1).putShort((short) 2)
            .putInt(Video.SOUND_RATE).putInt(Video.SOUND_RATE * 4).putShort((short) 4).putShort((short) 16).put("data".getBytes(StandardCharsets.US_ASCII)).putInt(size);
        wave.seek(0); wave.write(head.array()); wave.close();
        String[] how = plan.format == Export.PRORES ? new String[]{"pcm_s16le"} : plan.format == Export.FFV1 ? new String[]{"flac"}
            : plan.format == Export.VP9 ? new String[]{"libopus", "-b:a", "" + plan.voice} : new String[]{"aac", "-b:a", "" + plan.voice};
        List<String> call = new ArrayList<>(Arrays.asList(program, "-hide_banner", "-loglevel", "error", "-y", "-i", silent.toString(), "-f", "wav", "-i", sound.toString(), "-c:v", "copy", "-c:a"));
        call.addAll(Arrays.asList(how));
        call.add(file.toString());
        Process join = new ProcessBuilder(call).start();
        listen(join, said);
        join.getOutputStream().close();
        try { if (!join.waitFor(600, TimeUnit.SECONDS) || join.exitValue() != 0) { join.destroy(); throw trouble(); } }
        catch (InterruptedException stop) { join.destroy(); throw new IOException("stopped"); }
        finally { clean(); }
    }
    private boolean ends(int seconds) { try { return process.waitFor(seconds, TimeUnit.SECONDS); } catch (InterruptedException stop) { return false; } }
    private void clean() {
        try { if (wave != null) wave.close(); } catch (IOException ignored) { }
        try { Files.deleteIfExists(sound); if (!silent.equals(file)) Files.deleteIfExists(silent); } catch (IOException ignored) { }
    }
    @Override public void end() {
        process.destroyForcibly();
        ends(5);
        clean();
    }

    // ---- is there one

    private static volatile String found, asked;
    /** The place the player gave, otherwise the one Windows finds by itself. Null without one. Not on the game's thread the first time. */
    static synchronized String find(String own) {
        String key = own == null ? "" : own;
        if (key.equals(asked)) return found;
        String got = null;
        List<String> tries = new ArrayList<>();
        if (!key.isEmpty()) { tries.add(key); tries.add(Paths.get(key).resolve("ffmpeg.exe").toString()); tries.add(Paths.get(key).resolve("bin").resolve("ffmpeg.exe").toString()); }
        // Only real places on the search path, so nothing lying in the game's folder is ever started.
        String path = System.getenv("PATH");
        if (path != null) for (String dir : path.split(java.io.File.pathSeparator)) try { Path p = Paths.get(dir.replace("\"", "")); if (p.isAbsolute()) tries.add(p.resolve("ffmpeg.exe").toString()); } catch (RuntimeException odd) { /* not a place */ }
        for (String one : tries) {
            try {
                if (!Files.isRegularFile(Paths.get(one))) continue;
                Process p = new ProcessBuilder(one, "-hide_banner", "-version").redirectErrorStream(true).start();
                p.getOutputStream().close();
                byte[] some = new byte[64];
                int n;
                try (InputStream in = p.getInputStream()) { n = in.read(some); while (in.read(new byte[4096]) >= 0) { } }
                if (p.waitFor(10, TimeUnit.SECONDS) && n > 14 && new String(some, 0, n, StandardCharsets.US_ASCII).startsWith("ffmpeg version")) { got = one; break; }
            } catch (IOException | InterruptedException | RuntimeException no) { /* the next one */ }
        }
        found = got; asked = key;
        return got;
    }
}
