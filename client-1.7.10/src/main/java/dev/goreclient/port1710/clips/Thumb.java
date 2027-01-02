package dev.goreclient.port1710.clips;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import javax.imageio.ImageIO;

/** The small picture in front of a clip. */
final class Thumb {
    static final int WIDTH = 384, HEIGHT = 216;
    private Thumb() {}

    /** From the window's pixels, lowest row first. The middle is kept when the window has another shape. */
    static byte[] make(ByteBuffer rgba, int width, int height) throws IOException {
        if (rgba == null) return new byte[0];
        double scale = Math.min(width / (double) WIDTH, height / (double) HEIGHT);
        double left = (width - WIDTH * scale) / 2, top = (height - HEIGHT * scale) / 2;
        int n = Math.max(1, Math.min(4, (int) scale));
        BufferedImage out = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < HEIGHT; y++) for (int x = 0; x < WIDTH; x++) {
            int r = 0, g = 0, b = 0;
            for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
                int sx = Math.min(width - 1, (int) (left + (x + (i + .5) / n) * scale));
                int sy = height - 1 - Math.min(height - 1, (int) (top + (y + (j + .5) / n) * scale));
                int at = (sy * width + sx) * 4;
                r += rgba.get(at) & 255; g += rgba.get(at + 1) & 255; b += rgba.get(at + 2) & 255;
            }
            out.setRGB(x, y, r / (n * n) << 16 | g / (n * n) << 8 | b / (n * n));
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(out, "jpg", bytes);
        return bytes.toByteArray();
    }
}
