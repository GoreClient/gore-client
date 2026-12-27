package gg.gore.client.studio;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.zip.CRC32;
import java.util.Iterator;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** Accept a portrait or a pre-mapped vanilla atlas. All conversion happens on the reader thread. */
final class LocalCapeAtlas {
    static final int WIDTH = 64, HEIGHT = 32, MAX_BYTES = 8 * 1024 * 1024;
    private static final int SCALE = 32;
    private static final int IHDR = 0x49484452, IDAT = 0x49444154, IEND = 0x49454e44;
    private static final byte[] SIGNATURE = {(byte)137, 80, 78, 71, 13, 10, 26, 10};

    static BufferedImage load(Path path) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Not an ordinary cape file");
        byte[] data;
        try (InputStream input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS);
                ByteArrayOutputStream result = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[4096];
            int count;
            while ((count = input.read(chunk)) != -1) {
                if (result.size() + count > MAX_BYTES) throw new IOException("Cape file too large");
                result.write(chunk, 0, count);
            }
            data = result.toByteArray();
        }
        return decode(data);
    }

    static BufferedImage decode(byte[] data) throws IOException {
        if (data.length < 45 || data.length > MAX_BYTES) throw new IOException("Invalid cape PNG length");
        for (int i = 0; i < SIGNATURE.length; i++) {
            if (data[i] != SIGNATURE[i]) throw new IOException("Invalid cape PNG signature");
        }

        // Pass only the critical RGB(A) chunks to the decoder. Keep ancillary metadata,
        // compressed profiles/text, APNG data and arbitrary private tags out of that path.
        ByteArrayOutputStream pixelsOnly = new ByteArrayOutputStream(data.length);
        pixelsOnly.write(SIGNATURE);
        boolean header = false, image = false, end = false;
        boolean portrait = false;
        int start = SIGNATURE.length;
        while (start <= data.length - 12) {
            int size = intAt(data, start), type = intAt(data, start + 4);
            if (size < 0 || size > data.length - start - 12) throw new IOException("Invalid cape PNG chunk");
            CRC32 crc = new CRC32();
            crc.update(data, start + 4, size + 4);
            if ((int)crc.getValue() != intAt(data, start + 8 + size)) throw new IOException("Invalid cape PNG CRC");
            if (!header && type != IHDR) throw new IOException("Missing cape PNG header");
            if (type == IHDR) {
                if (header || size != 13) throw new IOException("Bad cape PNG header");
                int w = intAt(data, start + 8), h = intAt(data, start + 12);
                portrait = w >= 96 && h >= w && h <= 4096 && w * h <= 10_000_000;
                if ((!portrait && (w != WIDTH || h != HEIGHT || data.length > 65_536))
                        || data[start + 16] != 8 || (data[start + 17] != 6 && !(portrait && data[start + 17] == 2)) || data[start + 18] != 0
                        || data[start + 19] != 0 || data[start + 20] != 0) {
                    throw new IOException("Expected a noninterlaced portrait PNG or a 64-by-32 RGBA cape");
                }
                header = true;
            } else if (type == IDAT) {
                image = true;
            } else if (type == IEND) {
                if (!image || size != 0) throw new IOException("Incomplete cape PNG");
                end = true;
            } else if ((data[start + 4] & 0x20) == 0) {
                throw new IOException("Unexpected cape PNG critical chunk");
            }
            if (type == IHDR || type == IDAT || type == IEND) pixelsOnly.write(data, start, size + 12);
            start += size + 12;
            if (end) break;
        }
        if (!end || start != data.length) throw new IOException("Incomplete cape PNG");
        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("png");
        if (!readers.hasNext()) throw new IOException("No cape PNG reader");
        ImageReader reader = readers.next();
        try (MemoryCacheImageInputStream input =
                    new MemoryCacheImageInputStream(new ByteArrayInputStream(pixelsOnly.toByteArray()))) {
            reader.setInput(input, true, true);
            BufferedImage imageData = reader.read(0);
            if (imageData == null) throw new IOException("Unreadable cape PNG");
            if (portrait) imageData = mapPortrait(imageData);
            if (!hasFace(imageData, 1) || !hasFace(imageData, 12)) {
                throw new IOException("Both cape faces must contain artwork");
            }
            return imageData;
        } finally {
            reader.dispose();
        }
    }

    private static BufferedImage mapPortrait(BufferedImage source) {
        BufferedImage atlas = new BufferedImage(WIDTH * SCALE, HEIGHT * SCALE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = atlas.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            // Keep the full width of tall photos and the bottom edge. Trim excess sky above.
            int w = source.getWidth(), h = source.getHeight();
            int cropW = Math.min(w, h * 10 / 16), left = (w - cropW) / 2;
            int top = Math.max(0, h - w * 16 / 10);
            for (int u : new int[]{1, 12}) {
                g.drawImage(source, u * SCALE, SCALE, (u + 10) * SCALE, 17 * SCALE,
                        left, top, left + cropW, h, null);
            }
            // Wrap the outermost pixels over the narrow seams.
            g.drawImage(atlas, 0, SCALE, SCALE, 17*SCALE, SCALE, SCALE, SCALE+1, 17*SCALE, null);
            g.drawImage(atlas, 11*SCALE, SCALE, 12*SCALE, 17*SCALE, 11*SCALE-1, SCALE, 11*SCALE, 17*SCALE, null);
            g.drawImage(atlas, SCALE, 0, 11*SCALE, SCALE, SCALE, SCALE, 11*SCALE, SCALE+1, null);
            g.drawImage(atlas, 11*SCALE, 0, 21*SCALE, SCALE, SCALE, 17*SCALE-1, 11*SCALE, 17*SCALE, null);
        } finally {
            g.dispose();
        }
        return atlas;
    }

    private static boolean hasFace(BufferedImage atlas, int u) {
        int scale = atlas.getWidth() / WIDTH;
        for (int v = scale; v < 17 * scale; v++) {
            for (int x = u * scale; x < (u + 10) * scale; x++) {
                if ((atlas.getRGB(x, v) >>> 24) != 0) return true;
            }
        }
        return false;
    }

    private static int intAt(byte[] bytes, int i) {
        return (bytes[i] & 255) << 24 | (bytes[i + 1] & 255) << 16
                | (bytes[i + 2] & 255) << 8 | bytes[i + 3] & 255;
    }

    private LocalCapeAtlas() {}
}
