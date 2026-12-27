package gg.gore.client.performance;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.resource.model.BakedModel;
import net.minecraft.client.resource.model.BakedQuad;
import net.minecraft.client.resource.model.BasicBakedModel;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Direction;
import org.lwjgl.opengl.GL11;

/**
 * Remembers the shape of an item. Vanilla copies every face of it again for every item on every frame, and twice more
 * for the enchantment glow. Faces that share a colour rule form one list, so dyed items and the glow reuse the same lists.
 */
public final class ItemLists {
    /** Added to BasicBakedModel. */
    public interface Holder {
        Shape gore$shape();
        void gore$shape(Shape shape);
    }

    public static final class Shape {
        int epoch;
        int[] tints;
        int[] lists;
        /** The same shapes in the Vulkan engine's store, see NativeParts. */
        int[] meshes;
        int[][] corners;
        int stored = -1;
        /** Where the item is when somebody holds it: standing, sneaking, blocking, both; and an armour stand. */
        final Held[] held = new Held[5];

        /** For another thread: are the numbers of the meshes good? */
        boolean ready() {
            if (epoch != ItemLists.epoch || forget || stored != NativeParts.epoch || meshes.length == 0) return false;
            for (int mesh : meshes) if (mesh == 0) return false;
            return true;
        }
    }

    /** From the arm to the item, three rows of four; good for one item and the settings it was asked with. */
    static final class Held {
        net.minecraft.item.Item item;
        int settings;
        double[] at;
    }

    private static final boolean ENABLED = !Boolean.getBoolean("gore.performance.itemLists.forceOff");
    private static final int MOST = 2048;
    private static final Direction[] SIDES = Direction.values();
    private static final List<Integer> ALL = new ArrayList<>();
    private static int epoch = 1;
    private static boolean forget;

    private ItemLists() {}

    /** The item models are loaded again. The lists go at the next draw, which is on the right thread. */
    public static void reload() { forget = true; }

    /** Draws the model; false when vanilla has to. */
    public static boolean draw(BakedModel model, int color, ItemStack stack) {
        if (!ENABLED || model.getClass() != BasicBakedModel.class || GameRenderer.anaglyphEnabled) return false;
        if (forget || ALL.size() > MOST) {
            for (int list : ALL) GL11.glDeleteLists(list, 1);
            ALL.clear();
            epoch++;
            forget = false;
        }
        Shape shape = ((Holder) model).gore$shape();
        if (shape == null || shape.epoch != epoch) {
            shape = build(model);
            if (shape == null) return false;
            ((Holder) model).gore$shape(shape);
        }
        if (NativeParts.ON && PlayerCrowd.asks(shape, stack != null)) return true;
        if (shape.lists.length == 0) return true;
        boolean dyed = color == -1 && stack != null;
        // The colour of the last corner would stay behind and colour whatever comes next.
        GL11.glPushAttrib(GL11.GL_CURRENT_BIT);
        for (int i = 0; i < shape.lists.length; i++) {
            int tint = shape.tints[i];
            int c = dyed && tint != -1 ? stack.getItem().getDisplayColor(stack, tint) | 0xff000000 : color;
            GL11.glColor4ub((byte) (c >> 16), (byte) (c >> 8), (byte) c, (byte) (c >> 24));
            if (!NativeParts.ON || !stored(shape, i)) GL11.glCallList(shape.lists[i]);
        }
        GL11.glPopAttrib();
        return true;
    }

    private static boolean stored(Shape shape, int i) {
        if (shape.stored != NativeParts.epoch) {
            shape.stored = NativeParts.epoch;
            for (int k = 0; k < shape.meshes.length; k++) shape.meshes[k] = NativeParts.mesh(shape.corners[k], shape.corners[k].length / 24);
        }
        return shape.meshes[i] != 0 && NativeParts.draw(shape.meshes[i]);
    }

    /** The faces with one colour rule as NativeParts wants them. */
    private static int[] corners(List<BakedQuad> quads, int tint) {
        int[] out = new int[quads.size() * 24];
        int o = 0;
        for (BakedQuad quad : quads) {
            if ((quad.hasTint() ? quad.getTintIndex() : -1) != tint) continue;
            Direction face = quad.getFace();
            int normal = face.getOffsetX() * 127 & 255 | (face.getOffsetY() * 127 & 255) << 8 | (face.getOffsetZ() * 127 & 255) << 16;
            int[] data = quad.getVertices();
            for (int v = 0; v < 28; v += 7) {
                System.arraycopy(data, v, out, o, 3);
                out[o + 3] = data[v + 4];
                out[o + 4] = data[v + 5];
                out[o + 5] = normal;
                o += 6;
            }
        }
        return java.util.Arrays.copyOf(out, o);
    }

    private static Shape build(BakedModel model) {
        List<BakedQuad> quads = new ArrayList<>();
        for (Direction side : SIDES) quads.addAll(model.getQuads(side));
        quads.addAll(model.getQuads());
        List<Integer> tints = new ArrayList<>();
        for (BakedQuad quad : quads) {
            if (quad.getVertices().length != 28) return null;
            int tint = quad.hasTint() ? quad.getTintIndex() : -1;
            if (!tints.contains(tint)) tints.add(tint);
        }
        if (GL11.glGetInteger(GL11.GL_LIST_INDEX) != 0) return null;
        Shape shape = new Shape();
        shape.epoch = epoch;
        shape.tints = new int[tints.size()];
        shape.lists = new int[tints.size()];
        shape.meshes = new int[tints.size()];
        shape.corners = new int[tints.size()][];
        for (int i = 0; i < shape.lists.length; i++) {
            shape.tints[i] = tints.get(i);
            if (NativeParts.ON) shape.corners[i] = corners(quads, shape.tints[i]);
            int list = GL11.glGenLists(1);
            if (list == 0) return null;
            ALL.add(list);
            shape.lists[i] = list;
            GL11.glNewList(list, GL11.GL_COMPILE);
            GL11.glBegin(GL11.GL_QUADS);
            for (BakedQuad quad : quads) {
                if ((quad.hasTint() ? quad.getTintIndex() : -1) != shape.tints[i]) continue;
                Direction face = quad.getFace();
                GL11.glNormal3b((byte) (face.getOffsetX() * 127), (byte) (face.getOffsetY() * 127), (byte) (face.getOffsetZ() * 127));
                int[] data = quad.getVertices();
                for (int v = 0; v < 28; v += 7) {
                    GL11.glTexCoord2f(Float.intBitsToFloat(data[v + 4]), Float.intBitsToFloat(data[v + 5]));
                    GL11.glVertex3f(Float.intBitsToFloat(data[v]), Float.intBitsToFloat(data[v + 1]), Float.intBitsToFloat(data[v + 2]));
                }
            }
            GL11.glEnd();
            GL11.glEndList();
        }
        return shape;
    }
}
