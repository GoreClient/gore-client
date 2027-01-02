package dev.goreclient.port1710.clips;

import java.io.ByteArrayOutputStream;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/** One thing that happened, and after which game tick. */
final class Rec {
    static final byte PACKET = 0, SELF = 1, VIEW = 2, SOUND = 3, SLOT = 4, CRIT = 5, HUD = 6, OTHER = 7, VOICE = 8, MARK = 9;
    final byte type;
    final int tick;
    /** How far into the tick, 0 to 250. */
    final int part;
    private byte[] data;
    private int full;   // the real size while the data is squeezed, otherwise 0

    Rec(byte type, int tick, byte[] data) { this(type, tick, 0, data); }
    Rec(byte type, int tick, int part, byte[] data) { this.type = type; this.tick = tick; this.part = part; this.data = data; }

    /** Pieces of the map are large and squeeze well. Small packets stay as they are. */
    void squeeze() {
        if (full != 0 || data.length < 2048) return;
        Deflater deflater = new Deflater(Deflater.BEST_SPEED);
        try {
            deflater.setInput(data);
            deflater.finish();
            byte[] out = new byte[data.length];
            int size = deflater.deflate(out);
            if (!deflater.finished() || size > data.length * 9 / 10) return;
            full = data.length;
            data = java.util.Arrays.copyOf(out, size);
        } finally { deflater.end(); }
    }
    /** The same at another moment. What is squeezed stays squeezed, or a long clip would fill the memory. */
    Rec at(int tick, int part) {
        Rec to = new Rec(type, tick, part, data);
        to.full = full;
        return to;
    }
    int held() { return data.length + 48; }

    byte[] data() {
        if (full == 0) return data;
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(data);
            byte[] out = new byte[full];
            int at = 0;
            while (at < full) {
                int n = inflater.inflate(out, at, full - at);
                if (n == 0) throw new IllegalStateException("a saved packet is cut short");
                at += n;
            }
            return out;
        } catch (java.util.zip.DataFormatException broken) { throw new IllegalStateException(broken); }
        finally { inflater.end(); }
    }

    /** Reads the parts of a packet that say what it is about. */
    static final class In {
        final byte[] b;
        int at;
        In(byte[] b) { this.b = b; }
        int u8() { return b[at++] & 255; }
        int i16() { return (short) (u8() << 8 | u8()); }
        int i32() { return u8() << 24 | u8() << 16 | u8() << 8 | u8(); }
        long i64() { return (long) i32() << 32 | i32() & 0xffffffffL; }
        float f32() { return Float.intBitsToFloat(i32()); }
        double f64() { return Double.longBitsToDouble(i64()); }
        int var() { int r = 0, s = 0, v; do { v = u8(); r |= (v & 127) << s; s += 7; } while ((v & 128) != 0 && s < 35); return r; }
        String text() {
            int n = var();
            if (n < 0 || n > b.length - at) throw new IndexOutOfBoundsException();
            String s = new String(b, at, n, java.nio.charset.StandardCharsets.UTF_8);
            at += n;
            return s;
        }
        int left() { return b.length - at; }
    }

    static final class Out {
        private final ByteArrayOutputStream to = new ByteArrayOutputStream(64);
        Out u8(int v) { to.write(v); return this; }
        Out i16(int v) { return u8(v >> 8).u8(v); }
        Out i32(int v) { return i16(v >> 16).i16(v); }
        Out i64(long v) { return i32((int) (v >> 32)).i32((int) v); }
        Out f32(float v) { return i32(Float.floatToRawIntBits(v)); }
        Out f64(double v) { return i64(Double.doubleToRawLongBits(v)); }
        Out var(int v) { while ((v & ~127) != 0) { u8(v & 127 | 128); v >>>= 7; } return u8(v); }
        Out text(String s) { byte[] b = s.getBytes(java.nio.charset.StandardCharsets.UTF_8); var(b.length); to.write(b, 0, b.length); return this; }
        Out bytes(byte[] b) { to.write(b, 0, b.length); return this; }
        int size() { return to.size(); }
        byte[] done() { return to.toByteArray(); }
        void clear() { to.reset(); }
    }
}
