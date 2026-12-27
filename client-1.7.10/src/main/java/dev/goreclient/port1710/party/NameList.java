package dev.goreclient.port1710.party;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A short saved list of "key name" lines in the config folder. Read once, on first use. */
final class NameList {
    private final Path file;
    private final int limit;
    private Map<String, String> rows;

    NameList(String name, int limit) { file = dev.goreclient.port1710.guard.PortFolders.config(name); this.limit = limit; }

    private Map<String, String> rows() {
        if (rows != null) return rows;
        Map<String, String> out = new LinkedHashMap<>();
        try {
            if (Files.isRegularFile(file) && Files.size(file) <= 8192)
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    String[] f = line.split(" ");
                    if (f.length == 2 && f[0].matches("[0-9a-z_]{1,32}") && f[1].matches("[A-Za-z0-9_]{1,16}") && out.size() < limit) out.put(f[0], f[1]);
                }
        } catch (IOException | RuntimeException unreadable) { System.err.println("Gore: could not read " + file.getFileName()); }
        return rows = out;
    }
    boolean has(String key) { return rows().containsKey(key); }
    boolean isEmpty() { return rows().isEmpty(); }
    /** A copy: the network threads may keep it. */
    Collection<String> keys() { return Collections.unmodifiableList(new ArrayList<>(rows().keySet())); }
    List<Map.Entry<String, String>> entries() { return new ArrayList<>(new LinkedHashMap<>(rows()).entrySet()); }

    boolean add(String key, String name) {
        Map<String, String> next = new LinkedHashMap<>(rows());
        if (!next.containsKey(key) && next.size() >= limit) return false;
        next.put(key, name);
        return save(next);
    }
    boolean remove(String key) {
        Map<String, String> next = new LinkedHashMap<>(rows());
        return next.remove(key) != null && save(next);
    }
    private boolean save(Map<String, String> next) {
        List<String> lines = new ArrayList<>();
        for (Map.Entry<String, String> e : next.entrySet()) lines.add(e.getKey() + " " + e.getValue());
        try {
            Files.createDirectories(file.getParent());
            Path temp = Files.createTempFile(file.getParent(), ".gore-names-", ".tmp");
            try {
                Files.write(temp, lines, StandardCharsets.UTF_8);
                try { Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
                catch (AtomicMoveNotSupportedException plain) { Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING); }
            } finally { Files.deleteIfExists(temp); }
            rows = next;
            return true;
        } catch (IOException failure) { return false; }
    }
}
