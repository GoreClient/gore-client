package dev.goreclient.port1710.studio;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.regex.Pattern;

/** The only persisted value is a local wardrobe token. No account or network state. */
final class CapePreferences {
    private static final Pattern KEY = Pattern.compile("[a-z][a-z0-9_-]{0,23}");

    static String read(Path file) {
        try {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return "";
            try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                byte[] bytes = new byte[33];
                int n = 0;
                while (n < bytes.length) {
                    int count = in.read(bytes, n, bytes.length - n);
                    if (count <= 0) break;
                    n += count;
                }
                if (n == bytes.length) return "";
                if (n > 0 && bytes[n - 1] == '\n') {
                    n--;
                    if (n > 0 && bytes[n - 1] == '\r') n--;
                }
                String key = new String(bytes, 0, n, StandardCharsets.US_ASCII);
                return KEY.matcher(key).matches() ? key : "";
            }
        } catch (IOException | SecurityException ignored) {
            return "";
        }
    }

    static void write(Path file, String key) throws IOException {
        if (key == null || !KEY.matcher(key).matches()) throw new IllegalArgumentException("Invalid cape key");
        Files.createDirectories(file.getParent());
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)
                && !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Cape preference is not a regular file");
        }
        Path tmp = Files.createTempFile(file.getParent(), ".gore-cape-", ".tmp");
        try {
            Files.write(tmp, (key + '\n').getBytes(StandardCharsets.US_ASCII));
            try {
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private CapePreferences() {}
}
