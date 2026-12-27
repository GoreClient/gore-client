package gg.gore.client.performance;

import gg.gore.client.studio.ParticleStyle;
import gg.gore.client.studio.StudioConfig.Mod;
import java.util.List;
import net.minecraft.client.ParticleManager;
import net.minecraft.client.entity.particle.Particle;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.texture.TextureAtlas;
import net.minecraft.client.render.texture.TextureManager;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import net.minecraft.entity.Entity;
import net.minecraft.resource.Identifier;

/**
 * Particles, worked out on several cores. Every list is cut into pieces in the game's order; the helpers of PlayerCrowd
 * let each particle draw itself, not into the game's buffer but into the piece, which only keeps the numbers. The game
 * thread then puts the pieces one after the other into its buffer: the same corners in the same order as always. Those
 * behind the camera are left out. Without helpers the game thread does the same alone, which is still quicker.
 */
public final class ParticleCrowd {
    private static final boolean ON = NativeParts.ON && !Boolean.getBoolean("gore.performance.particleCrowd.forceOff") && PlayerCrowd.ownCode(ParticleManager.class, Particle.class);
    private static final Identifier PICTURE = new Identifier("textures/particle/particles.png");
    private static final int PIECE = 96, MOST = 48, INTS = 7;

    /** One piece of a list, and the buffer its particles draw into. */
    public static final class Piece extends BufferBuilder {
        List<Particle> list;
        int from, to;
        int[] data = new int[PIECE * 4 * INTS];
        int used;
        boolean failed;

        Piece() { super(64); }

        private void room(int more) {
            if (used + more > data.length) data = java.util.Arrays.copyOf(data, Math.max(data.length * 2, used + more));
        }

        void work() {
            used = 0;
            failed = false;
            boolean styled = Mod.PARTICLE_STYLE.enabled;
            try {
                for (int i = from; i < to; i++) {
                    Particle p = list.get(i);
                    if (p.getClass() != known && !vanilla(p.getClass())) {
                        failed = true;
                        return;
                    }
                    if (styled) ((ParticleStyle) p).gore$renderStyled(this, camera, delta, rx, ry, rz, ux, uz);
                    else p.render(this, camera, delta, rx, ry, rz, ux, uz);
                }
            } catch (Throwable t) {
                failed = true; // the game goes through them again and says what is wrong
            }
        }

        private Class<?> known;

        private boolean vanilla(Class<?> type) {
            if (!type.getName().startsWith("net.minecraft.")) return false;
            known = type;
            return true;
        }

        /** What Particle.render draws. */
        public void quad(float x, float y, float z, float size, float u0, float u1, float v0, float v1, int color, int light) {
            float s = 0.1f * size, a = rx * s, b = ry * s, c = rz * s, d = ux * s, e = uz * s;
            if (view[8] * x + view[9] * y + view[10] * z + view[11] > 3.0 * Math.abs(s)) return;
            room(4 * INTS);
            corner(x - a - d, y - b, z - c - e, u1, v1, color, light);
            corner(x - a + d, y + b, z - c + e, u1, v0, color, light);
            corner(x + a + d, y + b, z + c + e, u0, v0, color, light);
            corner(x + a - d, y - b, z + c - e, u0, v1, color, light);
        }

        private void corner(float x, float y, float z, float u, float v, int color, int light) {
            int[] to = data;
            int o = used;
            to[o] = Float.floatToRawIntBits(x);
            to[o + 1] = Float.floatToRawIntBits(y);
            to[o + 2] = Float.floatToRawIntBits(z);
            to[o + 3] = Float.floatToRawIntBits(u);
            to[o + 4] = Float.floatToRawIntBits(v);
            to[o + 5] = color;
            to[o + 6] = light;
            used = o + INTS;
        }

        // Some, like bits of blocks, write their corners themselves.

        @Override public BufferBuilder vertex(double x, double y, double z) {
            room(INTS);
            data[used] = Float.floatToRawIntBits((float) x);
            data[used + 1] = Float.floatToRawIntBits((float) y);
            data[used + 2] = Float.floatToRawIntBits((float) z);
            return this;
        }

        @Override public BufferBuilder texture(double u, double v) {
            data[used + 3] = Float.floatToRawIntBits((float) u);
            data[used + 4] = Float.floatToRawIntBits((float) v);
            return this;
        }

        @Override public BufferBuilder color(float r, float g, float b, float a) {
            return color((int) (r * 255f), (int) (g * 255f), (int) (b * 255f), (int) (a * 255f));
        }

        @Override public BufferBuilder color(int r, int g, int b, int a) {
            data[used + 5] = r & 255 | (g & 255) << 8 | (b & 255) << 16 | a << 24;
            return this;
        }

        @Override public BufferBuilder texture(int high, int low) {
            data[used + 6] = low & 0xffff | high << 16;
            return this;
        }

        @Override public void nextVertex() { used += INTS; }
    }

    private static Piece[] pieces = new Piece[MOST];
    private static int count;
    /** What the pieces were worked out for. */
    private static Entity camera;
    private static float delta, rx, ry, rz, ux, uz;
    private static double atX, atY, atZ;
    private static final double[] view = new double[12], now = new double[12];
    private static List<Particle>[][] lists;
    private static boolean broken;

    private ParticleCrowd() {}

    private static void place(Entity from, float part) {
        camera = from;
        delta = part;
        rx = Camera.dx();
        rz = Camera.dz();
        ux = Camera.forwards();
        uz = Camera.sideways();
        ry = Camera.dy();
        atX = Particle.lerpCameraX = from.prevX + (from.x - from.prevX) * part;
        atY = Particle.lerpCameraY = from.prevY + (from.y - from.prevY) * part;
        atZ = Particle.lerpCameraZ = from.prevZ + (from.z - from.prevZ) * part;
    }

    private static boolean same(Entity from, float part) {
        PlayerCrowd.view(now);
        return camera == from && delta == part && rx == Camera.dx() && ry == Camera.dy() && rz == Camera.dz() && ux == Camera.forwards() && uz == Camera.sideways()
                && atX == from.prevX + (from.x - from.prevX) * part && atY == from.prevY + (from.y - from.prevY) * part
                && atZ == from.prevZ + (from.z - from.prevZ) * part && java.util.Arrays.equals(view, now);
    }

    private static void cut(List<Particle>[][] all) {
        count = 0;
        lists = all;
        int total = 0;
        for (int i = 0; i < 3; i++) for (int j = 0; j < 2; j++) total += all[i][j].size();
        int size = Math.max(PIECE, total / (MOST - 6) + 1);
        for (int i = 0; i < 3; i++) for (int j = 0; j < 2; j++) {
            List<Particle> list = all[i][j];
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
        List<Particle>[][] all = ((Holder) net.minecraft.client.Minecraft.getInstance().particleManager).gore$lists();
        int total = 0;
        for (int i = 0; i < 3; i++) for (int j = 0; j < 2; j++) total += all[i][j].size();
        if (total < 2 * PIECE) return 0; // done before anybody is awake
        place(from, part);
        System.arraycopy(matrix, 0, view, 0, 12);
        cut(all);
        return count;
    }

    static Piece piece(int n) { return pieces[n]; }

    /** Added to ParticleManager. */
    public interface Holder { List<Particle>[][] gore$lists(); }

    /** False: nothing was drawn, the game has to do it. */
    public static boolean draw(List<Particle>[][] all, TextureManager textures, Entity from, float part) {
        if (!ON || broken) return false;
        boolean ready = count > 0 && lists == all && same(from, part);
        if (ready) {
            PlayerCrowd.join();
            int n = 0;
            for (int i = 0; i < 3 && ready; i++) for (int j = 0; j < 2 && ready; j++) {
                List<Particle> list = all[i][j];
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
        GlStateManager.enableBlend();
        GlStateManager.blendFunc(770, 771);
        GlStateManager.alphaFunc(516, 0.003921569f);
        int n = 0;
        for (int i = 0; i < 3; i++) for (int j = 0; j < 2; j++) {
            if (all[i][j].isEmpty()) continue;
            GlStateManager.depthMask(j == 1);
            textures.bind(i == 1 ? TextureAtlas.BLOCKS_LOCATION : PICTURE);
            GlStateManager.color4f(1f, 1f, 1f, 1f);
            Tesselator tesselator = Tesselator.getInstance();
            BufferBuilder buffer = tesselator.getBuffer();
            buffer.begin(7, DefaultVertexFormat.PARTICLE);
            for (; n < count && pieces[n].list == all[i][j]; n++) if (pieces[n].used > 0) BulkVertices.append(buffer, pieces[n].data, pieces[n].used, INTS);
            tesselator.end();
        }
        GlStateManager.depthMask(true);
        GlStateManager.disableBlend();
        GlStateManager.alphaFunc(516, 0.1f);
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
    private static BufferBuilder slow;
    private static long compared, wrong, left;

    /** Test only: lets every particle draw into a buffer of the game as well, and compares every number. */
    private static void check(Entity from, float part) {
        if (slow == null) slow = new BufferBuilder(1 << 20);
        for (int n = 0; n < count; n++) {
            Piece piece = pieces[n];
            int at = 0;
            for (int i = piece.from; i < piece.to; i++) {
                slow.begin(7, DefaultVertexFormat.PARTICLE);
                Particle p = piece.list.get(i);
                if (Mod.PARTICLE_STYLE.enabled) ((ParticleStyle) p).gore$renderStyled(slow, from, part, rx, ry, rz, ux, uz);
                else p.render(slow, from, part, rx, ry, rz, ux, uz);
                int ints = slow.getVertexCount() * INTS;
                slow.end();
                java.nio.IntBuffer b = ((gg.gore.client.mixin.ParticleBufferAccess) slow).gore$p05Ints();
                boolean same = at + ints <= piece.used, behind = ints > 0;
                for (int k = 0; k < ints; k++) {
                    if (same && b.get(k) != piece.data[at + k]) same = false;
                    if (k % INTS == 0) behind &= view[8] * Float.intBitsToFloat(b.get(k)) + view[9] * Float.intBitsToFloat(b.get(k + 1)) + view[10] * Float.intBitsToFloat(b.get(k + 2)) + view[11] > 0;
                }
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
