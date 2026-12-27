package gg.gore.client.studio;

import gg.gore.client.studio.StudioConfig.Mod;
import java.util.Arrays;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunkSection;
import org.lwjgl.opengl.GL11;

/**
 * Lines around the barrier blocks near you. The blocks are looked up a few times a second and the lines kept on the
 * graphics card, so a picture costs one or two draws however many barriers there are.
 */
public final class BarrierOutlines {
    private static final byte OTHER = 0, AIR = 1, NEAR = 2, SHOWN = 3;
    private static final int MOST = 60000;
    private static final float IN = .003F;   // a hair inside the block, clear of the faces of its neighbours
    private static byte[] cells = new byte[0], before = new byte[0];
    private static int side, cx, cy, cz, reach, wait;
    private static boolean joined, filled;
    private static World world;
    private static int lines, faces, vertices;
    private static float[] out = new float[3 * 4096];

    private BarrierOutlines() {}

    /** Every tick, on the game's own thread. */
    public static void tick(Minecraft game) {
        Entity view = game.getCamera();
        if (!Mod.BARRIERS.enabled || game.world == null || view == null) { clear(); return; }
        int x = (int) Math.floor(view.x), y = (int) Math.floor(view.y + 1), z = (int) Math.floor(view.z), r = Mod.BARRIERS.get(3);
        boolean join = Mod.BARRIERS.get(4) != 0, fill = Mod.BARRIERS.get(6) != 0;
        boolean fresh = world != game.world || r != reach || join != joined || fill != filled, moved = x != cx || y != cy || z != cz;
        wait--;
        if (!fresh && (wait > 5 || wait > 0 && !moved)) return;
        wait = 10;
        world = game.world; reach = r; joined = join; filled = fill;
        cx = x; cy = y; cz = z;
        if (look(game.world) || fresh || moved && lines + faces != 0) build();
    }

    private static void clear() {
        if (world == null) return;
        world = null;
        wait = 0;
        drop();
    }
    private static void drop() {
        if (lines != 0) GL11.glDeleteLists(lines, 1);
        if (faces != 0) GL11.glDeleteLists(faces, 1);
        lines = faces = 0;
    }

    /** Fills the cube around you. One block more than is shown, so that joined walls do not get an edge where the view ends. True: not the same as last time. */
    private static boolean look(World world) {
        side = 2 * reach + 3;
        int size = side * side * side, low = -reach - 1;
        byte[] old = cells;
        cells = before.length == size ? before : new byte[size];
        before = old;
        Arrays.fill(cells, OTHER);
        int barrier = Block.getId(Blocks.BARRIER), limit = reach * reach;
        boolean any = false;
        for (int gx = cx + low >> 4; gx <= cx + reach + 1 >> 4; gx++) for (int gz = cz + low >> 4; gz <= cz + reach + 1 >> 4; gz++) {
            WorldChunkSection[] sections = world.getChunkAt(gx, gz).getSections();
            int x0 = Math.max(gx << 4, cx + low), x1 = Math.min(gx * 16 + 15, cx + reach + 1), z0 = Math.max(gz << 4, cz + low), z1 = Math.min(gz * 16 + 15, cz + reach + 1);
            for (int gy = Math.max(0, cy + low >> 4); gy <= Math.min(15, cy + reach + 1 >> 4); gy++) {
                WorldChunkSection section = sections[gy];
                char[] states = section == null ? null : section.getBlockStates();
                int y0 = Math.max(gy << 4, cy + low), y1 = Math.min(gy * 16 + 15, cy + reach + 1);
                for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) {
                    int at = ((y - cy - low) * side + z - cz - low) * side + x0 - cx - low, from = (y & 15) << 8 | (z & 15) << 4;
                    for (int x = x0; x <= x1; x++, at++) {
                        int id = states == null ? 0 : states[from | x & 15] >> 4;
                        if (id == 0) cells[at] = AIR;
                        else if (id == barrier) {
                            int dx = x - cx, dy = y - cy, dz = z - cz;
                            boolean shown = dx * dx + dy * dy + dz * dz <= limit;
                            cells[at] = shown ? SHOWN : NEAR;
                            any |= shown;
                        }
                    }
                }
            }
        }
        if (!any) { if (lines + faces != 0) drop(); return false; }
        return !Arrays.equals(cells, before);
    }

    /** Test only. */
    static int build(byte[] cube, int radius, boolean join) { cells = cube; reach = radius; side = 2 * radius + 3; joined = join; vertices = 0; edges(); return vertices / 2; }
    static float[] corners() { return Arrays.copyOf(out, vertices * 3); }

    private static void build() {
        drop();
        vertices = 0;
        edges();
        lines = list(GL11.GL_LINES);
        if (!filled) return;
        vertices = 0;
        sides();
        faces = list(GL11.GL_QUADS);
    }
    private static int list(int kind) {
        if (vertices == 0) return 0;
        int id = GL11.glGenLists(1);
        GL11.glNewList(id, GL11.GL_COMPILE);
        GL11.glBegin(kind);
        for (int i = 0; i < vertices * 3; i += 3) GL11.glVertex3f(out[i], out[i + 1], out[i + 2]);
        GL11.glEnd();
        GL11.glEndList();
        return id;
    }

    private static int step(int axis) { return axis == 0 ? 1 : axis == 1 ? side * side : side; }
    private static void put(float x, float y, float z) {
        if (vertices * 3 + 3 > out.length) out = Arrays.copyOf(out, out.length * 2);
        out[vertices * 3] = x; out[vertices * 3 + 1] = y; out[vertices * 3 + 2] = z;
        vertices++;
    }
    /** Four blocks meet at an edge. The first shown barrier among them draws it, once. */
    private static void edges() {
        for (int y = 1; y < side - 1; y++) for (int z = 1; z < side - 1; z++) for (int x = 1; x < side - 1; x++) {
            int at = (y * side + z) * side + x;
            if (cells[at] != SHOWN) continue;
            for (int axis = 0; axis < 3; axis++) {
                int a = step((axis + 1) % 3), b = step((axis + 2) % 3);
                for (int corner = 0; corner < 4; corner++) {
                    int u = (corner & 1) * 2 - 1, v = (corner & 2) - 1;
                    byte p = cells[at + u * a], q = cells[at + v * b], o = cells[at + u * a + v * b];
                    int full = (p >= NEAR ? 1 : 0) + (q >= NEAR ? 1 : 0) + (o >= NEAR ? 1 : 0);
                    if (full == 3 || joined && full == 1 && o < NEAR) continue;
                    if (u < 0 && p == SHOWN || v < 0 && (q == SHOWN || o == SHOWN)) continue;
                    // Inwards, but not sideways along a wall: the lines of two blocks meet.
                    float du = p >= NEAR && q < NEAR ? 0 : -u * IN, dv = q >= NEAR && p < NEAR ? 0 : -v * IN;
                    line(axis, x, y, z, (u + 1) / 2 + du, (v + 1) / 2 + dv);
                    if (vertices >= 2 * MOST) return;
                }
            }
        }
    }
    private static void line(int axis, int x, int y, int z, float s, float t) {
        int o = -reach - 1;
        float fx = x + o, fy = y + o, fz = z + o;
        if (axis == 0) { put(fx, fy + s, fz + t); put(fx + 1, fy + s, fz + t); }        // next axes: y, z
        else if (axis == 1) { put(fx + t, fy, fz + s); put(fx + t, fy + 1, fz + s); }   // z, x
        else { put(fx + s, fy + t, fz); put(fx + s, fy + t, fz + 1); }                  // x, y
    }
    /** Only the sides you can see: those towards air. */
    private static void sides() {
        for (int y = 1; y < side - 1; y++) for (int z = 1; z < side - 1; z++) for (int x = 1; x < side - 1; x++) {
            int at = (y * side + z) * side + x, o = -reach - 1;
            if (cells[at] != SHOWN) continue;
            for (int axis = 0; axis < 3; axis++) for (int way = -1; way < 2; way += 2) {
                if (cells[at + way * step(axis)] != AIR) continue;
                float w = way < 0 ? IN : 1 - IN, fx = x + o, fy = y + o, fz = z + o;
                if (axis == 0) { put(fx + w, fy, fz); put(fx + w, fy + 1, fz); put(fx + w, fy + 1, fz + 1); put(fx + w, fy, fz + 1); }
                else if (axis == 1) { put(fx, fy + w, fz); put(fx + 1, fy + w, fz); put(fx + 1, fy + w, fz + 1); put(fx, fy + w, fz + 1); }
                else { put(fx, fy, fz + w); put(fx + 1, fy, fz + w); put(fx + 1, fy + 1, fz + w); put(fx, fy + 1, fz + w); }
                if (vertices >= 4 * MOST) return;
            }
        }
    }

    /** After the world and before the hand, with the world's own depth. */
    public static void render(Minecraft game, float delta) {
        if (lines + faces == 0 || !Mod.BARRIERS.enabled || game.world != world || game.options.hideGui) return;
        Entity view = game.getCamera();
        if (view == null) return;
        Mod cfg = Mod.BARRIERS;
        GlStateManager.pushMatrix();
        GlStateManager.translated(cx - view.prevX - (view.x - view.prevX) * delta, cy - view.prevY - (view.y - view.prevY) * delta, cz - view.prevZ - (view.z - view.prevZ) * delta);
        GlStateManager.disableTexture();
        GlStateManager.disableCull();
        GlStateManager.enableDepthTest();
        GlStateManager.depthMask(false);
        GlStateManager.enableBlend();
        GlStateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        if (faces != 0) { tint(StudioColors.argb(cfg.get(5)), cfg.get(6)); GL11.glCallList(faces); }
        if (lines != 0 && cfg.get(1) != 0) {
            GL11.glLineWidth(cfg.get(2));
            tint(StudioColors.argb(cfg.get(0)), cfg.get(1));
            GL11.glCallList(lines);
            GL11.glLineWidth(1);
        }
        GlStateManager.enableTexture();
        GlStateManager.enableCull();
        GlStateManager.disableBlend();
        GlStateManager.depthMask(true);
        GlStateManager.color4f(1, 1, 1, 1);
        GlStateManager.popMatrix();
    }
    private static void tint(int rgb, int percent) { GlStateManager.color4f((rgb >> 16 & 255) / 255F, (rgb >> 8 & 255) / 255F, (rgb & 255) / 255F, percent * .01F); }
}
