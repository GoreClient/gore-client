package dev.goreclient.port1710.clips;

import java.util.List;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;

/** Your microphone in a clip. Only while "Record microphone" is on, and only into the clip files on this PC. */
public final class Voice {
    static final int RATE = 24000, TICK = RATE / 20;
    private static final int[] STEPS = new int[89], MOVES = {-1, -1, -1, -1, 2, 4, 6, 8};
    static { for (int i = 0; i < 89; i++) STEPS[i] = (int) Math.round(7 * Math.pow(1.1, i) + .5 * Math.min(1, i / 8.0)); }

    private Voice() {}

    // ---- listening

    private static TargetDataLine line;
    private static boolean failed;
    private static int channels = 1, wait;
    private static volatile float loud;

    /** Once a tick. Takes in what was said since the last one. */
    static void tick(boolean wanted) {
        if (!wanted) { failed = false; stop(); return; }
        if (line == null) {
            if (failed && ++wait % 200 != 0) return;
            open();
            return;
        }
        int have = line.available() / (2 * channels) / 2 * 2;
        if (have < 64) return;
        have = Math.min(have, 48000);
        byte[] raw = new byte[have * 2 * channels];
        int got = line.read(raw, 0, raw.length) / (2 * channels) / 2;
        short[] pcm = new short[got];
        int most = 0;
        for (int i = 0; i < got; i++) {
            int sum = 0;
            for (int k = 0; k < 2 * channels; k++) { int at = (i * 2 * channels + k) * 2; sum += (short) (raw[at] & 255 | raw[at + 1] << 8); }
            pcm[i] = (short) (sum / (2 * channels));
            most = Math.max(most, Math.abs(pcm[i]));
        }
        loud = most / 32768f;
        if (got > 0) Clips.add(Rec.VOICE, pack(pcm));
    }
    private static void open() {
        for (int n = 1; n <= 2; n++) {
            AudioFormat format = new AudioFormat(48000, 16, n, true, false);
            try {
                TargetDataLine next = (TargetDataLine) AudioSystem.getLine(new DataLine.Info(TargetDataLine.class, format));
                next.open(format, 48000 * 2 * n);
                next.start();
                line = next; channels = n; failed = false;
                return;
            } catch (Exception | LinkageError absent) { /* the other way, or no microphone at all */ }
        }
        if (!failed) Moment.say("No microphone was found. Clips go on without one.");
        failed = true;
    }
    static void stop() {
        TargetDataLine was = line;
        line = null; loud = 0;
        if (was != null) { was.stop(); was.close(); }
    }
    /** How loud it is now, 0 to 1. */
    public static float level() { return loud; }
    public static boolean listening() { return line != null; }

    // ---- packed to a quarter: each step says how far the sound moved (IMA ADPCM)

    static byte[] pack(short[] pcm) {
        byte[] out = new byte[6 + (pcm.length + 1) / 2];
        int level = pcm.length == 0 ? 0 : pcm[0], step = 20;
        out[0] = (byte) (pcm.length >> 8); out[1] = (byte) pcm.length; out[2] = (byte) (level >> 8); out[3] = (byte) level; out[4] = (byte) step;
        for (int i = 0; i < pcm.length; i++) {
            int size = STEPS[step], off = pcm[i] - level, code = 0;
            if (off < 0) { code = 8; off = -off; }
            if (off >= size) { code |= 4; off -= size; }
            if (off >= size >> 1) { code |= 2; off -= size >> 1; }
            if (off >= size >> 2) code |= 1;
            level = move(level, size, code);
            step = Math.max(0, Math.min(88, step + MOVES[code & 7]));
            out[6 + i / 2] |= (byte) (i % 2 == 0 ? code : code << 4);
        }
        return out;
    }
    private static int move(int level, int size, int code) {
        int by = size >> 3;
        if ((code & 4) != 0) by += size;
        if ((code & 2) != 0) by += size >> 1;
        if ((code & 1) != 0) by += size >> 2;
        return Math.max(-32768, Math.min(32767, (code & 8) != 0 ? level - by : level + by));
    }
    static int length(byte[] data) { return (data[0] & 255) << 8 | data[1] & 255; }
    static short[] unpack(byte[] data) {
        short[] pcm = new short[length(data)];
        int level = (short) (data[2] << 8 | data[3] & 255), step = Math.min(88, data[4] & 255);
        for (int i = 0; i < pcm.length && 6 + i / 2 < data.length; i++) {
            int code = data[6 + i / 2] >> (i % 2 == 0 ? 0 : 4) & 15;
            level = move(level, STEPS[step], code);
            step = Math.max(0, Math.min(88, step + MOVES[code & 7]));
            pcm[i] = (short) level;
        }
        return pcm;
    }

    /** All of it in one clip, by time. */
    static final class Track {
        private final List<Rec> recs;
        private final long[] from;
        private final int[] size;
        private int at = -1;
        private short[] now;
        Track(List<Rec> recs) {
            this.recs = recs;
            from = new long[recs.size()]; size = new int[recs.size()];
            long end = Long.MIN_VALUE / 2;
            for (int i = 0; i < from.length; i++) {
                size[i] = length(recs.get(i).data());
                long right = (long) recs.get(i).tick * TICK - size[i];
                // The clock of the sound card and the game's ticks never agree, so pieces go on where the last one ended until it is too far off.
                from[i] = Math.abs(right - end) < RATE / 6 ? end : right;
                end = from[i] + size[i];
            }
        }
        boolean empty() { return from.length == 0; }
        /** At a moment in samples since the start. */
        float sample(double when) {
            long a = (long) Math.floor(when);
            float t = (float) (when - a);
            return one(a) * (1 - t) + one(a + 1) * t;
        }
        private int one(long when) {
            if (at < 0 || when < from[at] || when >= from[at] + size[at]) {
                int low = 0, high = from.length - 1;
                while (low < high) { int mid = low + high + 1 >>> 1; if (from[mid] <= when) low = mid; else high = mid - 1; }
                if (from.length == 0 || when < from[low] || when >= from[low] + size[low]) return 0;
                if (low != at) { at = low; now = unpack(recs.get(low).data()); }
            }
            return now[(int) (when - from[at])];
        }
    }

    // ---- in the preview

    private static SourceDataLine out;
    private static Replay whose;
    private static double next;
    static void play(Replay replay) {
        if (replay.source.voice.isEmpty()) return;
        Project.Part p = replay.part;
        float gain = p.mute ? 0 : p.volume * p.volumes[Project.VOICE];
        double here = replay.clock() * TICK;
        if (out == null) {
            try { AudioFormat f = new AudioFormat(RATE, 16, 1, true, false); SourceDataLine l = AudioSystem.getSourceDataLine(f); l.open(f, RATE / 2); l.start(); out = l; }
            catch (Exception | LinkageError absent) { return; }
            whose = null;
        }
        if (whose != replay || Math.abs(next - here) > RATE * Math.max(1, p.speed)) { whose = replay; out.flush(); next = here; }
        int want = Math.min(out.available() / 2, (int) ((here + RATE * .15 * p.speed - next) / p.speed));
        if (want <= 0) return;
        byte[] data = new byte[want * 2];
        for (int i = 0; i < want; i++) { int v = Math.max(-32768, Math.min(32767, Math.round(replay.source.track().sample(next) * gain))); data[i * 2] = (byte) v; data[i * 2 + 1] = (byte) (v >> 8); next += p.speed; }
        out.write(data, 0, data.length);
    }
    static void hush() { if (out != null) { out.stop(); out.flush(); out.close(); out = null; } whose = null; }
}
