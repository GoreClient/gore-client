package gg.gore.client.performance.resource;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.DirectoryStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Optional disk-only cache. Use a dedicated private directory and one owner per directory. */
public final class ArtifactCache {
    private static final int MAGIC = 0x57524331; // WRC1
    private static final int HEADER = 4 + 4 + 32 + 64;
    private final Path directory;
    private final long maxBytes;
    private final int maxEntries;
    private long hits, misses, corruptions;

    public ArtifactCache(Path directory, long maxBytes, int maxEntries) throws IOException {
        if (maxBytes < 0 || maxEntries < 0) throw new IllegalArgumentException("negative cache cap");
        this.directory = directory; this.maxBytes = maxBytes; this.maxEntries = maxEntries;
        Files.createDirectories(directory);
        // A previous interrupted process may have left owned staging files behind.
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory, "wrc-*.tmp")) {
            for (Path path : stream) Files.deleteIfExists(path);
        }
        trim(0, 0);
    }

    private Path path(String key) {
        if (!key.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("invalid artifact key");
        return directory.resolve(key + ".wrc");
    }

    public synchronized byte[] get(String key, int maxArtifactBytes) {
        Path file = path(key);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) { misses++; return null; }
        try (DataInputStream input = new DataInputStream(Files.newInputStream(file))) {
            if (input.readInt() != MAGIC) throw new IOException("bad cache magic");
            int length = input.readInt();
            if (length < 0 || length > maxArtifactBytes || HEADER + (long)length != Files.size(file)) throw new IOException("bad cache length");
            byte[] savedKey = new byte[64]; input.readFully(savedKey);
            if (!Arrays.equals(savedKey, key.getBytes(java.nio.charset.StandardCharsets.US_ASCII))) throw new IOException("bad cache key");
            byte[] expected = new byte[32]; input.readFully(expected);
            byte[] bytes = new byte[length]; input.readFully(bytes);
            if (!Arrays.equals(expected, ResourcePreparation.hash().digest(bytes))) throw new IOException("bad cache checksum");
            try { Files.setLastModifiedTime(file, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis())); } catch (IOException ignored) { }
            hits++;
            return bytes;
        } catch (IOException failure) {
            corruptions++; misses++;
            try { Files.deleteIfExists(file); } catch (IOException ignored) { }
            return null;
        }
    }

    public synchronized void put(String key, byte[] bytes) {
        Path destination = path(key);
        long weight = HEADER + (long)bytes.length;
        if (weight > maxBytes || maxEntries == 0) return;
        Path temp = null;
        try {
            // Include the staging file in the byte/entry limit even before the atomic rename.
            Files.deleteIfExists(destination);
            trim(weight, 1);
            temp = Files.createTempFile(directory, "wrc-", ".tmp");
            try (DataOutputStream output = new DataOutputStream(Files.newOutputStream(temp))) {
                output.writeInt(MAGIC); output.writeInt(bytes.length);
                output.write(key.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                output.write(ResourcePreparation.hash().digest(bytes)); output.write(bytes);
            }
            Files.move(temp, destination, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException ignored) {
            // A cache is never the source of truth. Unsupported atomic moves disable this write.
        } finally { if (temp != null) try { Files.deleteIfExists(temp); } catch (IOException ignored) { } }
    }

    private void trim(long incoming, int incomingEntries) throws IOException {
        List<Path> files = files();
        // Read timestamps once; ordering ties are deterministic.
        final java.util.Map<Path, Long> times = new java.util.HashMap<>();
        long total = 0;
        for (Path file : files) { total = Math.addExact(total, Files.size(file)); times.put(file, Files.getLastModifiedTime(file).toMillis()); }
        files.sort(Comparator.comparingLong((Path p) -> times.get(p)).thenComparing(Path::toString));
        int count = files.size();
        for (Path file : files) {
            if (total <= maxBytes - incoming && count <= maxEntries - incomingEntries) break;
            long size = Files.size(file);
            Files.delete(file); total -= size; count--;
        }
    }

    private List<Path> files() throws IOException {
        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory, "*.wrc")) {
            for (Path file : stream) if (file.getFileName().toString().matches("[0-9a-f]{64}\\.wrc") && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) files.add(file);
        }
        return files;
    }
    public synchronized long diskBytes() throws IOException { long size = 0; for (Path file : files()) size += Files.size(file); return size; }
    public synchronized int entries() throws IOException { return files().size(); }
    public synchronized long hits() { return hits; }
    public synchronized long misses() { return misses; }
    public synchronized long corruptions() { return corruptions; }
}
