package dev.goreclient.port1710.clips;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/** A video in the making: which pieces of which clips, in what order, how fast, seen from where. The clips themselves stay as they are. */
public final class Project {
    public static final String END = ".goreproject";
    /** What can be left out of the picture. The place in this list is the bit. */
    public static final String[] PARTS = {"Chat", "Scoreboard", "Boss bar", "Titles", "Action bar", "Hotbar", "Crosshair", "Name tags", "Particles", "Hand", "Gore HUD"};
    public static final int CHAT = 1, BOARD = 2, BOSS = 4, TITLE = 8, ACTION = 16, HOTBAR = 32, CROSSHAIR = 64, NAMES = 128, PARTICLES = 256, HAND = 512, MODS = 1024;
    public static final String[] GROUPS = {"Menu and other", "Music", "Jukebox", "Weather", "Blocks", "Hostile mobs", "Animals", "Players", "Ambient", "Microphone"};
    public static final int VOICE = 9;
    public static final int SMOOTH = 0, STRAIGHT = 1, MOMENTUM = 2;
    public static final int LINEAR = 0, IN = 1, OUT = 2, BOTH = 3, HOLD = 4;

    /** One place on the camera's way. */
    public static final class Key {
        /** In ticks of the clip itself, so it stays at its moment when the piece is cut or moved. */
        public double at, x, y, z, yaw, pitch, roll, fov;
        public int ease;
        /** The camera is in the player's eyes here. */
        public boolean player;
        public Key copy() { Key k = new Key(); k.at = at; k.x = x; k.y = y; k.z = z; k.yaw = yaw; k.pitch = pitch; k.roll = roll; k.fov = fov; k.ease = ease; k.player = player; return k; }
    }
    /** One piece of a clip. */
    public static final class Part {
        public String file = "";
        public double from, to, speed = 1;
        /** Seconds. cross: how long the piece before fades over into this one. */
        public double fadeIn, fadeOut, cross;
        public float volume = 1;
        public boolean mute;
        public float[] volumes = full();
        public List<Key> keys = new ArrayList<>();
        public boolean follow = true;
        public int path, view;
        /** What is hidden, and single parts of Gore's HUD by name. */
        public int hide;
        public List<String> mods = new ArrayList<>();
        public boolean hud = true, freeHud;
        /** Where the free camera stands as long as it has no way: x, y, z, yaw, pitch, roll, field of view (0 is the usual one). */
        public double[] eye;
        /** 0 is the way you have it set. */
        public int fov, scale;
        /** -1 is as it was recorded, otherwise 0 to 23999. */
        public int time = -1;
        /** Null is the packs you have on now. */
        public List<String> packs;
        /** -1 is the color grading you have on now. */
        public int look = -1;
        /** In ticks of the video. */
        public double length() { return Math.max(1, (to - from) / speed); }
    }
    public static final class Title {
        public String text = "Title";
        /** Ticks of the video. */
        public double from, to;
        /** The middle of it, 0 to 1. size: part of the height. fade: seconds. */
        public float x = .5f, y = .82f, size = .07f, fade = .25f;
        public int color = 0xffffffff, back = 0;
        public int font;
    }
    public static float[] full() { float[] v = new float[GROUPS.length]; java.util.Arrays.fill(v, 1); return v; }

    public int version = 1;
    public List<Part> parts = new ArrayList<>();
    public List<Title> titles = new ArrayList<>();

    // ---- time

    /** How many ticks of the video this piece and the one before it share. */
    public double cross(int i) {
        if (i <= 0 || i >= parts.size()) return 0;
        return Math.max(0, Math.min(parts.get(i).cross * 20, Math.min(parts.get(i).length(), parts.get(i - 1).length()) / 2));
    }
    public double start(int i) {
        double at = 0;
        for (int k = 1; k <= i; k++) at += parts.get(k - 1).length() - cross(k);
        return at;
    }
    public double length() { int n = parts.size(); return n == 0 ? 0 : start(n - 1) + parts.get(n - 1).length(); }
    /** The piece that is shown at a moment of the video. The later one when two share it. */
    public int at(double when) {
        int best = 0;
        for (int i = 1; i < parts.size(); i++) if (start(i) <= when) best = i;
        return best;
    }
    /** The moment of the clip that is shown. */
    public double source(int i, double when) {
        Part p = parts.get(i);
        return Math.max(p.from, Math.min(p.to - .001, p.from + (when - start(i)) * p.speed));
    }
    public double video(int i, double source) { Part p = parts.get(i); return start(i) + (source - p.from) / p.speed; }

    // ---- as text, for the file and for going back a step

    private static final Gson GSON = new Gson(), NICE = new GsonBuilder().setPrettyPrinting().create();
    public String text() { return GSON.toJson(this); }
    public static Project of(String text) throws IOException {
        try {
            Project p = GSON.fromJson(text, Project.class);
            if (p == null || p.parts == null) throw new IOException("This project is damaged");
            if (p.version > 1) throw new IOException("This project needs a newer Gore Client");
            if (p.titles == null) p.titles = new ArrayList<>();
            p.parts.removeIf(q -> q == null || q.file == null);
            p.titles.removeIf(t -> t == null || t.text == null);
            for (Part q : p.parts) {
                if (q.keys == null) q.keys = new ArrayList<>();
                q.keys.removeIf(k -> k == null);
                if (q.eye != null && q.eye.length != 7) q.eye = null;
                if (q.mods == null) q.mods = new ArrayList<>();
                if (q.volumes == null || q.volumes.length != GROUPS.length) q.volumes = java.util.Arrays.copyOf(q.volumes == null ? new float[0] : q.volumes, GROUPS.length);
                q.speed = Double.isFinite(q.speed) ? Math.max(.05, Math.min(16, q.speed)) : 1;
                q.from = Math.max(0, q.from);
                if (!(q.to > q.from)) q.to = q.from + 1;
            }
            return p;
        } catch (RuntimeException odd) { throw new IOException("This project is damaged", odd); }
    }
    public void write(Path path) throws IOException {
        Files.createDirectories(path.toAbsolutePath().getParent());
        Path part = path.resolveSibling(path.getFileName() + ".part");
        Files.write(part, NICE.toJson(this).getBytes(StandardCharsets.UTF_8));
        Files.move(part, path, StandardCopyOption.REPLACE_EXISTING);
    }
    public static Project read(Path path) throws IOException { return of(new String(Files.readAllBytes(path), StandardCharsets.UTF_8)); }

    // ---- the camera

    private static double ease(int kind, double t) {
        switch (kind) {
            case IN: return t * t;
            case OUT: return 1 - (1 - t) * (1 - t);
            case BOTH: return t * t * (3 - 2 * t);
            case HOLD: return 0;
            default: return t;
        }
    }
    public interface Eyes { double[] look(); }
    private static double[] place(Key k, Eyes eyes, double fov) {
        if (k.player) { double[] e = eyes.look(); return new double[]{e[0], e[1], e[2], e[3], e[4], 0, k.fov > 0 ? k.fov : fov}; }
        return new double[]{k.x, k.y, k.z, k.yaw, k.pitch, k.roll, k.fov > 0 ? k.fov : fov};
    }
    private static double turn(double near, double angle) { return angle + 360 * Math.round((near - angle) / 360); }

    /** x, y, z, yaw, pitch, roll and field of view at a moment of the clip, or null without a way. */
    public static double[] camera(Part part, double when, Eyes eyes, double fov) {
        List<Key> keys = part.keys;
        if (keys.isEmpty()) return null;
        if (part.path != MOMENTUM) return way(keys, part.path == SMOOTH, when, eyes, fov);
        // A heavy camera: what the straight way would do over half a second, mixed together. Corners get round, stops get soft.
        double[] out = new double[7];
        double sum = 0, yaw = 0;
        for (int i = -7; i <= 7; i++) {
            double weight = Math.exp(-i * i / 18.0), at = Math.max(keys.get(0).at, Math.min(keys.get(keys.size() - 1).at, when + i * 1.4));
            double[] one = way(keys, false, at, eyes, fov);
            if (sum == 0) yaw = one[3];
            one[3] = yaw = turn(yaw, one[3]);
            for (int k = 0; k < 7; k++) out[k] += one[k] * weight;
            sum += weight;
        }
        for (int k = 0; k < 7; k++) out[k] /= sum;
        return out;
    }
    private static double[] way(List<Key> keys, boolean smooth, double when, Eyes eyes, double fov) {
        int n = keys.size(), i = 0;
        while (i < n - 1 && keys.get(i + 1).at <= when) i++;
        Key a = keys.get(i);
        if (i == n - 1 || when <= a.at) return place(a, eyes, fov);
        Key b = keys.get(i + 1);
        double t = ease(a.ease, (when - a.at) / (b.at - a.at));
        double[] p = place(a, eyes, fov), q = place(b, eyes, fov), out = new double[7];
        q[3] = turn(p[3], q[3]); q[5] = turn(p[5], q[5]);
        if (!smooth || n < 3 || t == 0) {
            for (int k = 0; k < 7; k++) out[k] = p[k] + (q[k] - p[k]) * t;
            return out;
        }
        // Each key is passed at the speed between its neighbours, so unequal distances do not make it swing out.
        double[] o = i > 0 && keys.get(i - 1).ease != HOLD ? place(keys.get(i - 1), eyes, fov) : null, r = i < n - 2 && b.ease != HOLD ? place(keys.get(i + 2), eyes, fov) : null;
        double span = b.at - a.at, before = o == null ? 0 : a.at - keys.get(i - 1).at, after = r == null ? 0 : keys.get(i + 2).at - b.at;
        if (o != null) { o[3] = turn(p[3], o[3]); o[5] = turn(p[5], o[5]); }
        if (r != null) { r[3] = turn(q[3], r[3]); r[5] = turn(q[5], r[5]); }
        for (int k = 0; k < 7; k++) {
            double go = (q[k] - p[k]) / span;
            double m0 = o == null ? go : slope((p[k] - o[k]) / before, go, before, span), m1 = r == null ? go : slope(go, (r[k] - q[k]) / after, span, after);
            double t2 = t * t, t3 = t2 * t;
            out[k] = (2 * t3 - 3 * t2 + 1) * p[k] + (t3 - 2 * t2 + t) * span * m0 + (3 * t2 - 2 * t3) * q[k] + (t3 - t2) * span * m1;
        }
        out[4] = Math.max(-90, Math.min(90, out[4]));
        return out;
    }
    private static double slope(double a, double b, double before, double after) { return (a * after + b * before) / (before + after); }
}
