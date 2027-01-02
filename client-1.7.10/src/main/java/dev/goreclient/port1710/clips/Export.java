package dev.goreclient.port1710.clips;

import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.pipeline.RenderTarget;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/**
 * Makes the video. Each picture is drawn for its own exact moment, so the video is as smooth as it says, on any PC: a slow one
 * only takes longer. Pictures go to a second thread that encodes them.
 */
public final class Export {
    public static final int H264 = 0, HEVC = 1, AV1 = 2, PRORES = 3, VP9 = 4, FFV1 = 5;
    public static final String[] FORMATS = {"H.264", "HEVC", "AV1", "ProRes", "VP9", "FFV1"}, ENDS = {".mp4", ".mp4", ".mp4", ".mov", ".webm", ".mkv"};
    public static final class Plan {
        public int width = 1920, height = 1080, fps = 60, mix = 1, bitrate = 40_000_000, format = H264;
        /** Bits a second for the sound, and seconds between two whole pictures. */
        public int voice = 192_000;
        public float spacing = 2;
        /** Ticks of the video. */
        public double from, to;
        public boolean sound = true;
        /** 10 bits a color. */
        public boolean deep;
        /** Drawn this many times as wide and high, then made smaller. */
        public int fine = 1;
        /** How much of a frame's time the blended pictures cover, 1 is all of it (360 degrees). */
        public double shutter = 1;
        /** Made by FFmpeg at this place, otherwise by Windows. */
        public String ffmpeg;
        /** Ends with this when it is not the usual one. */
        public String end;
        public long frames() { return Math.max(1, Math.round((to - from) / 20 * fps)); }
        public String end() { return end != null ? end : ENDS[format]; }
    }
    private static final Object END = new Object(), FAIL = new Object();
    private static final int PLAIN = 0, STORE = 1, OVER = 2;
    /** The sound of a picture, and what happens with it: kept for a soft change, or laid over a kept one. */
    private static final class Shot { final byte[] sound; final int what; final float part; Shot(byte[] sound, int what, float part) { this.sound = sound; this.what = what; this.part = part; } }

    public final Plan plan;
    public final Path file;
    private final Path part, kept;
    private final Film film;
    private final Minecraft game = Minecraft.getInstance();
    private final BlockingQueue<Object> full = new ArrayBlockingQueue<>(8);
    private final BlockingQueue<ByteBuffer> empty = new ArrayBlockingQueue<>(4);
    private final Thread encoder;
    /** The HUD's size for one pixel of height, so it looks as large as in the window. */
    final float guiScale;
    private Mixer mixer;
    private RenderTarget target;
    private Sum sum, ten;
    private volatile String problem;
    private volatile boolean finished;
    private volatile long written;
    private volatile boolean card = true;
    private final long total, work, began = System.nanoTime();
    private long frame;
    private int sub, piece = -1;
    private boolean closed, sent, shown;
    private long waiting;
    private final Runnable after;

    public Export(Film film, Plan plan, Path file, Runnable after) throws IOException {
        this.film = film; this.plan = plan; this.file = file; this.after = after;
        String name = file.getFileName().toString(), end = name.substring(name.lastIndexOf('.'));
        part = file.resolveSibling(name.substring(0, name.length() - end.length()) + ".part" + end);
        kept = file.resolveSibling(name + ".soft.part");
        total = plan.frames();
        long more = 0;
        for (int i = 1; i < film.project().parts.size(); i++) more += Math.round(film.project().cross(i) / 20 * plan.fps);
        work = total + more;
        Files.createDirectories(file.toAbsolutePath().getParent());
        // What a game that was closed halfway left behind.
        try (java.nio.file.DirectoryStream<Path> old = Files.newDirectoryStream(file.toAbsolutePath().getParent(), "*.part{,.mp4,.mov,.mkv,.webm}")) {
            for (Path p : old) if (Files.getLastModifiedTime(p).toMillis() < System.currentTimeMillis() - 60_000) Files.deleteIfExists(p);
        } catch (IOException busy) { /* next time */ }
        guiScale = new net.minecraft.client.render.Window(game, game.width, game.height).getScale() / (float) Math.max(1, game.height);
        for (int i = 0; i < 3; i++) empty.add(BufferUtils.createByteBuffer(plan.width * plan.height * 4));
        film.play(false);
        encoder = new Thread(this::encode, "Gore video");
        encoder.setDaemon(true);
        encoder.start();
    }

    private volatile long passed;
    public double progress() { return Math.min(1, passed / (double) work); }
    public long left() {
        double p = progress();
        return p < .01 ? -1 : (long) ((System.nanoTime() - began) / 1e9 * (1 - p) / p);
    }
    public boolean finished() { return finished; }
    public String problem() { return problem; }
    /** The last finished picture, lowest row first, or 0. */
    public int picture() { return !shown ? 0 : sum != null ? sum.color : target == null ? 0 : target.colorTextureId; }

    /** Draws for a moment, then lets the menu show how far it is. */
    public void work(GameRenderer renderer) {
        if (closed || problem != null || finished) { finish(); return; }
        long until = System.nanoTime() + 60_000_000L;
        int width = game.width, height = game.height;
        boolean fbo = game.options.fboEnable;
        RenderTarget window = game.getRenderTarget();
        try {
            game.options.fboEnable = true;
            if (target == null) target = new RenderTarget(plan.width * plan.fine, plan.height * plan.fine, true);
            game.width = plan.width * plan.fine; game.height = plan.height * plan.fine;
            ((Target) game).gore$target(target);
            while (System.nanoTime() < until && frame < total && problem == null) if (!one(renderer)) break;
        } catch (RuntimeException | IOException | OutOfMemoryError | LinkageError failure) {
            fail("The video stopped: " + failure.getMessage());
            failure.printStackTrace();
        } finally {
            ((Target) game).gore$target(window);
            game.width = width; game.height = height;
            game.options.fboEnable = fbo;
            window.bindWrite(true);
            if (!fbo) { net.minecraft.client.render.platform.GLX.bindFramebuffer(net.minecraft.client.render.platform.GLX.GL_FRAMEBUFFER, 0); GL11.glViewport(0, 0, width, height); }
        }
        if (frame >= total && !sent && problem == null) {
            while (pull != null && !pull.empty() && deliver()) { /* the last ones */ }
            sent = full.offer(END);
        }
        GL11.glClearColor(.03f, .03f, .035f, 1);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
    }
    /** The game's own picture, which a video has to replace for a moment. */
    public interface Target { void gore$target(RenderTarget target); }

    private double when(long frame) { return plan.from + frame * 20.0 / plan.fps; }
    /** When a piece is over, in ticks of the video. */
    private double ends(int i) { return film.project().start(i) + film.project().parts.get(i).length(); }

    private long spentWaiting, spentDrawing, spentReading;
    private boolean one(GameRenderer renderer) throws IOException {
        long t1 = System.nanoTime();
        Project project = film.project();
        double at = when(frame);
        boolean entered = false;
        if (piece < 0) { piece = project.at(at); entered = true; }
        else if (sub == 0 && piece + 1 < project.parts.size() && at >= ends(piece) - 1e-6) {
            // Back to where the next piece came in: what was drawn since then is kept and goes under it.
            piece++;
            frame = Math.max(0, (long) Math.ceil((project.start(piece) - plan.from) * plan.fps / 20 - 1e-6));
            at = when(frame);
            entered = true;
        }
        Project.Part p = project.parts.get(piece);
        // The pictures of one frame are spread over the time the frame is on screen.
        double when = Math.min(at + sub / (double) plan.mix * plan.shutter * 20 / plan.fps, ends(piece) - .0005);
        if (entered) {
            if (film.replay() != null) film.replay().ears = null;
            film.enter(piece, when, Long.MAX_VALUE / 2);
            mixer = plan.sound ? new Mixer(game, plan.fps, film.replay().source, p) : null;
            if (mixer != null) mixer.catchUp(film.replay().clock());
            waiting = System.nanoTime();
        } else film.enter(piece, when, Long.MAX_VALUE / 2);
        film.replay().ears = mixer == null ? (n, v, q, x, y, z, near) -> { } : mixer;
        if (closed) return false;   // stopped in the menu just now
        target.bindWrite(true);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        film.replay().draw(renderer);
        // No hole in the map may end up in the video: the pieces around the player are built in the background.
        boolean fresh = film.replay().fresh;
        long spent = System.nanoTime() - waiting;
        if (!Terrain.ready() && spent < (fresh ? 8_000_000_000L : 400_000_000L)) return true;
        if (fresh && spent < 700_000_000L) return true;
        film.replay().fresh = false;
        if (plan.mix > 1 || plan.fine > 1 || plan.deep) {
            if (sum == null) sum = Sum.exact(plan.width, plan.height);
            sum.add(target.colorTextureId, sub == 0, plan.mix, plan.fine > 1);
        }
        long t2 = System.nanoTime();
        spentDrawing += t2 - t1;
        waiting = t2;
        if (++sub < plan.mix) return true;
        // Only the finished frame leaves the graphics card.
        if (pull == null) pull = new Pull(plan.width, plan.height);
        ByteBuffer direct = pull.needsRoom() ? room() : null;
        if (pull.needsRoom() && direct == null) return false;
        long t3 = System.nanoTime();
        if (sum == null) target.bindWrite(false); else sum.bind();
        Layer.begin(plan.width, plan.height);
        try { film.over(piece, at, plan.width, plan.height); } finally { Layer.end(); }
        shown = true;
        if (first < 0) first = piece;
        // Over a hard cut the last sounds go out within one frame, so nothing crackles.
        double next = when(frame + 1), cross = project.cross(piece + 1), into = project.cross(piece);
        boolean cut = piece + 1 < project.parts.size() && cross == 0 && next >= ends(piece) - 1e-6;
        byte[] sound = mixer == null ? new byte[0] : mixer.next(frame, project.source(piece, at), film.replay().listener(), film.bright(piece, at), cut ? 0 : film.bright(piece, Math.min(next, ends(piece) - .001)));
        boolean tail = cross > 0 && at >= project.start(piece + 1) - 1e-6 && piece + 1 < project.parts.size();
        boolean over = into > 0 && first != piece && at < ends(piece - 1) - 1e-6;
        if (sum != null) {
            // Ten bits a color are all that is needed, and leave the card several times faster than sixteen. They go into the four bytes of an ordinary picture, which every driver can read.
            if (ten == null) ten = Sum.packed(plan.width, plan.height, plan.deep);
            ten.add(sum.color, true, 1, false);
            ten.bind();
        }
        pull.start(new Shot(sound, tail ? STORE : over ? OVER : PLAIN, over ? (float) ((at - project.start(piece)) / into) : 0), direct);
        spentReading += System.nanoTime() - t3;
        if (pull.full() && !deliver()) return false;
        sub = 0;
        frame++;
        waiting = System.nanoTime();
        return true;
    }
    private Pull pull;
    /** A free buffer, or null when the video stopped. */
    private ByteBuffer room() {
        ByteBuffer pixels;
        long t = System.nanoTime();
        while ((pixels = empty.poll()) == null) {
            if (problem != null) return null;
            java.util.concurrent.locks.LockSupport.parkNanos(200_000);
        }
        spentWaiting += System.nanoTime() - t;
        return pixels;
    }
    /** Hands the oldest picture to the encoder. */
    private boolean deliver() {
        ByteBuffer pixels = pull.needsRoom() ? pull.direct() : room();
        if (pixels == null) return false;
        long t = System.nanoTime();
        Object shot = pull.take(pixels);
        spentReading += System.nanoTime() - t;
        put(pixels);
        put(shot);
        return true;
    }
    /** The piece the video starts with. In the middle of a soft change there is nothing to lay it over. */
    private int first = -1;
    private void put(Object what) {
        while (!full.offer(what)) {
            if (problem != null) return;
            java.util.concurrent.locks.LockSupport.parkNanos(200_000);
        }
    }

    private void encode() {
        Writer video = null;
        Blend blend = null;
        FileChannel store = null;
        ArrayDeque<byte[]> sounds = new ArrayDeque<>();
        long reads = 0;
        try {
            blend = new Blend(plan.width, plan.height, Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2)));
            video = plan.ffmpeg != null ? new Pipe(plan.ffmpeg, part, plan) : new Video(part, plan);
            card = video.hardware();
            int size = plan.width * plan.height * 3 / 2 * (plan.deep ? 2 : 1);
            ByteBuffer old = null, next = null;
            while (true) {
                Object one = full.take();
                if (one == FAIL) throw new IOException("stopped");
                if (one == END) break;
                ByteBuffer pixels = (ByteBuffer) one;
                Object then = full.take();
                if (then == FAIL) throw new IOException("stopped");
                Shot shot = (Shot) then;
                ByteBuffer to;
                if (shot.what == PLAIN) to = video.picture();
                else {
                    if (next == null) { next = ByteBuffer.allocateDirect(size); old = ByteBuffer.allocateDirect(size); }
                    to = next;
                }
                to.clear();
                if (plan.deep) blend.deep(pixels, to); else { blend.add(pixels); blend.write(to); }
                empty.add(pixels);
                byte[] sound = shot.sound;
                passed++;
                if (shot.what == STORE) {
                    if (store == null) store = FileChannel.open(kept, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.READ, StandardOpenOption.WRITE, StandardOpenOption.DELETE_ON_CLOSE);
                    next.clear();
                    while (next.hasRemaining()) store.write(next);
                    sounds.add(sound);
                    continue;
                }
                if (shot.what == OVER) {
                    byte[] before = sounds.poll();
                    ByteBuffer into = video.picture();
                    if (before == null) { next.clear(); into.clear(); into.put(next); }
                    else {
                        old.clear();
                        while (old.hasRemaining()) { int n = store.read(old, reads); if (n < 0) throw new IOException("a soft change got lost"); reads += n; }
                        blend.cross(old, next, into, shot.part, plan.deep);
                        mix(before, sound, shot.part);
                    }
                    if (sounds.isEmpty()) { store.truncate(0); reads = 0; store.position(0); }
                }
                video.pictureDone();
                video.sound(sound, sound.length);
                written++;
            }
            Writer whole = video;
            video = null;
            whole.close();
            Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
            finished = true;
        } catch (IOException | InterruptedException | RuntimeException | Error failure) {
            if (video != null) video.end();
            if (!(failure instanceof IOException)) failure.printStackTrace();
            fail(failure instanceof OutOfMemoryError ? "There is not enough memory for a video this large." : failure.getMessage());
            try { Files.deleteIfExists(part); } catch (IOException ignored) { }
        } finally {
            if (blend != null) blend.close();
            if (store != null) try { store.close(); } catch (IOException ignored) { }
        }
    }
    private static void mix(byte[] old, byte[] now, float part) {
        for (int i = 0; i + 1 < now.length && i + 1 < old.length; i += 2) {
            int a = (short) (old[i] & 255 | old[i + 1] << 8), b = (short) (now[i] & 255 | now[i + 1] << 8), v = Math.round(a * (1 - part) + b * part);
            now[i] = (byte) v; now[i + 1] = (byte) (v >> 8);
        }
    }
    private void fail(String text) { if (problem == null) problem = text == null ? "The video could not be made." : text; }
    public boolean card() { return card; }

    private void finish() {
        if (closed) return;
        closed = true;
        // The other thread may still wait for pictures.
        if (!finished) { full.clear(); full.offer(FAIL); }
        if (Boolean.getBoolean("gore.clips.log")) System.out.println("[Gore] video " + plan.width + "x" + plan.height + "@" + plan.fps + "x" + plan.mix + " " + FORMATS[plan.format] + (plan.deep ? " 10 bit " : " ") + written + " frames in "
            + (System.nanoTime() - began) / 1_000_000 + " ms: waiting " + spentWaiting / 1_000_000 + ", drawing " + spentDrawing / 1_000_000 + ", reading " + spentReading / 1_000_000 + (card ? ", graphics card" : ", processor") + (problem == null ? "" : ", " + problem));
        shown = false;
        if (pull != null) { pull.close(); pull = null; }
        if (sum != null) { sum.close(); sum = null; }
        if (ten != null) { ten.close(); ten = null; }
        if (target != null) {
            boolean fbo = game.options.fboEnable;
            game.options.fboEnable = true;
            target.destroyBuffers();
            game.options.fboEnable = fbo;
            net.minecraft.client.render.platform.GLX.bindFramebuffer(net.minecraft.client.render.platform.GLX.GL_FRAMEBUFFER, 0);
            if (fbo) game.getRenderTarget().bindWrite(true);
            target = null;
        }
        if (film.replay() != null) film.replay().ears = null;
        film.export = null;
        after.run();
    }
    public void cancel() {
        if (!finished) fail("Stopped.");
        finish();
    }

    // ---- what this PC can make

    private static volatile int can = -1;
    private static volatile String ffmpeg;
    private static Thread probe;
    private static String asked;
    /** Looks beside the game, once. own: where the player says FFmpeg is, or empty. */
    public static synchronized void look(String own) {
        if (own.equals(asked) || probe != null && probe.isAlive()) return;
        asked = own;
        probe = new Thread(() -> {
            long t = System.nanoTime();
            if (can < 0) { int c = 1; if (Video.works(HEVC, false)) c |= 2; if (Video.works(HEVC, true)) c |= 4; if (Video.works(AV1, false)) c |= 8; if (Video.works(AV1, true)) c |= 16; can = c; }
            long known = System.nanoTime();
            ffmpeg = Pipe.find(own);
            System.out.println("[Gore] video formats " + can + " in " + (known - t) / 1_000_000 + " ms, FFmpeg " + (ffmpeg == null ? "not found" : "found") + " in " + (System.nanoTime() - known) / 1_000_000 + " ms");
        }, "Gore video formats");
        probe.setDaemon(true);
        probe.start();
    }
    public static String ffmpeg() { return ffmpeg; }
    /** By Windows itself. */
    public static boolean alone(int format, boolean deep) {
        int c = Math.max(1, can);
        return format == H264 ? !deep : format == HEVC ? (c & (deep ? 4 : 2)) != 0 : format == AV1 && (c & (deep ? 16 : 8)) != 0;
    }
    /** Whether it is known yet what this PC can make. */
    public static boolean checked() { return can >= 0; }
    public static boolean makes(int format) { return alone(format, false) || ffmpeg != null; }
    public static boolean deep(int format) { return alone(format, true) || ffmpeg != null && format != H264; }

    /** Asks the renderer whether every piece of the map in view is there. */
    public static final class Terrain {
        private static MethodHandle instance, complete;
        private static boolean looked;
        static boolean ready() {
            if (!looked) {
                looked = true;
                try {
                    Class<?> renderer = Class.forName("org.taumc.celeritas.impl.render.terrain.CeleritasWorldRenderer");
                    MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                    instance = lookup.findStatic(renderer, "instanceNullable", MethodType.methodType(renderer));
                    complete = lookup.findVirtual(renderer, "isTerrainRenderComplete", MethodType.methodType(boolean.class));
                } catch (ReflectiveOperationException | LinkageError other) { instance = null; }
            }
            if (instance == null) return true;
            try { Object r = instance.invoke(); return r == null || (boolean) complete.invoke(r); }
            catch (Throwable odd) { return true; }
        }
    }
}
