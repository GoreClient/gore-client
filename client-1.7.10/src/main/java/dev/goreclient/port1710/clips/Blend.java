package dev.goreclient.port1710.clips;

import java.nio.ByteBuffer;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.RecursiveAction;

/** Mixes the pictures of one video frame together and turns them into the colors an encoder wants. */
final class Blend {
    private final int width, height;
    private final int[] sums;
    private final ForkJoinPool pool;
    private int count;

    Blend(int width, int height, int workers) {
        this.width = width; this.height = height;
        sums = new int[width * height];
        extra = new int[width * height];
        pool = new ForkJoinPool(workers);
    }
    // Two colors share a number: red and blue here, green there. 16 bits each hold 256 pictures.
    private final int[] extra;

    private interface Rows { void run(int from, int to); }
    private void rows(Rows job) {
        int pieces = pool.getParallelism() * 2, pairs = height / 2;
        pool.invoke(new RecursiveAction() {
            @Override protected void compute() {
                RecursiveAction[] parts = new RecursiveAction[pieces];
                for (int i = 0; i < pieces; i++) {
                    int from = pairs * i / pieces * 2, to = pairs * (i + 1) / pieces * 2;
                    parts[i] = new RecursiveAction() { @Override protected void compute() { job.run(from, to); } };
                }
                invokeAll(parts);
            }
        });
    }

    /** One picture as the graphics card gives it: red, green, blue, unused, with the lowest row first. */
    void add(ByteBuffer rgba) {
        boolean first = count++ == 0;
        java.nio.IntBuffer pixels = rgba.duplicate().order(java.nio.ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        rows((from, to) -> {
            int[] line = new int[width];
            java.nio.IntBuffer view = pixels.duplicate();
            for (int y = from; y < to; y++) {
                view.position((height - 1 - y) * width);
                view.get(line);
                int at = y * width;
                if (first) for (int x = 0; x < width; x++) { int p = line[x]; sums[at + x] = p & 0xff00ff; extra[at + x] = p >>> 8 & 255; }
                else for (int x = 0; x < width; x++) { int p = line[x]; sums[at + x] += p & 0xff00ff; extra[at + x] += p >>> 8 & 255; }
            }
        });
    }

    /** Writes the mix as NV12 in the HD color standard (BT.709, 16 to 235) and starts over. */
    void write(ByteBuffer out) {
        int n = count;
        count = 0;
        // Brightness weights for a sum of n pictures, as 16-bit fractions.
        int k = 65536 / n;
        rows((from, to) -> {
            byte[] bright = new byte[width], color = new byte[width];
            ByteBuffer target = out.duplicate();
            for (int y = from; y < to; y++) {
                int at = y * width;
                for (int x = 0; x < width; x++) {
                    int s = sums[at + x];
                    int r = (s & 0xffff) * k >>> 8, g = extra[at + x] * k >>> 8, b = (s >>> 16) * k >>> 8;   // now 0 to 65280
                    bright[x] = (byte) (16 * 65536 + 47 * r + 157 * g + 16 * b + 32768 >>> 16);
                }
                target.position(at);
                target.put(bright);
                if ((y & 1) != 0) continue;
                for (int x = 0; x < width; x += 2) {
                    int a = at + x, c = a + width;
                    int s0 = sums[a], s1 = sums[a + 1], s2 = sums[c], s3 = sums[c + 1];
                    int r = ((s0 & 0xffff) + (s1 & 0xffff) + (s2 & 0xffff) + (s3 & 0xffff) >>> 2) * k >>> 8;
                    int b = ((s0 >>> 16) + (s1 >>> 16) + (s2 >>> 16) + (s3 >>> 16) >>> 2) * k >>> 8;
                    int g = (extra[a] + extra[a + 1] + extra[c] + extra[c + 1] >>> 2) * k >>> 8;
                    color[x] = (byte) (128 * 65536 - 26 * r - 86 * g + 112 * b + 32768 >>> 16);
                    color[x + 1] = (byte) (128 * 65536 + 112 * r - 102 * g - 10 * b + 32768 >>> 16);
                }
                target.position(width * height + y / 2 * width);
                target.put(color);
            }
        });
    }

    /** The same from 10 bits a color (red lowest, four bytes together), as P010: two bytes each, the highest ten bits used. */
    void deep(ByteBuffer rgb, ByteBuffer out) {
        java.nio.IntBuffer pixels = rgb.duplicate().order(java.nio.ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        java.nio.ShortBuffer to = out.duplicate().order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer();
        rows((from, end) -> {
            int[] one = new int[width], two = new int[width];
            short[] bright = new short[width], color = new short[width];
            java.nio.IntBuffer in = pixels.duplicate();
            java.nio.ShortBuffer target = to.duplicate();
            for (int y = from; y < end; y += 2) {
                in.position((height - 1 - y) * width); in.get(one);
                in.position((height - 2 - y) * width); in.get(two);
                for (int k = 0; k < 2; k++) {
                    int[] line = k == 0 ? one : two;
                    for (int x = 0; x < width; x++) { int p = line[x]; bright[x] = ten(64 + 876 / 1023f * (.2126f * (p & 1023) + .7152f * (p >>> 10 & 1023) + .0722f * (p >>> 20 & 1023))); }
                    target.position((y + k) * width); target.put(bright);
                }
                for (int x = 0; x < width; x += 2) {
                    int a = one[x], b = one[x + 1], c = two[x], d = two[x + 1];
                    float red = four(a, b, c, d), green = four(a >>> 10, b >>> 10, c >>> 10, d >>> 10), blue = four(a >>> 20, b >>> 20, c >>> 20, d >>> 20), l = .2126f * red + .7152f * green + .0722f * blue;
                    color[x] = ten(512 + 896 * (blue - l) / 1.8556f);
                    color[x + 1] = ten(512 + 896 * (red - l) / 1.5748f);
                }
                target.position(width * height + y / 2 * width); target.put(color);
            }
        });
    }
    private static float four(int a, int b, int c, int d) { return ((a & 1023) + (b & 1023) + (c & 1023) + (d & 1023)) / 4092f; }
    private static short ten(float v) { return (short) (Math.round(Math.max(0, Math.min(1023, v))) << 6); }

    /** Goes over from one finished picture to another. Both are in an encoder's colors, so this is the same as mixing what is seen. */
    void cross(ByteBuffer old, ByteBuffer next, ByteBuffer out, float part, boolean deep) {
        int k = Math.round(part * 256), all = width * height * 3 / 2 * (deep ? 2 : 1), pieces = height * 3 / 2;
        rows((from, end) -> {
            int a = (int) ((long) from * pieces / height) * (all / pieces), b = (int) ((long) end * pieces / height) * (all / pieces);
            byte[] x = new byte[b - a], y = new byte[b - a];
            ByteBuffer p = old.duplicate(), q = next.duplicate(), o = out.duplicate();
            p.position(a); p.get(x); q.position(a); q.get(y);
            if (deep) for (int i = 0; i < x.length; i += 2) {
                int v = ((x[i] & 255 | (x[i + 1] & 255) << 8) * (256 - k) + (y[i] & 255 | (y[i + 1] & 255) << 8) * k >>> 8) & 0xffc0;
                x[i] = (byte) v; x[i + 1] = (byte) (v >> 8);
            } else for (int i = 0; i < x.length; i++) x[i] = (byte) ((x[i] & 255) * (256 - k) + (y[i] & 255) * k + 128 >>> 8);
            o.position(a); o.put(x);
        });
    }

    void close() { pool.shutdown(); }
}
