package gg.gore.client.performance.resource;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Iterator;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** Narrow lossless PNG preparation experiment. Unsupported chunks/formats must use vanilla fallback. */
public final class PngArtifact {
    private static final long SIGNATURE = 0x89504e470d0a1a0aL;
    private static final int IHDR = 0x49484452, IDAT = 0x49444154, IEND = 0x49454e44;
    private static final int PLTE = 0x504c5445, TRNS = 0x74524e53;
    private PngArtifact() {}

    public static ResourcePreparation.Job job(String path, int maxSourceBytes, int maxPixels) {
        if (maxSourceBytes < 0 || maxPixels < 1) throw new IllegalArgumentException("invalid PNG limits");
        int outputLimit = Math.addExact(8, Math.multiplyExact(maxPixels, 4));
        // Conservative allowance for PNG stream cache, raster, row conversion and decoder scratch.
        // This tracks expected payload allocations, not total JVM heap or ImageIO internals.
        int scratch = Math.addExact(65536, Math.addExact(Math.multiplyExact(maxSourceBytes, 2), Math.multiplyExact(maxPixels, 32)));
        return new ResourcePreparation.Job(path, "png-argb32be-v1/java-imageio-" + System.getProperty("java.runtime.version") + "/" + maxSourceBytes + "/" + maxPixels,
            outputLimit, scratch, (source, max, cancellation) -> decode(source, maxSourceBytes, maxPixels, max, cancellation));
    }

    /** Independent GL texture candidate. The caller resolves blur/clamp using its legal vanilla metadata owner.
     * The flags precede the ARGB payload and are included in the cache format key. No live resource or GL calls.
     */
    public static ResourcePreparation.Job textureJob(String path, int maxSourceBytes, int maxPixels, boolean blur, boolean clamp) {
        ResourcePreparation.Job raw = job(path, maxSourceBytes, maxPixels);
        int flags = (blur ? 1 : 0) | (clamp ? 2 : 0);
        return new ResourcePreparation.Job(path, "gl-texture-flags-v1/" + flags + "/" + raw.format,
            Math.addExact(raw.outputLimit, 4), Math.addExact(raw.temporaryLimit, raw.outputLimit), (source, max, cancellation) -> {
                byte[] pixels = raw.decoder.decode(source, max - 4, cancellation);
                return ByteBuffer.allocate(pixels.length + 4).putInt(flags).put(pixels).array();
            });
    }

    private static byte[] decode(byte[] source, int sourceLimit, int pixelLimit, int outputLimit,
                                 ResourcePreparation.Cancellation cancellation) throws IOException {
        if (source.length > sourceLimit || source.length < 33) throw new IOException("PNG source length outside limit");
        ByteBuffer input = ByteBuffer.wrap(source);
        if (input.getLong() != SIGNATURE) throw new IOException("bad PNG signature");
        int width = 0, height = 0;
        boolean ended = false, data = false;
        CRC32 crc = new CRC32();
        while (input.remaining() >= 12 && !ended) {
            cancellation.check();
            int length = input.getInt();
            int typeOffset = input.position();
            int type = input.getInt();
            if (length < 0 || length > input.remaining() - 4) throw new IOException("bad PNG chunk length");
            int start = input.position();
            if (width == 0 && type != IHDR) throw new IOException("PNG header must be first");
            if (type == IHDR) {
                if (start != 16 || length != 13) throw new IOException("bad PNG header");
                width = input.getInt(); height = input.getInt();
                int depth = input.get() & 255, color = input.get() & 255;
                if (width < 1 || height < 1 || (long)width * height > pixelLimit || width > 16384 || height > 16384) throw new IOException("PNG dimension limit exceeded");
                if (depth != 8 || (color != 0 && color != 2 && color != 3 && color != 4 && color != 6) || input.get() != 0 || input.get() != 0 || input.get() != 0) throw new IOException("unsupported PNG format");
            } else if (type == IDAT) { data = true; }
            else if (type == IEND) { if (length != 0 || !data) throw new IOException("bad PNG end"); ended = true; }
            else if (type != PLTE && type != TRNS) throw new IOException("unsupported PNG metadata; vanilla fallback required");
            input.position(start + length);
            crc.reset(); crc.update(source, typeOffset, length + 4);
            if (input.getInt() != (int)crc.getValue()) throw new IOException("PNG CRC mismatch");
        }
        if (!ended || input.hasRemaining()) throw new IOException("incomplete PNG");
        int size = Math.addExact(8, Math.multiplyExact(Math.multiplyExact(width, height), 4));
        if (size > outputLimit) throw new IOException("PNG output limit exceeded");
        cancellation.check();
        try (MemoryCacheImageInputStream stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(source))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new IOException("PNG decoder unavailable");
            ImageReader reader = readers.next();
            try {
                reader.setInput(stream, true, true);
                BufferedImage image = reader.read(0);
                if (image.getWidth() != width || image.getHeight() != height) throw new IOException("PNG dimension mismatch");
                ByteBuffer output = ByteBuffer.allocate(size);
                output.putInt(width).putInt(height);
                int[] row = new int[width];
                for (int y = 0; y < height; y++) {
                    cancellation.check();
                    image.getRGB(0, y, width, 1, row, 0, width);
                    for (int pixel : row) output.putInt(pixel);
                }
                return output.array();
            } finally { reader.dispose(); }
        }
    }
}
