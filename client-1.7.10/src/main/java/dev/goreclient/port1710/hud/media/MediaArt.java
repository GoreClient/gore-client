package dev.goreclient.port1710.hud.media;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/**
 * A decoded cover and the colours taken from it. The colour rules are ported to Java from Polyfrost
 * MediaSession, Apache-2.0, the blur from Polyfrost EvergreenHUD, GPL-3.0 (see META-INF/licenses).
 */
final class MediaArt {
    private static final int KEPT = 512, SAMPLE = 24;
    final int width, height, accent, average;
    private final int[] pixels;

    private MediaArt(int width, int height, int[] pixels) {
        this.width = width; this.height = height; this.pixels = pixels;
        accent = vivid();
        average = mean();
    }

    /** Null for anything that is not a picture of a sensible size. */
    static MediaArt decode(byte[] bytes) {
        ImageReader reader = null;
        try (ImageInputStream input = new javax.imageio.stream.MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            java.util.Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) return null;
            reader = readers.next();
            reader.setInput(input, true, true);
            int w = reader.getWidth(0), h = reader.getHeight(0);
            if (w < 1 || h < 1 || w > 4096 || h > 4096) return null;
            BufferedImage image = reader.read(0);
            int[] argb = image.getRGB(0, 0, w, h, null, 0, w);
            int most = Math.max(w, h);
            if (most <= KEPT) return new MediaArt(w, h, argb);
            int sw = Math.max(1, Math.round(w * (float) KEPT / most)), sh = Math.max(1, Math.round(h * (float) KEPT / most));
            return new MediaArt(sw, sh, resize(argb, w, 0, 0, w, h, sw, sh));
        } catch (java.io.IOException | RuntimeException bad) {
            return null;
        } finally {
            if (reader != null) reader.dispose();
        }
    }

    /** The middle of the picture at exactly the size it has on screen, so no pixel is skipped. */
    ByteBuffer square(int side) {
        float cut = Math.min(width, height);
        return bytes(resize(pixels, width, (width - cut) / 2, (height - cut) / 2, cut, cut, side, side));
    }

    /** The picture cut to the card's shape and blurred. {@code blur} counts in pixels of the result. */
    ByteBuffer backdrop(int w, int h, float blur) {
        float shape = w / (float) h;
        float cw = width / (float) height > shape ? height * shape : width, ch = width / (float) height > shape ? height : width / shape;
        int[] out = resize(pixels, width, (width - cw) / 2, (height - ch) / 2, cw, ch, w, h);
        if (blur > 0) {
            int radius = Math.max(1, Math.round(((float) Math.sqrt(4 * blur * blur + 1) - 1) / 2));
            int[] other = new int[out.length];
            for (int pass = 0; pass < 3; pass++) {
                box(out, other, h, w, w, 1, radius);
                box(other, out, w, h, 1, w, radius);
            }
        }
        return bytes(out);
    }

    private static void box(int[] from, int[] to, int lines, int length, int lineStep, int step, int radius) {
        int window = radius * 2 + 1;
        for (int line = 0; line < lines; line++) {
            int base = line * lineStep, r = 0, g = 0, b = 0;
            for (int i = -radius; i <= radius; i++) {
                int c = from[base + Math.max(0, Math.min(length - 1, i)) * step];
                r += c >> 16 & 255; g += c >> 8 & 255; b += c & 255;
            }
            for (int i = 0; i < length; i++) {
                to[base + i * step] = 0xff000000 | r / window << 16 | g / window << 8 | b / window;
                int in = from[base + Math.min(length - 1, i + radius + 1) * step], out = from[base + Math.max(0, i - radius) * step];
                r += (in >> 16 & 255) - (out >> 16 & 255);
                g += (in >> 8 & 255) - (out >> 8 & 255);
                b += (in & 255) - (out & 255);
            }
        }
    }

    /** Area average going down, straight interpolation going up. */
    private static int[] resize(int[] from, int stride, float x0, float y0, float w, float h, int sw, int sh) {
        int rows = from.length / stride;
        int[] out = new int[sw * sh];
        for (int y = 0; y < sh; y++) for (int x = 0; x < sw; x++) {
            float left = x0 + x * w / sw, right = x0 + (x + 1) * w / sw, top = y0 + y * h / sh, bottom = y0 + (y + 1) * h / sh;
            if (right - left < 1) { float c = (left + right) / 2; left = c - .5f; right = c + .5f; }
            if (bottom - top < 1) { float c = (top + bottom) / 2; top = c - .5f; bottom = c + .5f; }
            float r = 0, g = 0, b = 0, sum = 0;
            for (int py = (int) Math.floor(top); py < bottom; py++) {
                float high = Math.min(bottom, py + 1) - Math.max(top, py);
                int row = Math.max(0, Math.min(rows - 1, py)) * stride;
                for (int px = (int) Math.floor(left); px < right; px++) {
                    int c = from[row + Math.max(0, Math.min(stride - 1, px))];
                    // See-through parts of a picture show black, as on the card itself.
                    float part = high * (Math.min(right, px + 1) - Math.max(left, px)), seen = part * (c >>> 24) / 255f;
                    r += (c >> 16 & 255) * seen; g += (c >> 8 & 255) * seen; b += (c & 255) * seen; sum += part;
                }
            }
            out[y * sw + x] = 0xff000000 | Math.round(r / sum) << 16 | Math.round(g / sum) << 8 | Math.round(b / sum);
        }
        return out;
    }

    private static ByteBuffer bytes(int[] argb) {
        ByteBuffer out = ByteBuffer.allocateDirect(argb.length * 4).order(ByteOrder.nativeOrder());
        for (int c : argb) out.put((byte) (c >> 16)).put((byte) (c >> 8)).put((byte) c).put((byte) (c >>> 24));
        out.flip();
        return out;
    }

    private int mean() {
        long r = 0, g = 0, b = 0;
        for (int c : pixels) { r += c >> 16 & 255; g += c >> 8 & 255; b += c & 255; }
        int n = pixels.length;
        return 0xff000000 | (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
    }

    /** Strong colours count most, a mostly grey cover gives its plain average, and dark results are lifted. */
    private int vivid() {
        double r = 0, g = 0, b = 0, total = 0, pr = 0, pg = 0, pb = 0;
        for (int y = 0; y < SAMPLE; y++) for (int x = 0; x < SAMPLE; x++) {
            int c = pixels[(y * 2 + 1) * height / (SAMPLE * 2) * width + (x * 2 + 1) * width / (SAMPLE * 2)];
            int cr = c >> 16 & 255, cg = c >> 8 & 255, cb = c & 255;
            double weight = (Math.max(cr, Math.max(cg, cb)) - Math.min(cr, Math.min(cg, cb))) / 255.0, w = weight * weight;
            r += cr * w; g += cg * w; b += cb * w; total += w;
            pr += cr; pg += cg; pb += cb;
        }
        boolean strong = total >= 2;
        double divisor = strong ? total : SAMPLE * SAMPLE;
        r = (strong ? r : pr) / divisor; g = (strong ? g : pg) / divisor; b = (strong ? b : pb) / divisor;
        double top = Math.max(r, Math.max(g, b));
        if (top > 0 && top < 170) { double lift = 170 / top; r *= lift; g *= lift; b *= lift; }
        return 0xff000000 | channel(r) << 16 | channel(g) << 8 | channel(b);
    }
    private static int channel(double value) { return Math.max(0, Math.min(255, (int) value)); }
}
