package dev.goreclient.port1710.clips;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.render.GameRenderer;
import org.lwjgl.opengl.GL11;

/** Shows a whole project: one clip after the other, each in its own way, with one clock for all of it. */
public final class Film {
    private static Film now;
    /** The menu that is open while the picture under it is drawn. */
    static Screen screen;
    static Screen screen() { return screen; }

    private final Minecraft game;
    /** The clips that are read, by the name the pieces use. */
    public final Map<String, Source> sources = new HashMap<>();
    private Project project;
    private Replay replay;
    private int part = -1;
    private double clock;
    private boolean playing;
    private long frameAt;
    private final Words words = new Words();
    public Export export;
    private List<String> ownPacks, packs;
    /** The last picture of the piece before, for a soft change in the preview. */
    private int held, heldW, heldH, heldFor = -1;

    private Film(Minecraft game, Project project) { this.game = game; this.project = project; }

    // ---- opening and closing

    public static Film current() { return now; }
    static boolean making() { Film f = now; return f != null && f.export != null; }
    static boolean runs() { Film f = now; return f != null && f.playing; }

    /** Reads every clip a project needs. Not on the game's thread. Pieces whose clip is gone are left out and named. */
    public static Map<String, Source> read(Project project, Path folder, List<String> gone) throws IOException {
        Map<String, Source> out = new HashMap<>();
        for (String name : names(project)) {
            Path path = path(folder, name);
            if (!Files.exists(path)) { gone.add(name.replace(ClipFile.END, "")); continue; }
            out.put(name, Source.read(ClipFile.head(path)));
        }
        project.parts.removeIf(p -> !out.containsKey(p.file));
        for (Project.Part p : project.parts) {
            int ticks = out.get(p.file).file.ticks;
            p.from = Math.min(p.from, ticks - 1); p.to = Math.min(p.to, ticks);
        }
        return out;
    }
    public static LinkedHashSet<String> names(Project project) {
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (Project.Part p : project.parts) names.add(p.file);
        return names;
    }
    /** Clips in the folder go by their place in it, so the folder can be moved. */
    public static Path path(Path folder, String name) { return folder.resolve(name); }
    public static String name(Path folder, Path clip) {
        Path a = folder.toAbsolutePath().normalize(), b = clip.toAbsolutePath().normalize();
        return (b.startsWith(a) ? a.relativize(b) : b).toString().replace('\\', '/');
    }

    public static Film open(Minecraft game, Project project, Map<String, Source> sources) {
        if (now != null) now.close();
        Film film = new Film(game, project);
        film.sources.putAll(sources);
        now = film;
        try { film.to(0); }
        catch (RuntimeException | Error failure) { film.close(); throw failure; }
        return film;
    }
    public void close() {
        if (now != this) return;
        if (export != null) { export.cancel(); export = null; }
        now = null;
        Voice.hush();
        if (replay != null) replay.close();
        for (Source s : sources.values()) s.drop();
        words.close();
        if (held != 0) GL11.glDeleteTextures(held);
        if (view != 0) GL11.glDeleteTextures(view);
        if (ownPacks != null) Moment.packs(game, ownPacks);
    }

    // ---- time

    public Project project() { return project; }
    /** Another state of the same project, for going back a step. */
    public void project(Project next) { project = next; if (!next.parts.isEmpty()) part = -1; }
    public Replay replay() { return replay; }
    public double clock() { return clock; }
    public int part() { return Math.max(0, Math.min(project.parts.size() - 1, part)); }
    public boolean playing() { return playing; }
    public void play(boolean on) {
        if (on == playing) return;
        playing = on;
        if (on) { replay.flying = false; game.getSoundManager().resume(); } else { game.getSoundManager().pause(); Voice.hush(); }
    }

    public void to(double when) { toward(when, Long.MAX_VALUE / 2); }
    /** True when it is there. Otherwise it needs another go in the next picture. */
    public boolean toward(double when, long nanos) {
        if (project.parts.isEmpty()) return true;
        when = Math.max(0, Math.min(project.length() - .001, when));
        return enter(project.at(when), when, nanos);
    }
    /** A certain piece, also where the next one already began. */
    boolean enter(int i, double when, long nanos) {
        Project.Part p = project.parts.get(i);
        Source source = sources.get(p.file);
        double at = project.source(i, when);
        dress(p);
        if (replay == null || replay.source != source) replay = Replay.open(game, source, at);
        if (!playing && export == null && Math.abs(when - clock) > 3) { game.getSoundManager().stop(); heldFor = -1; }
        part = i;
        replay.part = p;
        if (!replay.toward(at, nanos)) return false;
        clock = when;
        return true;
    }
    /** Other packs take the game a moment, so only when they really are others. */
    private void dress(Project.Part p) {
        if (p.packs == null && ownPacks == null) return;
        if (ownPacks == null) packs = ownPacks = Moment.packs(game);
        List<String> want = p.packs == null ? ownPacks : p.packs;
        if (want.equals(packs)) return;
        packs = new ArrayList<>(want);
        Moment.packs(game, packs);
        if (replay != null) replay.fresh = true;
    }

    // ---- pictures

    /** How large the HUD is: as in the window, in a video of any size. wanted: for a picture 1080 high, or 0. */
    static int scale(Minecraft game, int wanted) {
        Film f = now;
        if (wanted > 0) return Math.max(1, Math.round(wanted * game.height / 1080f));
        if (f == null || f.export == null) return game.options.guiScale;
        return Math.max(1, Math.round(f.export.guiScale * game.height));
    }

    static void frame(GameRenderer renderer) {
        Film f = now;
        if (f == null) return;
        long time = System.nanoTime();
        double passed = Math.min(.25, (time - f.frameAt) / 1e9);
        f.frameAt = time;
        Screen screen = f.game.screen;
        if (screen instanceof Replay.Ours) ((Replay.Ours) screen).moves(passed);
        if (now != f) return;
        if (f.export != null) f.export.work(renderer);
        else {
            if (f.playing) {
                double next = f.clock + passed * 20;
                if (next >= f.project.length() - .001) { next = f.project.length() - .001; f.play(false); }
                f.to(next);
                if (f.playing) Voice.play(f.replay);
            }
            f.draw(renderer);
        }
        if (now != f || f.game.screen == null) return;
        renderer.setupGuiState();
        GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
        net.minecraft.client.render.Window window = new net.minecraft.client.render.Window(f.game, f.game.width, f.game.height);
        int mx = org.lwjgl.input.Mouse.getX() * window.getWidth() / f.game.width, my = window.getHeight() - org.lwjgl.input.Mouse.getY() * window.getHeight() / f.game.height - 1;
        f.game.screen.render(mx, my, 0);
    }
    private void draw(GameRenderer renderer) {
        Screen menu = game.screen;
        float[] stage = menu instanceof Replay.Ours ? ((Replay.Ours) menu).stage() : null;
        replay.draw(renderer);
        int w = game.width, h = game.height;
        double cross = project.cross(part), into = clock - project.start(part);
        Layer.begin(w, h);
        try {
            if (heldFor == part && into >= 0 && into < cross) Layer.picture(held, 0, 0, w, h, (float) (1 - into / cross), true);
            else if (playing && project.cross(part + 1) > 0 && project.start(part + 1) - clock < 4) {
                if (held == 0 || heldW != w || heldH != h) { if (held != 0) GL11.glDeleteTextures(held); held = Layer.texture(heldW = w, heldH = h, null); }
                copy(held, w, h);
                heldFor = part + 1;
            }
            if (stage == null) { over(part, clock, w, h); return; }
            // The picture becomes smaller and lies beside the menu. Fades and titles are drawn in its own size.
            if (view == 0 || viewW != w || viewH != h) { if (view != 0) GL11.glDeleteTextures(view); view = Layer.texture(viewW = w, viewH = h, null); }
            copy(view, w, h);
            GL11.glClearColor(.05f, .05f, .055f, 1);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
            float have = w / (float) h, want = stage[2] / stage[3], side = have > want ? (1 - want / have) / 2 : 0, top = have > want ? 0 : (1 - have / want) / 2;
            Layer.piece(view, stage[0], stage[1], stage[2], stage[3], side, top, 1 - side, 1 - top);
        } finally { Layer.end(); }
        int sw = Math.round(stage[2]), sh = Math.round(stage[3]);
        Layer.begin(w, h);
        try {
            GL11.glViewport(Math.round(stage[0]), h - Math.round(stage[1]) - sh, sw, sh);
            GL11.glMatrixMode(GL11.GL_PROJECTION); GL11.glLoadIdentity(); GL11.glOrtho(0, sw, sh, 0, -1, 1); GL11.glMatrixMode(GL11.GL_MODELVIEW);
            over(part, clock, sw, sh);
        } finally { Layer.end(); }
    }
    private int view, viewW, viewH;
    private static void copy(int to, int w, int h) {
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, to);
        GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, w, h);
    }
    /** Fades and titles. Between {@link Layer#begin} and end. */
    void over(int i, double when, int w, int h) {
        double dark = 1 - bright(i, when);
        if (dark > 0) Layer.fill(0, 0, w, h, 0, 0, 0, (float) dark);
        for (Project.Title t : project.titles) words.draw(t, when, w, h);
    }
    /** 1, or less while the piece comes up or goes out. Its sound does the same. */
    double bright(int i, double when) {
        Project.Part p = project.parts.get(i);
        double in = when - project.start(i), left = p.length() - in, light = 1;
        if (p.fadeIn > 0) light = Math.min(light, in / (p.fadeIn * 20));
        if (p.fadeOut > 0) light = Math.min(light, left / (p.fadeOut * 20));
        return Math.max(0, Math.min(1, light));
    }
}
