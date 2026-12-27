package dev.goreclient.port1710.performance;

import dev.goreclient.port1710.mixin.TesselatorAccess;
import dev.goreclient.port1710.studio.ParticleStyle;
import dev.goreclient.port1710.studio.StudioConfig.Mod;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleManager;
import net.minecraft.client.entity.particle.Particle;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.texture.TextureAtlas;
import net.minecraft.client.render.texture.TextureManager;
import net.minecraft.client.render.vertex.Tesselator;
import net.minecraft.client.resource.Identifier;
import net.minecraft.entity.Entity;
import org.lwjgl.opengl.GL11;

/**
 * Particles, worked out on several cores. Every list is cut into pieces in the game's order; the helpers of PlayerCrowd
 * let each particle draw itself, not into the game's buffer but into the piece, which only keeps the numbers. The game
 * thread then puts the pieces one after the other into its buffer: the same corners in the same order as always. Those
 * behind the camera are left out. Without helpers the game thread does the same alone, which is still quicker.
 */
public final class ParticleCrowd {
    private static final boolean ON = NativeParts.ON && !Boolean.getBoolean("gore.performance.particleCrowd.forceOff") && PlayerCrowd.ownCode(ParticleManager.class, Particle.class);
    private static final Identifier PICTURE = new Identifier("textures/particle/particles.png");
    private static final int PIECE = 96, MOST = 48, INTS = 8;

    /** One piece of a list, and the corners its particles made. */
    public static final class Piece {
        List list;
        int from, to;
        int[] data = new int[PIECE * 4 * INTS];
        int used;
        boolean failed;
        /** Of the game's own kind, for those that write their corners themselves, like bits of blocks. */
        private Tesselator other;
        private Class<?> known;

        private void room(int more) {
            if (used + more > data.length) data = java.util.Arrays.copyOf(data, Math.max(data.length * 2, used + more));
        }

        void work() {
            used = 0;
            failed = false;
            boolean styled = Mod.PARTICLE_STYLE.enabled;
            if (other == null) other = TesselatorAccess.gore1710$create(1024);
            Tesselator t = other;
            TesselatorAccess in = (TesselatorAccess) (Object) t;
            ParticleCrowdMark mark = (ParticleCrowdMark) (Object) t;
            mark.gore1710$piece(this);
            try {
                for (int i = from; i < to; i++) {
                    Particle p = (Particle) list.get(i);
                    if (p.getClass() != known && !vanilla(p.getClass())) {
                        failed = true;
                        return;
                    }
                    t.begin();
                    t.brightness(light = p.getLightLevel(delta));
                    if (styled) ((ParticleStyle) (Object) p).gore$renderStyled(t, delta, rx, ry, rz, ux, uz);
                    else p.render(t, delta, rx, ry, rz, ux, uz);
                    int ints = in.gore1710$index();
                    if (ints > 0) {
                        room(ints);
                        System.arraycopy(in.gore1710$vertices(), 0, data, used, ints);
                        used += ints;
                    }
                    in.gore1710$drop();
                    in.gore1710$tesselating(false);
                }
            } catch (Throwable e) {
                failed = true; // the game goes through them again and says what is wrong
                in.gore1710$drop();
                in.gore1710$tesselating(false);
            }
        }

        private int light;

        private boolean vanilla(Class<?> type) {
            if (!type.getName().startsWith("net.minecraft.")) return false;
            known = type;
            return true;
        }

        /** What Particle.render draws. */
        void quad(float x, float y, float z, float size, float u0, float u1, float v0, float v1, int color) {
            float s = 0.1f * size, a = rx * s, b = ry * s, c = rz * s, d = ux * s, e = uz * s;
            if (view[8] * x + view[9] * y + view[10] * z + view[11] > 3.0 * Math.abs(s)) return;
            room(4 * INTS);
            corner(x - a - d, y - b, z - c - e, u1, v1, color);
            corner(x - a + d, y + b, z - c + e, u1, v0, color);
            corner(x + a + d, y + b, z + c + e, u0, v0, color);
            corner(x + a - d, y - b, z + c - e, u0, v1, color);
        }

        private void corner(float x, float y, float z, float u, float v, int color) {
            int[] to = data;
            int o = used;
            to[o] = Float.floatToRawIntBits(x);
            to[o + 1] = Float.floatToRawIntBits(y);
            to[o + 2] = Float.floatToRawIntBits(z);
            to[o + 3] = Float.floatToRawIntBits(u);
            to[o + 4] = Float.floatToRawIntBits(v);
            to[o + 5] = color;
            to[o + 6] = 0;
            to[o + 7] = light;
            used = o + INTS;
        }
    }

    /** From Particle.render: true when it was drawn into a piece. */
    public static boolean quad(Tesselator into, double x, double y, double z, float size, float u0, float u1, float v0, float v1, float r, float g, float b, float a) {
        Piece piece = ((ParticleCrowdMark) (Object) into).gore1710$piece();
        if (piece == null) return false;
        piece.quad((float) (x - Particle.cameraX), (float) (y - Particle.cameraY), (float) (z - Particle.cameraZ), size, u0, u1, v0, v1,
                byteOf(r) | byteOf(g) << 8 | byteOf(b) << 16 | byteOf(a) << 24);
        return true;
    }

    private static int byteOf(float v) { return Math.max(0, Math.min(255, (int) (v * 255f))); }

    /** Added to Tesselator: the piece it works for, none for the game's own. */
    public interface ParticleCrowdMark {
        void gore1710$piece(Object piece);
        Piece gore1710$piece();
    }

    private static Piece[] pieces = new Piece[MOST];
    private static int count;
    /** What the pieces were worked out for. */
    private static Entity camera;
    private static float delta, rx, ry, rz, ux, uz;
    private static double atX, atY, atZ;
    private static final double[] view = new double[12], now = new double[12];
    private static List[] lists;
    private static boolean broken;

    private ParticleCrowd() {}

    private static void place(Entity from, float part) {
        camera = from;
        delta = part;
        rx = Camera.dx;
        rz = Camera.dz;
        ux = Camera.forwards;
        uz = Camera.sideways;
        ry = Camera.dy;
        atX = Particle.cameraX = from.prevX + (from.x - from.prevX) * part;
        atY = Particle.cameraY = from.prevY + (from.y - from.prevY) * part;
        atZ = Particle.cameraZ = from.prevZ + (from.z - from.prevZ) * part;
    }

    private static boolean same(Entity from, float part) {
        PlayerCrowd.view(now);
        return camera == from && delta == part && rx == Camera.dx && ry == Camera.dy && rz == Camera.dz && ux == Camera.forwards && uz == Camera.sideways
                && atX == from.prevX + (from.x - from.prevX) * part && atY == from.prevY + (from.y - from.prevY) * part
                && atZ == from.prevZ + (from.z - from.prevZ) * part && java.util.Arrays.equals(view, now);
    }

    private static void cut(List[] all) {
        count = 0;
        lists = all;
        int total = 0;
        for (int i = 0; i < 3; i++) total += all[i].size();
        int size = Math.max(PIECE, total / (MOST - 6) + 1);
        for (int i = 0; i < 3; i++) {
            List list = all[i];
            for (int from = 0, n = list.size(); from < n; from += size) {
                Piece piece = pieces[count];
                if (piece == null) piece = pieces[count] = new Piece();
                count++;
                piece.list = list;
                piece.from = from;
                piece.to = Math.min(n, from + size);
            }
        }
    }

    /** With the camera of a frame set, before the world is drawn: how many pieces there are for the helpers. */
    static int stage(Entity from, float part, double[] matrix) {
        count = 0;
        if (!ON || broken) return 0;
        List[] all = ((Holder) Minecraft.getInstance().particleManager).gore$lists();
        int total = 0;
        for (int i = 0; i < 3; i++) total += all[i].size();
        if (total < 2 * PIECE) return 0; // done before anybody is awake
        place(from, part);
        System.arraycopy(matrix, 0, view, 0, 12);
        cut(all);
        return count;
    }

    static Piece piece(int n) { return pieces[n]; }

    /** Added to ParticleManager. */
    public interface Holder { List[] gore$lists(); }

    /** False: nothing was drawn, the game has to do it. */
    public static boolean draw(List[] all, TextureManager textures, Entity from, float part) {
        if (!ON || broken) return false;
        boolean ready = count > 0 && lists == all && same(from, part);
        if (ready) {
            PlayerCrowd.join();
            int n = 0;
            for (int i = 0; i < 3 && ready; i++) {
                List list = all[i];
                int to = 0;
                while (n < count && pieces[n].list == list) to = pieces[n++].to;
                ready = to == list.size();
            }
        }
        if (!ready) {
            PlayerCrowd.join();
            place(from, part);
            PlayerCrowd.view(view);
            cut(all);
            for (int n = 0; n < count; n++) pieces[n].work();
        }
        for (int n = 0; n < count; n++) if (pieces[n].failed) {
            count = 0;
            return false;
        }
        if (VERIFY) check(from, part);
        Tesselator tesselator = Tesselator.INSTANCE;
        TesselatorAccess in = (TesselatorAccess) (Object) tesselator;
        for (int i = 0, n = 0; i < 3; i++) {
            if (all[i].isEmpty()) continue;
            textures.bind(i == 1 ? TextureAtlas.BLOCKS_LOCATION : i == 2 ? TextureAtlas.ITEMS_LOCATION : PICTURE);
            GL11.glColor4f(1f, 1f, 1f, 1f);
            GL11.glDepthMask(false);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(770, 771);
            GL11.glAlphaFunc(516, 0.003921569f);
            for (boolean more = n < count && pieces[n].list == all[i]; more; ) {
                tesselator.begin();
                int[] to = in.gore1710$vertices();
                int at = 0;
                for (; (more = n < count && pieces[n].list == all[i]) && at + pieces[n].used < to.length - 64; n++) {
                    System.arraycopy(pieces[n].data, 0, to, at, pieces[n].used);
                    at += pieces[n].used;
                }
                in.gore1710$setIndex(at);
                in.gore1710$count(at / INTS);
                in.gore1710$colored(true);
                in.gore1710$textured(true);
                in.gore1710$lit(true);
                tesselator.end();
            }
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDepthMask(true);
            GL11.glAlphaFunc(516, 0.1f);
        }
        count = 0;
        return true;
    }

    /** Leaving a world: nothing of it is kept. */
    public static void forget() {
        PlayerCrowd.join();
        count = 0;
        lists = null;
        camera = null;
        for (Piece piece : pieces) if (piece != null) piece.list = null;
    }

    private static final boolean VERIFY = Boolean.getBoolean("gore.performance.particleCrowd.verify");
    private static Tesselator slow;
    private static long compared, wrong, left;

    /** Test only: lets every particle draw into a buffer of the game as well, and compares every number. */
    private static void check(Entity from, float part) {
        if (slow == null) slow = TesselatorAccess.gore1710$create(1024);
        TesselatorAccess in = (TesselatorAccess) (Object) slow;
        for (int n = 0; n < count; n++) {
            Piece piece = pieces[n];
            int at = 0;
            for (int i = piece.from; i < piece.to; i++) {
                slow.begin();
                Particle p = (Particle) piece.list.get(i);
                slow.brightness(p.getLightLevel(part));
                if (Mod.PARTICLE_STYLE.enabled) ((ParticleStyle) (Object) p).gore$renderStyled(slow, part, rx, ry, rz, ux, uz);
                else p.render(slow, part, rx, ry, rz, ux, uz);
                int ints = in.gore1710$index();
                int[] b = in.gore1710$vertices();
                boolean same = at + ints <= piece.used, behind = ints > 0;
                for (int k = 0; k < ints; k++) {
                    if (same && k % INTS != 6 && b[k] != piece.data[at + k]) same = false;
                    if (k % INTS == 0) behind &= view[8] * Float.intBitsToFloat(b[k]) + view[9] * Float.intBitsToFloat(b[k + 1]) + view[10] * Float.intBitsToFloat(b[k + 2]) + view[11] > 0;
                }
                in.gore1710$drop();
                in.gore1710$tesselating(false);
                compared++;
                if (same) at += ints;
                else if (behind) left++;
                else if (wrong++ < 10) System.out.println("Gore particles check WRONG " + p.getClass().getSimpleName() + " " + ints + " " + at + " " + piece.used);
            }
            if (at != piece.used && wrong++ < 10) System.out.println("Gore particles check WRONG end " + at + " " + piece.used);
        }
        if (++frames % 2000 == 0) System.out.println("Gore particles check: compared " + compared + ", behind the camera " + left + ", wrong " + wrong);
    }

    private static int frames;
}
