package dev.goreclient.port1710.clips;

import com.mojang.authlib.GameProfile;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A saved clip, read and ready to be started at any of its moments. */
public final class Source {
    /** How many of them there are at most, and how close together. */
    private static final int STARTS = 120, NEAR = 100;
    /** Something worth finding again. */
    public static final class Mark {
        public final int tick, kind; public final String text;
        Mark(int tick, int kind, String text) { this.tick = tick; this.kind = kind; this.text = text; }
    }
    public static final int KEY = 0, COMBO = 1, KILL = 2, FINAL = 3, BED = 4, PAUSE = 5, RESUME = 6;

    static final class Start {
        final int tick; final Rec[] records;
        Start(int tick, Rec[] records) { this.tick = tick; this.records = records; }
    }

    public final ClipFile file;
    final List<Rec> records;
    final int[] first;
    final float[] lookYaw, lookPitch, lookZoom;
    final double[] lookAt;
    final int looks;
    GameProfile profile;
    public final List<Mark> marks = new ArrayList<>();
    /** Your voice: tick with its part, and the packed sound. */
    final List<Rec> voice = new ArrayList<>();
    private Voice.Track track;
    Voice.Track track() { if (track == null) track = new Voice.Track(voice); return track; }
    public boolean talks() { return !voice.isEmpty(); }
    private boolean chats;
    private volatile Start[] starts = {};
    private volatile boolean dropped;

    public static Source read(ClipFile file) throws IOException {
        if (file.modern != Moment.MODERN) throw new IOException("This clip is from the other Minecraft version.");
        Source source;
        try { source = new Source(file, ClipFile.records(file.path)); }
        catch (java.io.FileNotFoundException | java.nio.file.NoSuchFileException gone) { throw gone; }
        catch (IOException | RuntimeException damaged) {
            System.err.println("[Gore] clip " + file.path.getFileName() + ": " + damaged);
            Library.broken(file.path);
            throw new IOException("The clip " + file.path.getFileName().toString().replace(ClipFile.END, "") + " is damaged. Click it to save what is left.");
        }
        Thread t = new Thread(source::walk, "Gore clip starts");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
        return source;
    }

    Source(ClipFile file, List<Rec> records) {
        this.file = file;
        records.sort((a, b) -> Integer.compare(a.tick, b.tick));
        this.records = records;
        first = new int[file.ticks + 3];
        int at = 0, count = 0;
        for (int t = 0; t < first.length; t++) {
            while (at < records.size() && records.get(at).tick < t) at++;
            first[t] = at;
        }
        for (Rec rec : records) if (rec.type == Rec.VIEW) count += rec.data().length / 16;
        lookYaw = new float[count]; lookPitch = new float[count]; lookZoom = new float[count]; lookAt = new double[count];
        int n = 0;
        double last = -1;
        for (Rec rec : records) {
            switch (rec.type) {
                case Rec.HUD: { Rec.In in = new Rec.In(rec.data()); if (in.text().equals("*me")) me(in.text()); break; }
                case Rec.MARK: marks.add(mark(rec)); break;
                case Rec.VOICE: voice.add(rec); break;
                case Rec.PACKET: if (!chats && rec.tick > 0 && rec.data()[0] == 2) chats = true; break;
                case Rec.VIEW: {
                    Rec.In in = new Rec.In(rec.data());
                    while (in.left() >= 16) {
                        double when = rec.tick + in.f32();
                        float yaw = in.f32(), pitch = in.f32(), zoom = in.f32();
                        if (when <= last) continue;
                        lookAt[n] = last = when; lookYaw[n] = yaw; lookPitch[n] = pitch; lookZoom[n++] = zoom;
                    }
                    break;
                }
                default:
            }
        }
        looks = n;
    }
    private void me(String text) {
        int space = text.indexOf(' ');
        try { profile = new GameProfile(UUID.fromString(text.substring(0, space)), text.substring(space + 1)); }
        catch (RuntimeException odd) { /* then it is whoever is signed in */ }
    }

    /** Walks through the clip once and writes down what is needed to begin at a later moment, so a jump does not replay all of it. */
    private void walk() {
        try {
            int apart = Math.max(NEAR, file.ticks / STARTS);
            Ground ground = new Ground(file.modern);
            List<Start> found = new ArrayList<>();
            int at = 0;
            for (int tick = apart; tick < file.ticks - 20 && !dropped; tick += apart) {
                // All packets from before this tick, and how you and the others stood in it.
                for (; at < first[tick]; at++) ground.add(records.get(at));
                Ground here = ground.copy();
                for (int i = first[tick]; i < first[tick + 1]; i++) if (records.get(i).type != Rec.PACKET) here.add(records.get(i));
                if (!here.started()) return;
                found.add(new Start(tick, here.records().toArray(new Rec[0])));
                starts = found.toArray(new Start[0]);
            }
        } catch (RuntimeException | OutOfMemoryError odd) { System.err.println("[Gore] clip starts: " + odd); }
    }
    void drop() { dropped = true; starts = new Start[0]; }

    /** The last place to begin from, early enough for everything that moves to be on its way. Null is the very start. */
    Start before(double when) {
        Start best = null;
        double from = when - (chats ? 200 : 50);
        for (Start s : starts) if (s.tick <= from) best = s; else break;
        return best;
    }
    /** When it was paused: pairs of ticks that are left out. */
    public List<int[]> pauses() { return pauses(marks, file.ticks); }
    private static List<int[]> pauses(List<Mark> marks, int ticks) {
        List<int[]> out = new ArrayList<>();
        int from = -1;
        for (Mark m : marks) {
            if (m.kind == PAUSE && from < 0) from = m.tick;
            if (m.kind == RESUME && from >= 0) { if (m.tick > from) out.add(new int[]{from, m.tick}); from = -1; }
        }
        if (from >= 0) out.add(new int[]{from, ticks});
        return out;
    }
    private static Mark mark(Rec rec) { Rec.In in = new Rec.In(rec.data()); return new Mark(rec.tick, in.u8(), in.text()); }
    /** The pieces of a clip between its pauses. */
    public List<Project.Part> parts(String name) { return parts(name, pauses(), file.ticks); }
    static List<Project.Part> parts(String name, ClipFile file) {
        List<Mark> marks = new ArrayList<>();
        try { for (Rec rec : ClipFile.records(file.path)) if (rec.type == Rec.MARK) marks.add(mark(rec)); }
        catch (java.io.IOException | RuntimeException odd) { System.err.println("[Gore] marks of " + name + ": " + odd); }
        return parts(name, pauses(marks, file.ticks), file.ticks);
    }
    private static List<Project.Part> parts(String name, List<int[]> gaps, int ticks) {
        List<Project.Part> out = new ArrayList<>();
        gaps = new ArrayList<>(gaps);
        gaps.add(new int[]{ticks, ticks});
        double at = 0;
        for (int[] gap : gaps) {
            if (gap[0] - at >= 5) { Project.Part p = new Project.Part(); p.file = name; p.from = at; p.to = gap[0]; out.add(p); }
            at = gap[1];
        }
        if (out.isEmpty()) { Project.Part p = new Project.Part(); p.file = name; p.to = ticks; out.add(p); }
        return out;
    }

    /** What a line says you did, or -1. */
    static int won(String line, String me) {
        int at = line.indexOf(me), colon = line.indexOf(':');
        if (at < 0 || line.length() > 200) return -1;
        // Someone talks, it is not the server.
        if (colon >= 0 && (colon < at || colon < at + me.length() + 12)) return -1;
        int end = at + me.length();
        if (at > 0 && name(line.charAt(at - 1)) || end < line.length() && name(line.charAt(end))) return -1;
        String low = line.toLowerCase(java.util.Locale.ROOT), before = low.substring(0, at), after = low.substring(end);
        boolean mine = before.matches(".*\\bby (\\[[^\\]]*\\] *)?$") || after.matches("^ (has )?(killed|slain|slew|eliminated|destroyed|broke|finished)\\b.*");
        if (!mine) return -1;
        if (low.matches(".*\\bbed\\b.*")) return BED;
        return low.contains("final kill") ? FINAL : KILL;
    }
    private static boolean name(char c) { return c == '_' || Character.isLetterOrDigit(c); }
}
