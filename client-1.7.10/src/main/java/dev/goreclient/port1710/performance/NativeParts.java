package dev.goreclient.port1710.performance;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.client.render.model.ModelPart;

/**
 * Body parts for the Vulkan engine (gg.gore.vulkan.Models): the corners of a part go to the graphics card once, a frame
 * says only where each part is. One of these holds a group of parts that are handed over together. OFF with OpenGL, which has no such thing. Render thread only.
 */
public final class NativeParts {
    private static final MethodHandle MESH = find("mesh", int.class, ByteBuffer.class, int.class),
            PARTS = find("parts", void.class, ByteBuffer.class, int.class),
            DRAW = find("draw", void.class, ByteBuffer.class, int.class, int.class, int.class);
    private static final MethodHandle PART = find("part", boolean.class, int.class, float.class, float.class, float.class, float.class,
            float.class, float.class, float.class, float.class, float.class, float.class, float.class, float.class);
    public static final boolean ON = MESH != null && PARTS != null && DRAW != null && PART != null && find("forget", void.class) != null
            && find("text", boolean.class, ByteBuffer.class, int.class, int.class, float.class, float.class, float.class, float.class,
                    float.class, float.class, float.class, float.class, float.class, float.class, float.class, float.class) != null;
    private static final MethodHandle FORGET = find("forget", void.class);
    private static final int INTS = 16;

    /** Goes up when the store on the card was emptied: numbers of meshes from before are void. */
    static int epoch;
    private static int made;
    private static boolean full;

    /** At the start of a frame's creatures: a full store (new items and models all the time) starts over here, where nobody holds a number. */
    static void frame() {
        if (!full) return;
        full = false;
        if (made == 0) return;
        made = 0;
        epoch++;
        try { FORGET.invokeExact(); }
        catch (Throwable t) { throw thrown(t); }
    }

    /** Draws a mesh where the matrix is, with the state the game has set. */
    static boolean draw(int mesh) {
        try { return (boolean) PART.invokeExact(mesh, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f); }
        catch (Throwable t) { throw thrown(t); }
    }

    private int[] rows = new int[INTS * 64];
    private int count;
    private static ByteBuffer out = room(1 << 16);

    static MethodHandle find(String name, Class<?> result, Class<?>... takes) {
        if (!Boolean.getBoolean("gore.vulkan") || Boolean.getBoolean("gore.performance.nativeParts.forceOff")) return null;
        try {
            return MethodHandles.publicLookup().findStatic(Class.forName("gg.gore.vulkan.Models"), name, MethodType.methodType(result, takes));
        } catch (ReflectiveOperationException | LinkageError older) {
            return null;
        }
    }

    private static ByteBuffer room(int bytes) { return ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder()); }

    private static ByteBuffer out(int bytes) {
        if (out.capacity() < bytes) out = room(Math.max(bytes, out.capacity() * 2));
        out.clear();
        return out;
    }

    static RuntimeException thrown(Throwable t) {
        if (t instanceof Error) throw (Error) t;
        return t instanceof RuntimeException ? (RuntimeException) t : new IllegalStateException(t);
    }

    /** Number of the corners on the card, four per quad and six ints each like BakedPart writes them; 0 when there is no room left. */
    static int mesh(int[] corners, int quads) {
        ByteBuffer b = out(quads * 96);
        b.asIntBuffer().put(corners, 0, quads * 24);
        try {
            int mesh = (int) MESH.invokeExact(b, quads);
            if (mesh == 0) full = true;
            else made++;
            return mesh;
        }
        catch (Throwable t) { throw thrown(t); }
    }

    /** Draws a part like its own render does, with the state the game has set. False when that has to be done the usual way. */
    public static boolean draw(ModelPart part, float scale) {
        if (part.invisible || !part.visible || !ArmorMerge.plain(part)) return false;
        BakedPart baked = BakedPart.of(part);
        int mesh = baked == null ? 0 : baked.mesh();
        if (mesh == 0) return false;
        double sx = sine(part.rotationX), cx = cosine(part.rotationX), sy = sine(part.rotationY), cy = cosine(part.rotationY),
                sz = sine(part.rotationZ), cz = cosine(part.rotationZ), s = scale;
        try {
            return (boolean) PART.invokeExact(mesh,
                    (float) (s * cz * cy), (float) (s * (cz * sy * sx - sz * cx)), (float) (s * (cz * sy * cx + sz * sx)), part.translateX + part.x * scale,
                    (float) (s * sz * cy), (float) (s * (sz * sy * sx + cz * cx)), (float) (s * (sz * sy * cx - cz * sx)), part.translateY + part.y * scale,
                    (float) (s * -sy), (float) (s * cy * sx), (float) (s * cy * cx), part.translateZ + part.z * scale);
        } catch (Throwable t) { throw thrown(t); }
    }

    private static double sine(float angle) { return angle == 0f ? 0.0 : Math.sin(angle); }

    private static double cosine(float angle) { return angle == 0f ? 1.0 : Math.cos(angle); }

    /** Before the first part of a group. */
    void begin() { count = 0; }

    int count() { return count; }

    /** Adds a part; its number. The rows turn a point of the part to where the model-view matrix expects it. */
    int add(double m00, double m01, double m02, double x, double m10, double m11, double m12, double y,
            double m20, double m21, double m22, double z, int color, int light) {
        int o = count * INTS;
        if (o == rows.length) rows = java.util.Arrays.copyOf(rows, o * 2);
        int[] r = rows;
        r[o] = bits(m00); r[o + 1] = bits(m01); r[o + 2] = bits(m02); r[o + 3] = bits(x);
        r[o + 4] = bits(m10); r[o + 5] = bits(m11); r[o + 6] = bits(m12); r[o + 7] = bits(y);
        r[o + 8] = bits(m20); r[o + 9] = bits(m21); r[o + 10] = bits(m22); r[o + 11] = bits(z);
        r[o + 12] = color;
        r[o + 13] = light;
        return count++;
    }

    private static int bits(double v) { return Float.floatToRawIntBits((float) v); }

    /** When the enchantment glow of a part slides. */
    void time(int part, float ticks) { rows[part * INTS + 14] = Float.floatToRawIntBits(ticks); }

    /** Hands the parts over; the draws of this frame until the next call are about them. */
    void send() {
        ByteBuffer b = out(count * INTS * 4);
        b.asIntBuffer().put(rows, 0, count * INTS);
        try { PARTS.invokeExact(b, count); }
        catch (Throwable t) { throw thrown(t); }
    }

    /** The same for rows somebody else wrote. */
    static void send(ByteBuffer rows, int count) {
        try { PARTS.invokeExact(rows, count); }
        catch (Throwable t) { throw thrown(t); }
    }

    private static final MethodHandle TEXT = find("text", boolean.class, ByteBuffer.class, int.class, int.class, float.class, float.class, float.class, float.class,
            float.class, float.class, float.class, float.class, float.class, float.class, float.class, float.class);

    /** Quads with a place, a picture position and a colour per corner, with the state the game has set. */
    static void corners(ByteBuffer from, int quads) {
        try { boolean drawn = (boolean) TEXT.invokeExact(from, 0, quads, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f); }
        catch (Throwable t) { throw thrown(t); }
    }

    /** list: number of a part, number of its mesh, and so on. mode 1 as it is, 2 and 3 the two pictures of the glow, 6 like 1 in the colour the game has set */
    /** To add to the mode: faces are cut to what the picture in use shows. Whatever has to lie exactly on them must be
     *  drawn with the number of that picture in the same place, the ninth bit on. */
    static final int CUT = 0xFFFFFF00;
    /** To add to the mode as well: only closed boxes without a see-through dot; only the others. */
    static final int SOLID = 8, REST = 16;

    static void draw(int[] list, int parts, int mode) {
        ByteBuffer b = out(parts * 8);
        b.asIntBuffer().put(list, 0, parts * 2);
        try { DRAW.invokeExact(b, 0, parts, mode); }
        catch (Throwable t) { throw thrown(t); }
    }
}
