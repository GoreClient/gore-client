package dev.goreclient.port1710.clips;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;

/**
 * Keeps the last moments of the fight while you play. What the server sends and what you did is written down, not pictures,
 * so it costs next to nothing, and a clip can be drawn again later as smooth and as large as you like.
 * Off until the player turns it on. Nothing here ever leaves this PC.
 */
public final class Clips {
    private static final ConcurrentLinkedQueue<Object> queue = new ConcurrentLinkedQueue<>();
    private static volatile boolean on;
    private static volatile int tick = 1;
    private static volatile Object line;
    private static volatile int keep = 1200;
    private static volatile boolean chat;
    /** The tick a recording was started at, or 0. */
    private static volatile int since;
    private static volatile boolean ready;
    private static Thread worker;
    private static Tape tape;   // only the worker

    private static final Rec.Out views = new Rec.Out();
    private static long viewed;
    private static float lastYaw, lastPitch, skipped = -1, skippedYaw, skippedPitch, skippedZoom;
    private static final Map<String, String> shown = new HashMap<>();

    private Clips() {}

    // ---- what the game tells us

    public static boolean on() { return on; }
    public static boolean recording() { return since != 0; }
    public static int recordedTicks() { return since == 0 ? 0 : tick - since; }
    /** False when Clips was turned on in the middle of a server: what is already there was never written down. */
    public static boolean ready() { return ready; }

    /** Once a tick, before {@link #self}. */
    static void set(boolean wanted, int ticks, boolean withChat) {
        keep = ticks;
        chat = withChat;
        over = wanted && dev.goreclient.port1710.studio.StudioConfig.Mod.CLIPS.get(7) == 1;
        if (wanted == on) return;
        on = wanted;
        if (wanted && worker == null) {
            worker = new Thread(Clips::run, "Gore clips");
            worker.setDaemon(true);
            worker.setPriority(Thread.MIN_PRIORITY);
            worker.start();
            Runtime.getRuntime().addShutdownHook(new Thread(Clips::quit, "Gore clips end"));
        }
        if (!wanted) { over = false; finish(); goesOn = false; synchronized (series) { series.clear(); } reset(null); }
    }

    /** What came in and was not used by the game yet. */
    private static final ConcurrentLinkedQueue<Object> arrived = new ConcurrentLinkedQueue<>();
    /** At the start of a picture, just before the game takes in what arrived: that moment counts. 1.7.10 does it in the next tick. */
    public static void frame() {
        Object next;
        while ((next = arrived.poll()) != null) queue.add(next instanceof byte[] ? new Rec(Rec.PACKET, tick, Moment.MODERN ? within() : 250, (byte[]) next) : next);
    }

    private static synchronized void reset(Object connection) {
        finish();
        line = connection;
        ready = false;
        arrived.add((Runnable) () -> { tape = connection == null ? null : new Tape(Moment.MODERN); });
    }

    /** One packet as it came in, its number first. Any thread. */
    public static void packet(Object connection, byte[] data) {
        if (!on || data.length == 0) return;
        if (connection != line) reset(connection);
        int id = data[0] & 255;
        if (!wanted(id)) return;
        if (id == 1) ready = true;
        arrived.add(data);
    }

    /** Sounds are written down as they are heard, windows and statistics say nothing about a fight. */
    public static boolean wanted(int id) {
        switch (id) {
            case 0x00: case 0x29: case 0x2D: case 0x2E: case 0x2F: case 0x30: case 0x31: case 0x32:
            case 0x36: case 0x37: case 0x3A: case 0x3F: case 0x40: case 0x42: case 0x46: case 0x48: return false;
            case 0x02: return chat;
            default: return true;
        }
    }

    static void self(byte[] state) {
        if (views.size() > 0) { queue.add(new Rec(Rec.VIEW, tick, views.done())); views.clear(); }
        int next = tick + 1;
        tick = next;
        queue.add(new Rec(Rec.SELF, next, state));
        if (since != 0 && next - since >= Tape.LONGEST) Moment.tooLong();
    }
    static void slot(byte[] item) { add(Rec.SLOT, item); }
    static void add(byte type, byte[] data) { queue.add(new Rec(type, tick, type == Rec.SOUND || type == Rec.CRIT ? within() : 0, data)); }
    /** When the tick of the picture on screen began. Hits and sounds come between ticks, and a clip shows them just then. */
    private static volatile long began;
    private static int within() { return (int) Math.max(0, Math.min(250, (System.nanoTime() - began) / 200_000)); }

    /** Where you looked in one picture. The mouse moves between ticks, and a smooth video needs that. */
    public static void view(float part, float yaw, float pitch, float zoom) {
        if (!on) return;
        long now = System.nanoTime();
        began = now - (long) (part * 50_000_000);
        // Every 3.5 ms is enough, except right after a stutter, when the aim jumps.
        if (views.size() > 16384 || now - viewed < 3_500_000L && Math.abs(yaw - lastYaw) + Math.abs(pitch - lastPitch) < .25F) {
            skipped = part; skippedZoom = zoom; skippedYaw = yaw; skippedPitch = pitch;
            return;
        }
        if (now - viewed < 3_500_000L && skipped >= 0 && skipped < part) views.f32(skipped).f32(skippedYaw).f32(skippedPitch).f32(skippedZoom);
        skipped = -1;
        lastYaw = yaw; lastPitch = pitch;
        viewed = now;
        views.f32(part).f32(yaw).f32(pitch).f32(zoom);
    }

    /** What a HUD part says that cannot be worked out again later, like your clicks. */
    public static void hud(String part, String text) {
        if (!on || text.length() > 2000 || text.equals(shown.put(part, text))) return;
        add(Rec.HUD, new Rec.Out().text(part).text(text).done());
    }
    static void forgetHud() { shown.clear(); }

    // ---- saving

    private static String place;
    private static Path folder;
    private static final java.util.concurrent.atomic.AtomicInteger saving = new java.util.concurrent.atomic.AtomicInteger();

    /** Files of one recording that went over several servers. */
    private static final List<ClipFile> series = new ArrayList<>();
    private static volatile boolean goesOn, paused;
    /** On another server a recording goes on by itself when that is wanted. */
    static volatile boolean over;

    static void startRecording(String where, Path to) { place = where; folder = to; goesOn = false; since = tick; backup = System.nanoTime(); cover = null; covered = false; }
    /** The picture for a recording that ends when nothing can be seen anymore. Taken two seconds after it began. */
    private static volatile byte[] cover;
    private static boolean covered;
    static boolean bare() { return since > 0 && !covered && tick - since > 40; }
    static void cover(ByteBuffer pixels, int width, int height) {
        covered = true;
        queue.add((Runnable) () -> { try { cover = Thumb.make(pixels, width, height); } catch (java.io.IOException | RuntimeException odd) { System.err.println("[Gore] clip picture: " + odd); } });
    }
    private static byte[] covering() { byte[] c = cover; return c == null ? new byte[0] : c; }
    static void stopRecording() { if (paused) pause(false); since = 0; }
    static boolean goesOn() { return goesOn && on && since == 0; }
    static boolean paused() { return paused; }
    static void pause(boolean to) { paused = to; mark(to ? Source.PAUSE : Source.RESUME, ""); }
    static void mark(int kind, String text) { add(Rec.MARK, new Rec.Out().u8(kind).text(text).done()); }
    /** The longest one file can be is reached: this one is saved and the next one starts at once. */
    static void next() {
        String where = place; Path to = folder;
        boolean was = over;
        over = true;
        finish();
        over = was;
        startRecording(where, to);
    }
    /** The last file of a recording. Several become a project, and its name comes back. */
    static String joined(Path root, ClipFile last) {
        synchronized (series) {
            if (series.isEmpty()) return null;
            series.add(last);
            Project p = new Project();
            for (ClipFile f : series) p.parts.addAll(Source.parts(Film.name(root, f.path), f));
            series.clear();
            try {
                Path path = ClipFile.free(Library.projects(root), last.path.getFileName().toString().replace(ClipFile.END, ""), Project.END);
                p.write(path);
                return path.getFileName().toString().replace(Project.END, "");
            } catch (java.io.IOException failure) { System.err.println("[Gore] the recordings could not be joined: " + failure); return null; }
        }
    }

    /** While a long recording runs, all of it so far is written down now and then. A crash then costs two minutes at most. */
    private static long backup;
    private static Path unfinished() { return folder.resolve("unfinished" + ClipFile.END); }
    private static void back() {
        int from = since, to = tick;
        if (from == 0 || tape == null || System.nanoTime() - backup < 120_000_000_000L) return;
        backup = System.nanoTime();
        List<Rec> records = tape.cut(Math.max(from, tape.first()), to);
        if (records != null) try { new ClipFile(unfinished(), Moment.MODERN, System.currentTimeMillis(), to - Math.max(from, tape.first()), place, covering()).write(records); }
        catch (java.io.IOException full) { System.err.println("[Gore] recording so far: " + full); }
    }

    /** The world is gone, or the mod is off, before the recording was stopped: what there is is saved. */
    static synchronized void finish() {
        int from = since;
        if (from == 0) return;
        if (paused) pause(false);
        since = 0;
        goesOn = over && !quitting;
        boolean more = goesOn;
        frame();
        save(0, from, place, null, 0, 0, folder, file -> {
                System.out.println("[Gore] recording saved: " + file.path.getFileName());
                if (more) synchronized (series) { series.add(file); } else joined(folder.getParent(), file);
            },
            problem -> System.err.println("[Gore] recording: " + problem));
    }
    /** The game closes. The clip thread still works until this is done. */
    private static volatile boolean quitting;
    private static void quit() {
        quitting = true;
        boolean open = goesOn;
        if (open && since == 0) synchronized (series) { if (series.size() > 1) { ClipFile last = series.remove(series.size() - 1); joined(folder.getParent(), last); } }
        finish();
        for (int i = 0; i < 300 && saving.get() > 0; i++) try { Thread.sleep(50); } catch (InterruptedException end) { return; }
    }

    /** Saves from a tick until now. The picture is the window as it looks, and says how large it is. */
    static void save(int ticks, int from, String place, ByteBuffer pixels, int width, int height, Path folder, Consumer<ClipFile> done, Consumer<String> failed) {
        int to = tick;
        byte[] covering = pixels == null ? covering() : null;
        saving.incrementAndGet();
        queue.add((Runnable) () -> {
            try {
                if (tape == null) { failed.accept("Nothing to save yet."); return; }
                int start = Math.max(from > 0 ? from : to - ticks, tape.first());
                List<Rec> records = to - start < 10 ? null : tape.cut(start, to);
                if (records == null) { failed.accept("Nothing to save yet. Clips start when you join a world or server."); return; }
                long now = System.currentTimeMillis();
                String name = new java.text.SimpleDateFormat("yyyy-MM-dd_HH.mm.ss").format(new java.util.Date(now));
                Path path = folder.resolve(name + ClipFile.END);
                for (int n = 2; java.nio.file.Files.exists(path); n++) path = folder.resolve(name + "_" + n + ClipFile.END);
                ClipFile file = new ClipFile(path, Moment.MODERN, now, to - start, place, covering != null ? covering : Thumb.make(pixels, width, height));
                file.write(records);
                if (from > 0) java.nio.file.Files.deleteIfExists(folder.resolve("unfinished" + ClipFile.END));
                done.accept(file);
            } catch (java.io.IOException | RuntimeException failure) {
                System.err.println("[Gore] clip was not saved: " + failure);
                failed.accept("The clip could not be saved.");
            } catch (OutOfMemoryError full) {
                failed.accept("There is not enough memory to save this clip.");
            } finally { saving.decrementAndGet(); }
        });
    }
    static int keep() { return keep; }
    static int since() { return since; }

    private static void run() {
        while (true) {
            Object next = queue.poll();
            if (next == null) {
                try { back(); } catch (RuntimeException | OutOfMemoryError odd) { System.err.println("[Gore] clips: " + odd); }
                try { Thread.sleep(on ? 40 : 400); } catch (InterruptedException end) { return; }
                continue;
            }
            try {
                if (next instanceof Runnable) ((Runnable) next).run();
                else if (tape != null) tape.add((Rec) next, since == 0 ? keep : Math.max(keep, tick - since + 40));
            } catch (OutOfMemoryError full) {
                tape = null;
                ready = false;
                System.err.println("[Gore] clips: not enough memory, starting over on the next server");
            } catch (RuntimeException odd) { System.err.println("[Gore] clips: " + odd); }
        }
    }

    public static String length(double ticks) {
        int s = (int) Math.round(ticks / 20);
        return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60;
    }
}
