package dev.goreclient.port1710.clips;

import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** The clips folder: clips, recordings and projects, your own folders, favorites and the bin. */
public final class Library {
    public static final int CLIP = 0, RECORDING = 1, PROJECT = 2;
    private static final String NOTES = "library.json", BIN = "bin", RECORDINGS = "recordings", PROJECTS = "projects", VIDEOS = "videos";
    private static final String BROKEN = ".part";

    public static final class Item {
        public Path path;
        /** Its place in the clips folder. */
        public String name;
        public int kind;
        /** Your own folder, or empty. */
        public String folder = "";
        public long made, size;
        public double ticks;
        public String title, place = "";
        public byte[] picture = {};
        public boolean modern, favorite, binned, damaged;
        public ClipFile clip;
        /** Projects that use it. */
        public int used;
    }
    /** What the folder itself cannot say. */
    private static final class Notes {
        LinkedHashSet<String> favorites = new LinkedHashSet<>();
        /** Where something in the bin came from. */
        LinkedHashMap<String, String> bin = new LinkedHashMap<>();
        String last = "", ffmpeg = "", videos = "";
        Map<String, String> video = new HashMap<>();
    }
    private static Notes notes;
    private static Path notesOf;

    /** Clips that turned out to be damaged when they were opened. Only the head of a file is read for the list. */
    private static final java.util.Set<Path> broken = java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    public static void broken(Path clip) { broken.add(clip); }
    /** Opens a folder, or the folder of a file with the file marked in it. Beside the game, which must not wait for it. */
    public static void show(Path path, Runnable failed) {
        Thread t = new Thread(() -> {
            try {
                boolean file = Files.isRegularFile(path);
                Path folder = file ? path.getParent() : path;
                if (!Files.isDirectory(folder)) throw new IOException("gone: " + folder);
                // The quotes are ours: a comma in the name would otherwise end it for Explorer.
                if (System.getProperty("os.name", "").startsWith("Windows")) new ProcessBuilder(file ? new String[]{"explorer.exe", "/select,", '"' + path.toAbsolutePath().toString() + '"'} : new String[]{"explorer.exe", '"' + folder.toAbsolutePath().toString() + '"'}).start();
                else java.awt.Desktop.getDesktop().open(folder.toFile());
            } catch (IOException | RuntimeException | LinkageError no) {
                System.err.println("[Gore] folder: " + no);
                net.minecraft.client.Minecraft.getInstance().executeTask(failed);
            }
        }, "Gore folder");
        t.setDaemon(true);
        t.start();
    }
    private Library() {}
    public static Path projects(Path root) { return root.resolve(PROJECTS); }

    private static synchronized Notes notes(Path root) {
        if (notes != null && root.equals(notesOf)) return notes;
        Notes n = null;
        try { n = new com.google.gson.Gson().fromJson(new String(Files.readAllBytes(root.resolve(NOTES)), StandardCharsets.UTF_8), Notes.class); }
        catch (IOException | RuntimeException none) { /* the first time */ }
        if (n == null) n = new Notes();
        if (n.favorites == null) n.favorites = new LinkedHashSet<>();
        if (n.bin == null) n.bin = new LinkedHashMap<>();
        if (n.video == null) n.video = new HashMap<>();
        if (n.last == null) n.last = "";
        if (n.ffmpeg == null) n.ffmpeg = "";
        if (n.videos == null) n.videos = "";
        notes = n; notesOf = root;
        return n;
    }
    private static synchronized void keep(Path root) {
        try {
            Files.createDirectories(root);
            Path part = root.resolve(NOTES + ".new");
            Files.write(part, new GsonBuilder().setPrettyPrinting().create().toJson(notes(root)).getBytes(StandardCharsets.UTF_8));
            Files.move(part, root.resolve(NOTES), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException full) { System.err.println("[Gore] clip notes: " + full); }
    }
    public static String last(Path root) { return notes(root).last; }
    public static synchronized void last(Path root, String project) { if (!notes(root).last.equals(project)) { notes(root).last = project; keep(root); } }
    public static String ffmpeg(Path root) { return notes(root).ffmpeg; }
    public static synchronized void ffmpeg(Path root, String where) { notes(root).ffmpeg = where; keep(root); }
    /** Where videos are saved, when you have chosen a folder yourself. */
    public static String videos(Path root) { return notes(root).videos; }
    public static synchronized void videos(Path root, String where) { notes(root).videos = where; keep(root); }
    /** How the last video was made, so the next one starts there. */
    public static Map<String, String> video(Path root) { return new HashMap<>(notes(root).video); }
    public static synchronized void video(Path root, Map<String, String> how) { notes(root).video = new HashMap<>(how); keep(root); }

    // ---- looking

    private static boolean clip(String name) { return name.endsWith(ClipFile.END); }
    private static String bare(String name) { return name.replace(ClipFile.END, "").replace(Project.END, ""); }

    /** Everything, newest first. Not on the game's thread. */
    public static List<Item> all(Path root) throws IOException {
        List<Item> out = new ArrayList<>();
        if (!Files.isDirectory(root)) return out;
        List<Path> files;
        try (Stream<Path> walk = Files.walk(root, 3)) { files = walk.filter(Files::isRegularFile).collect(Collectors.toList()); }
        Map<String, Integer> used = new HashMap<>();
        List<Item> projects = new ArrayList<>();
        for (Path path : files) {
            Item item = new Item();
            item.path = path;
            item.name = Film.name(root, path);
            if (item.name.startsWith(VIDEOS + "/")) continue;
            String file = path.getFileName().toString();
            boolean part = file.endsWith(ClipFile.END + BROKEN);
            if (!clip(file) && !file.endsWith(Project.END) && !part) continue;
            item.binned = item.name.startsWith(BIN + "/");
            item.favorite = notes(root).favorites.contains(item.name);
            String from = item.binned ? notes(root).bin.getOrDefault(item.name, file) : item.name;
            int slash = from.lastIndexOf('/');
            String folder = slash < 0 ? "" : from.substring(0, slash);
            BasicFileAttributes about = Files.readAttributes(path, BasicFileAttributes.class);
            item.size = about.size();
            item.made = about.lastModifiedTime().toMillis();
            item.kind = file.endsWith(Project.END) ? PROJECT : folder.equals(RECORDINGS) ? RECORDING : CLIP;
            if (!folder.equals(RECORDINGS) && !folder.equals(PROJECTS) && !folder.equals(BIN)) item.folder = folder;
            item.title = bare(file);
            // Written half an hour ago or never finished: the game went away in between.
            if (part || file.equals("unfinished" + ClipFile.END)) {
                if (System.currentTimeMillis() - item.made < 180_000) continue;
                item.damaged = true; item.title = "Not finished"; item.kind = RECORDING;
                out.add(item);
                continue;
            }
            try {
                if (item.kind == PROJECT) {
                    Project p = Project.read(path);
                    item.ticks = p.length();
                    if (!item.binned) for (String name : Film.names(p)) used.merge(name, 1, Integer::sum);
                    item.place = p.parts.size() + (p.parts.size() == 1 ? " clip" : " clips");
                    item.modern = Moment.MODERN;
                    for (String name : Film.names(p)) { Path first = Film.path(root, name); if (Files.exists(first)) try { ClipFile c = ClipFile.head(first); item.picture = c.picture; item.modern = c.modern; break; } catch (IOException broken) { /* the next one */ } }
                    projects.add(item);
                } else {
                    ClipFile c = item.clip = ClipFile.head(path);
                    item.ticks = c.ticks; item.made = c.made; item.place = c.place; item.picture = c.picture; item.modern = c.modern;
                    if (c.name() != null) item.title = c.name(); else item.title = c.place;
                }
                if (broken.contains(path)) item.damaged = true;
            } catch (IOException | RuntimeException broken) { item.damaged = true; item.place = broken.getMessage() == null ? "Damaged" : broken.getMessage(); }
            out.add(item);
        }
        for (Item item : out) item.used = used.getOrDefault(item.name, 0);
        out.sort((a, b) -> Long.compare(b.made, a.made));
        return out;
    }
    public static List<String> folders(Path root) {
        List<String> out = new ArrayList<>();
        if (Files.isDirectory(root)) try (Stream<Path> files = Files.list(root)) {
            files.filter(Files::isDirectory).map(p -> p.getFileName().toString())
                .filter(n -> !n.equals(BIN) && !n.equals(RECORDINGS) && !n.equals(PROJECTS) && !n.equals(VIDEOS)).sorted(String.CASE_INSENSITIVE_ORDER).forEach(out::add);
        } catch (IOException gone) { /* none then */ }
        return out;
    }

    // ---- changing

    public static synchronized void favorite(Path root, Item item, boolean on) {
        if (on) notes(root).favorites.add(item.name); else notes(root).favorites.remove(item.name);
        item.favorite = on;
        keep(root);
    }
    /** Another name or place. Projects that use the clip go on finding it. */
    public static synchronized Path move(Path root, Item item, Path to) throws IOException {
        Files.createDirectories(to.getParent());
        Files.move(item.path, to);
        String old = item.name, now = Film.name(root, to);
        Notes n = notes(root);
        if (n.favorites.remove(old)) n.favorites.add(now);
        if (n.last.equals(old)) n.last = now;
        keep(root);
        if (item.kind != PROJECT) for (Path p : projectFiles(root)) try {
            Project project = Project.read(p);
            boolean changed = false;
            for (Project.Part part : project.parts) if (part.file.equals(old)) { part.file = now; changed = true; }
            if (changed) project.write(p);
        } catch (IOException broken) { System.err.println("[Gore] " + p.getFileName() + ": " + broken.getMessage()); }
        return to;
    }
    private static List<Path> projectFiles(Path root) {
        List<Path> out = new ArrayList<>();
        if (Files.isDirectory(root)) try (Stream<Path> walk = Files.walk(root, 3)) { walk.filter(p -> p.getFileName().toString().endsWith(Project.END)).forEach(out::add); } catch (IOException gone) { /* none */ }
        return out;
    }
    public static Path rename(Path root, Item item, String title) throws IOException {
        String file = item.path.getFileName().toString(), end = file.endsWith(Project.END) ? Project.END : ClipFile.END;
        // Without a name it is called after its time again.
        if (title.isEmpty()) title = new java.text.SimpleDateFormat("yyyy-MM-dd_HH.mm.ss").format(new java.util.Date(item.made));
        if (title.equals(bare(file))) return item.path;
        // Windows takes a name for the same one when only capitals change.
        return move(root, item, title.equalsIgnoreCase(bare(file)) ? item.path.resolveSibling(title + end) : ClipFile.free(item.path.getParent(), title, end));
    }
    /** Into one of your folders, or out of them with an empty name. */
    public static Path file(Path root, Item item, String folder) throws IOException {
        String file = item.path.getFileName().toString(), end = item.kind == PROJECT ? Project.END : ClipFile.END;
        Path to = !folder.isEmpty() ? root.resolve(folder) : item.kind == PROJECT ? projects(root) : root;
        if (to.equals(item.path.getParent())) return item.path;
        return move(root, item, ClipFile.free(to, bare(file), end));
    }
    public static synchronized void bin(Path root, Item item) throws IOException {
        String from = item.name;
        boolean loved = item.favorite;
        Path bin = root.resolve(BIN);
        Files.createDirectories(bin);
        String file = item.path.getFileName().toString(), end = item.kind == PROJECT ? Project.END : ClipFile.END;
        Path to = ClipFile.free(bin, bare(file.replace(BROKEN, "")), end);
        Files.move(item.path, to);
        // The bin counts its days from now.
        Files.setLastModifiedTime(to, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()));
        notes(root).bin.put(Film.name(root, to), from);
        if (loved) notes(root).favorites.remove(from);
        keep(root);
    }
    public static synchronized void restore(Path root, Item item) throws IOException {
        String from = notes(root).bin.getOrDefault(item.name, item.path.getFileName().toString());
        Path to = root.resolve(from);
        String file = to.getFileName().toString(), end = file.endsWith(Project.END) ? Project.END : ClipFile.END;
        Files.createDirectories(to.getParent());
        Files.move(item.path, Files.exists(to) ? ClipFile.free(to.getParent(), bare(file), end) : to);
        notes(root).bin.remove(item.name);
        keep(root);
    }
    public static synchronized void delete(Path root, Item item) throws IOException {
        Files.deleteIfExists(item.path);
        notes(root).bin.remove(item.name); notes(root).favorites.remove(item.name);
        keep(root);
    }

    /** What can still be read of a clip that was cut short. Returns the new file. */
    public static ClipFile repair(Path root, Item item) throws IOException {
        List<Rec> records = new ArrayList<>();
        ClipFile head = ClipFile.salvage(item.path, records);
        int last = 0;
        for (Rec rec : records) if (rec.type == Rec.SELF) last = Math.max(last, rec.tick);
        boolean starts = false;
        for (Rec rec : records) if (rec.type == Rec.PACKET && rec.tick == 0 && rec.data().length > 0 && rec.data()[0] == 1) { starts = true; break; }
        if (!starts || last < 10) throw new IOException("Too little of this clip is left.");
        final int end = last;
        records.removeIf(r -> r.tick > end);
        Path folder = item.kind == CLIP ? item.path.getParent() : root.resolve(RECORDINGS);
        String name = new java.text.SimpleDateFormat("yyyy-MM-dd_HH.mm.ss").format(new java.util.Date(item.made));
        ClipFile whole = new ClipFile(ClipFile.free(folder, name + " repaired", ClipFile.END), head.modern, item.made, end, head.place, head.picture);
        whole.write(records);
        bin(root, item);
        return whole;
    }

    /** Keeps the folder under a size, in GB. The bin goes first, then the oldest clips go that are no favorites and in no project. */
    public static synchronized void limit(Path root, int most) {
        try {
            long week = System.currentTimeMillis() - 30L * 86_400_000;
            List<Item> all = all(root);
            java.util.Collections.reverse(all);
            long size = 0;
            for (Item item : all) size += item.size;
            for (int round = 0; round < 2; round++) for (Item item : all) {
                boolean old = item.binned && Files.exists(item.path) && Files.getLastModifiedTime(item.path).toMillis() < week, full = most > 0 && size > (long) most << 30;
                if (round == 0 ? !old && !(full && item.binned) : !full || item.binned || item.favorite || item.used > 0 || item.kind == PROJECT) continue;
                // The newest one was made just now.
                if (round == 1 && item == all.get(all.size() - 1)) continue;
                delete(root, item);
                size -= item.size;
            }
        } catch (IOException | RuntimeException odd) { System.err.println("[Gore] clips folder: " + odd); }
    }
    public static long size(List<Item> items) { long n = 0; for (Item i : items) n += i.size; return n; }
}
