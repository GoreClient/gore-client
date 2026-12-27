package dev.goreclient.port1710.performance;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.render.ItemInHandRenderer;
import net.minecraft.client.render.vertex.Tesselator;
import org.lwjgl.opengl.GL11;

/**
 * Remembers the shape of flat items in the hand and on the ground. Vanilla builds it again for every item on every
 * frame: 66 faces for a sword, and 1,026 more, twice, for the enchantment glow. The shape depends only on the numbers
 * handed in, so nothing has to be thrown away when pictures change.
 */
public final class HeldItemLists {
    private static final boolean ENABLED = !Boolean.getBoolean("gore1710.disableItemLists");
    private static final int MOST = 512;

    private static final class Shape {
        float u0, v0, u1, v1, depth;
        int width, height;

        @Override public int hashCode() {
            int h = Float.floatToRawIntBits(u0);
            h = h * 31 + Float.floatToRawIntBits(v0);
            h = h * 31 + Float.floatToRawIntBits(u1);
            h = h * 31 + Float.floatToRawIntBits(v1);
            h = h * 31 + Float.floatToRawIntBits(depth);
            return (h * 31 + width) * 31 + height;
        }

        @Override public boolean equals(Object other) {
            if (!(other instanceof Shape)) return false;
            Shape s = (Shape) other;
            return u0 == s.u0 && v0 == s.v0 && u1 == s.u1 && v1 == s.v1 && depth == s.depth && width == s.width && height == s.height;
        }
    }

    private static final Map<Shape, Integer> LISTS = new HashMap<>();
    private static Shape asked = new Shape();
    private static boolean building;
    /** The same shapes in the Vulkan engine's store, see NativeParts. */
    private static final Map<Shape, Integer> MESHES = new HashMap<>();
    /** The glow over a picture of so many dots, by width << 16 | height, see glow(). */
    private static final Map<Integer, Integer> GLOWS = new HashMap<>();
    /** Size of the picture that was drawn last: the glow comes right after it. */
    private static int lastWidth, lastHeight;
    private static int epoch;
    private static int[] taken;
    private static int used;

    /** While a shape is made for the store its vertices end here and are not drawn. */
    public static boolean takes(int[] data, int count, int mode) {
        if (taken == null) return false;
        if (mode != GL11.GL_QUADS) used = -1;
        if (used < 0) return true;
        while (used + count * 6 > taken.length) taken = java.util.Arrays.copyOf(taken, taken.length * 2);
        for (int v = 0; v < count; v++, used += 6) {
            System.arraycopy(data, v * 8, taken, used, 5);
            taken[used + 5] = data[v * 8 + 6];
        }
        return true;
    }

    /**
     * The glow over a flat item. Vanilla cuts it into 256 strips each way whatever the item's picture has. It only shows
     * where it lies exactly on the item, so of the strips between two dots of the picture nothing is ever seen.
     */
    static int glow(int width, int height) {
        if (!ENABLED || building || !NativeParts.ON || !Streams.ON) return 0;
        if (width <= 0 || height <= 0 || 256 % width != 0 || 256 % height != 0) { width = 256; height = 256; }
        int key = width << 16 | height;
        ask(0f, 0f, 1f, 1f, 256, 256, 0.0625f);
        if (width == 256 && height == 256 || epoch != NativeParts.epoch) {
            int whole = mesh(Tesselator.INSTANCE, asked);
            if (width == 256 && height == 256) return whole;
        }
        Integer mesh = GLOWS.get(key);
        if (mesh == null) {
            building = true;
            taken = new int[6 * 4 * 1026];
            used = 0;
            try {
                ItemInHandRenderer.draw(Tesselator.INSTANCE, 0f, 0f, 1f, 1f, 256, 256, 0.0625f);
                int kept = 0;
                for (int q = 0; q + 24 <= used; q += 24) {
                    if (between(q, 0, width) || between(q, 1, height)) continue;
                    System.arraycopy(taken, q, taken, kept, 24);
                    kept += 24;
                }
                mesh = kept > 0 && used % 24 == 0 ? NativeParts.mesh(taken, kept / 24) : 0;
            } finally {
                taken = null;
                building = false;
            }
            GLOWS.put(key, mesh);
        }
        return mesh;
    }

    /** Whether all of a face lies at one place across (0) or up (1), and that place is not the border of a dot. */
    private static boolean between(int face, int way, int dots) {
        float at = Float.intBitsToFloat(taken[face + way]);
        for (int c = 1; c < 4; c++) if (Float.intBitsToFloat(taken[face + c * 6 + way]) != at) return false;
        return at * dots != Math.rint(at * dots);
    }

    private static boolean stored(Tesselator vertices, Shape shape) {
        boolean glow = shape.width == 256 && shape.height == 256 && shape.u0 == 0f && shape.v0 == 0f && shape.u1 == 1f && shape.v1 == 1f && shape.depth == 0.0625f;
        if (!glow) { lastWidth = shape.width; lastHeight = shape.height; }
        int mesh = glow && lastWidth != 0 ? glow(lastWidth, lastHeight) : mesh(vertices, shape);
        return mesh != 0 && NativeParts.draw(mesh);
    }

    /** Number of a shape in the store, one sixteenth thick; 0 when it cannot go there. */
    static int mesh(float u0, float v0, float u1, float v1, int width, int height) {
        if (!ENABLED || building || !NativeParts.ON || !Streams.ON) return 0;
        ask(u0, v0, u1, v1, width, height, 0.0625f);
        return mesh(Tesselator.INSTANCE, asked);
    }

    private static Shape ask(float u0, float v0, float u1, float v1, int width, int height, float depth) {
        Shape shape = asked;
        shape.u0 = u0; shape.v0 = v0; shape.u1 = u1; shape.v1 = v1; shape.depth = depth; shape.width = width; shape.height = height;
        return shape;
    }

    private static int mesh(Tesselator vertices, Shape shape) {
        if (epoch != NativeParts.epoch) {
            epoch = NativeParts.epoch;
            MESHES.clear();
            GLOWS.clear();
        }
        Integer mesh = MESHES.get(shape);
        if (mesh == null) {
            building = true;
            taken = new int[6 * 4 * 256];
            used = 0;
            try {
                ItemInHandRenderer.draw(vertices, shape.u0, shape.v0, shape.u1, shape.v1, shape.width, shape.height, shape.depth);
                mesh = used > 0 && used % 24 == 0 ? NativeParts.mesh(taken, used / 24) : 0;
            } finally {
                taken = null;
                building = false;
            }
            MESHES.put(shape, mesh);
            asked = new Shape();
        }
        return mesh;
    }

    private HeldItemLists() {}

    /** Draws the shape; false when vanilla has to. */
    public static boolean draw(Tesselator vertices, float u0, float v0, float u1, float v1, int width, int height, float depth) {
        if (!ENABLED || building || vertices != Tesselator.INSTANCE) return false;
        Shape shape = ask(u0, v0, u1, v1, width, height, depth);
        if (NativeParts.ON && PlayerCrowd.Check.on()) return PlayerCrowd.Check.item(mesh(vertices, shape), width == 256 && u0 == 0f && u1 == 1f);
        if (NativeParts.ON && Streams.ON && stored(vertices, shape)) return true;
        Integer list = LISTS.get(shape);
        if (list == null) {
            if (GL11.glGetInteger(GL11.GL_LIST_INDEX) != 0) return false;
            if (LISTS.size() >= MOST) {
                for (int old : LISTS.values()) GL11.glDeleteLists(old, 1);
                LISTS.clear();
            }
            list = GL11.glGenLists(1);
            if (list == 0) return false;
            building = true;
            GL11.glNewList(list, GL11.GL_COMPILE);
            try {
                ItemInHandRenderer.draw(vertices, u0, v0, u1, v1, width, height, depth);
            } finally {
                GL11.glEndList();
                building = false;
            }
            LISTS.put(shape, list);
            asked = new Shape();
        }
        GL11.glCallList(list);
        return true;
    }
}
