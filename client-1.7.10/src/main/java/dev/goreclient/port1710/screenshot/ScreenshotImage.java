package dev.goreclient.port1710.screenshot;

import java.awt.AWTError;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.image.BufferedImage;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Iterator;
import java.util.Objects;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStreamImpl;

/** Pins the exact vanilla PNG and its pixels; neither capture nor validation touches the clipboard. */
final class ScreenshotImage {
    private static final int MAX_DIMENSION = 4096;
    private static final int MAX_PIXELS = 8 * 1024 * 1024;
    private static final int MAX_FILE_BYTES = 26 * 1024 * 1024;
    private static final byte[] PNG = {(byte) 137, 80, 78, 71, 13, 10, 26, 10};
    private static final int IHDR = 0x49484452, IDAT = 0x49444154, IEND = 0x49454e44;

    static final class Receipt {
        private final Path path, game;
        private final ScreenshotFolder folder;
        private final BasicFileAttributes stamp;
        private final int width, height;
        private final byte[] png, pixels;

        private Receipt(Path path, Path game, ScreenshotFolder folder, BasicFileAttributes stamp,
                        int width, int height, byte[] png, byte[] pixels) {
            this.path = path;
            this.game = game;
            this.folder = folder;
            this.stamp = stamp;
            this.width = width;
            this.height = height;
            this.png = png;
            this.pixels = pixels;
        }
    }

    private ScreenshotImage() {}

    static Receipt capture(File game, File saved, BufferedImage original) throws IOException {
        return capture(game, saved, original, null);
    }

    static Receipt capture(File game, File saved, BufferedImage original, ScreenshotFolder folder) throws IOException {
        int width = original.getWidth(), height = original.getHeight();
        if (!dimensions(width, height)) throw invalid();
        Path logical = folder == null
                ? game.toPath().toAbsolutePath().normalize().resolve("screenshots").resolve(saved.getName())
                : folder.checkedFile(saved.getName());
        if (!logical.equals(saved.toPath().toAbsolutePath().normalize())) throw invalid();
        Path file = folder == null ? checkedFile(game, saved.getName()) : logical;
        BasicFileAttributes stamp = attributes(file);
        MessageDigest pngHash = sha256();
        byte[] header = new byte[33];
        try (InputStream in = open(file)) {
            readExactly(in, header, header.length);
            if (!headerMatches(header, width, height)) throw invalid();
            pngHash.update(header);
            byte[] block = new byte[32 * 1024];
            for (long left = stamp.size() - header.length; left > 0;) {
                int amount = (int) Math.min(block.length, left);
                readExactly(in, block, amount);
                pngHash.update(block, 0, amount);
                left -= amount;
            }
            if (in.read() != -1) throw invalid();
        }
        recheck(game, folder, file, stamp);
        return new Receipt(file, game.toPath().toRealPath(), folder, stamp, width, height, pngHash.digest(), pixelHash(original));
    }

    static BufferedImage load(File game, Receipt receipt) throws IOException {
        if (!game.toPath().toRealPath().equals(receipt.game)) throw invalid();
        recheck(game, receipt.folder, receipt.path, receipt.stamp);
        // Immutable, size-bounded input. Authenticate before interpreting anything after the header.
        byte[] bytes = new byte[(int) receipt.stamp.size()];
        try (InputStream in = open(receipt.path)) {
            readExactly(in, bytes, bytes.length);
            if (in.read() != -1) throw invalid();
        }
        recheck(game, receipt.folder, receipt.path, receipt.stamp);
        if (!MessageDigest.isEqual(receipt.png, sha256().digest(bytes))
                || !pngEnvelope(bytes, receipt.width, receipt.height)) throw invalid();

        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("png");
        if (!readers.hasNext()) throw invalid();
        ImageReader reader = readers.next();
        try (ArrayImageInput in = new ArrayImageInput(bytes)) {
            reader.setInput(in, true, true);
            if (reader.getWidth(0) != receipt.width || reader.getHeight(0) != receipt.height) throw invalid();
            BufferedImage image = reader.read(0);
            if (image == null || image.getWidth() != receipt.width || image.getHeight() != receipt.height
                    || !MessageDigest.isEqual(receipt.pixels, pixelHash(image))) throw invalid();
            return image;
        } finally {
            reader.dispose();
        }
    }

    static String copyToClipboard(File game, Receipt receipt) {
        final boolean headless;
        try {
            headless = GraphicsEnvironment.isHeadless();
            if (headless && !System.getProperty("os.name", "").startsWith("Windows"))
                return "No desktop clipboard is available.";
        } catch (RuntimeException | AWTError error) {
            return "No desktop clipboard is available.";
        }
        final BufferedImage image;
        try {
            image = load(game, receipt);
        } catch (IOException | RuntimeException error) {
            return "Couldn't copy the screenshot. The original file is missing, changed, or unreadable.";
        }
        try {
            if (headless) {
                if (!new WindowsScreenshotClipboard().write(image))
                    return "Couldn't access the clipboard. Try clicking Copy screenshot again.";
            } else {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(transfer(image), null);
            }
            return "Screenshot copied to the clipboard.";
        } catch (ClassNotFoundException unavailable) {
            return "No desktop clipboard is available.";
        } catch (ReflectiveOperationException | LinkageError | RuntimeException | AWTError error) {
            return "Couldn't access the clipboard. Try clicking Copy screenshot again.";
        }
    }

    static Transferable transfer(BufferedImage image) {
        return new Transferable() {
            @Override public DataFlavor[] getTransferDataFlavors() {
                return new DataFlavor[]{DataFlavor.imageFlavor};
            }
            @Override public boolean isDataFlavorSupported(DataFlavor flavor) {
                return DataFlavor.imageFlavor.equals(flavor);
            }
            @Override public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
                if (!isDataFlavorSupported(flavor)) throw new UnsupportedFlavorException(flavor);
                return image;
            }
        };
    }

    private static Path checkedFile(File game, String name) throws IOException {
        if (name.length() > 128 || !name.endsWith(".png") || name.indexOf('/') >= 0
                || name.indexOf('\\') >= 0 || name.indexOf(':') >= 0) throw invalid();
        Path dir = game.toPath().toAbsolutePath().normalize().toRealPath().resolve("screenshots");
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS) || !dir.toRealPath().equals(dir)) throw invalid();
        Path file = dir.resolve(name);
        if (!file.toRealPath().equals(file)) throw invalid();
        return file;
    }

    private static BasicFileAttributes attributes(Path file) throws IOException {
        BasicFileAttributes value = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!value.isRegularFile() || value.size() < 57 || value.size() > MAX_FILE_BYTES) throw invalid();
        return value;
    }

    private static void recheck(File game, ScreenshotFolder folder, Path file, BasicFileAttributes expected) throws IOException {
        String name = file.getFileName().toString();
        if (!file.equals(folder == null ? checkedFile(game, name) : folder.checkedFile(name))) throw invalid();
        BasicFileAttributes seen = attributes(file);
        if (seen.size() != expected.size() || !seen.lastModifiedTime().equals(expected.lastModifiedTime())
                || !seen.creationTime().equals(expected.creationTime()) || !Objects.equals(seen.fileKey(), expected.fileKey()))
            throw invalid();
    }

    private static InputStream open(Path file) throws IOException {
        return Files.newInputStream(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
    }

    private static void readExactly(InputStream in, byte[] buffer, int length) throws IOException {
        for (int offset = 0; offset < length;) {
            int count = in.read(buffer, offset, length - offset);
            if (count <= 0) throw new EOFException("Incomplete screenshot");
            offset += count;
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }

    private static byte[] pixelHash(BufferedImage image) {
        MessageDigest digest = sha256();
        int width = image.getWidth();
        int[] pixels = new int[width];
        byte[] row = new byte[width * 4];
        for (int y = 0; y < image.getHeight(); y++) {
            image.getRGB(0, y, width, 1, pixels, 0, width);
            for (int x = 0, at = 0; x < width; x++) {
                int p = pixels[x];
                row[at++] = (byte) (p >>> 24);
                row[at++] = (byte) (p >>> 16);
                row[at++] = (byte) (p >>> 8);
                row[at++] = (byte) p;
            }
            digest.update(row);
        }
        return digest.digest();
    }

    static boolean dimensions(int w, int h) {
        return w >= 1 && h >= 1 && w <= MAX_DIMENSION && h <= MAX_DIMENSION && (long) w * h <= MAX_PIXELS;
    }

    private static int u32(byte[] bytes, int p) {
        return (bytes[p] & 255) << 24 | (bytes[p+1] & 255) << 16 | (bytes[p+2] & 255) << 8 | bytes[p+3] & 255;
    }

    private static boolean headerMatches(byte[] bytes, int w, int h) {
        if (bytes.length < 33 || !dimensions(w, h)) return false;
        for (int i = 0; i < PNG.length; i++) if (PNG[i] != bytes[i]) return false;
        // Vanilla writes non-interlaced, eight-bit RGB with no metadata.
        return u32(bytes, 8) == 13 && u32(bytes, 12) == IHDR && u32(bytes, 16) == w && u32(bytes, 20) == h
                && bytes[24] == 8 && bytes[25] == 2 && bytes[26] == 0 && bytes[27] == 0 && bytes[28] == 0;
    }

    static boolean pngEnvelope(byte[] bytes, int w, int h) {
        if (bytes.length > MAX_FILE_BYTES || !headerMatches(bytes, w, h)) return false;
        int at = 33;
        boolean data = false;
        for (int chunks = 0; chunks < 4096 && at <= bytes.length - 12; chunks++) {
            int size = u32(bytes, at), kind = u32(bytes, at + 4);
            if (size < 0 || size > bytes.length - at - 12) return false;
            if (kind == IEND) return data && size == 0 && at == bytes.length - 12;
            if (kind != IDAT) return false;
            data |= size > 0;
            at += 12 + size;
        }
        return false;
    }

    private static IOException invalid() {
        return new IOException("Screenshot no longer matches its local capture");
    }

    // Seekable ImageIO input with no file-cache side effects or second entire PNG byte buffer.
    private static final class ArrayImageInput extends ImageInputStreamImpl {
        private final byte[] bytes;

        ArrayImageInput(byte[] bytes) { this.bytes = bytes; }

        @Override public int read() throws IOException {
            checkClosed();
            bitOffset = 0;
            return streamPos < bytes.length ? bytes[(int) streamPos++] & 255 : -1;
        }

        @Override public int read(byte[] out, int at, int count) throws IOException {
            checkClosed();
            bitOffset = 0;
            if (out == null || at < 0 || count < 0 || at > out.length - count) throw new IndexOutOfBoundsException();
            if (count == 0) return 0;
            if (streamPos >= bytes.length) return -1;
            count = Math.min(count, bytes.length - (int) streamPos);
            System.arraycopy(bytes, (int) streamPos, out, at, count);
            streamPos += count;
            return count;
        }

        @Override public long length() { return bytes.length; }
    }
}
