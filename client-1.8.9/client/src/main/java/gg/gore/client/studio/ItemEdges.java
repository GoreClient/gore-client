package gg.gore.client.studio;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.render.model.block.BlockElement;
import net.minecraft.client.render.model.block.BlockElementFace;
import net.minecraft.client.render.model.block.BlockElementTexture;
import net.minecraft.util.math.Direction;
import org.lwjgl.util.vector.Vector3f;

/**
 * The thin edge faces of flat items (rods, swords, tools). The game makes one face per row that also runs through the
 * empty pixels and reads the picture exactly on pixel borders, so rounding left pinholes and lines of sky in the item.
 * Here every solid stretch gets its own face, reads the picture inside its own pixels and overlaps its neighbours by a hair. It also
 * sits a hair inside the item, because the graphics card may cut the front picture off slightly early.
 */
public final class ItemEdges {
    static final float OVERLAP = 0.008F, SINK = 0.01F, INSET = 0.02F; // in item pixels of a 16 x 16 picture
    // The game labels its left and right strips the wrong way round, which only its overlong strips hide.
    private static final Direction[] DIRECTIONS = {Direction.UP, Direction.DOWN, Direction.WEST, Direction.EAST};
    private static final int[] DX = {0, 0, -1, 1}, DY = {-1, 1, 0, 0};

    private ItemEdges() { }

    public static List<BlockElement> build(int[][] frames, int width, int height, String texture, int tint) {
        List<BlockElement> out = new ArrayList<>();
        for (int side = 0; side < 4; side++) {
            boolean row = DX[side] == 0;
            int lines = row ? height : width, length = row ? width : height;
            for (int line = 0; line < lines; line++) {
                int start = -1;
                for (int at = 0; at <= length; at++) {
                    boolean edge = at < length && edge(frames, width, height, row ? at : line, row ? line : at, side);
                    if (edge && start < 0) start = at;
                    if (!edge && start >= 0) {
                        out.add(strip(side, line, start, at, width, height, texture, tint,
                                reach(frames, width, height, row ? start - 1 : line, row ? line : start - 1, side),
                                reach(frames, width, height, row ? at : line, row ? line : at, side)));
                        start = -1;
                    }
                }
            }
        }
        return out;
    }

    /** How far a face goes past its last pixel: into an inner corner or a pixel that only touches this one's
     * corner, or just short of an outer corner so nothing sticks out. */
    private static float reach(int[][] frames, int width, int height, int x, int y, int side) {
        for (int[] frame : frames)
            if (solid(frame, width, height, x, y) || solid(frame, width, height, x + DX[side], y + DY[side])) return SINK + OVERLAP;
        return OVERLAP - SINK;
    }

    /** Animated items show an edge that any of their pictures has. */
    private static boolean edge(int[][] frames, int width, int height, int x, int y, int side) {
        for (int[] frame : frames)
            if (solid(frame, width, height, x, y) && !solid(frame, width, height, x + DX[side], y + DY[side])) return true;
        return false;
    }

    private static boolean solid(int[] frame, int width, int height, int x, int y) {
        return x >= 0 && y >= 0 && x < width && y < height && frame[y * width + x] >>> 24 != 0;
    }

    private static BlockElement strip(int side, int line, int start, int end, int width, int height, String texture, int tint,
                                      float before, float after) {
        float px = 16F / width, py = 16F / height;
        boolean row = DX[side] == 0;
        Vector3f from, to;
        float[] uv;
        if (row) {
            float y = 16 - (side == 1 ? line + 1 : line) * py + (side == 1 ? SINK : -SINK), v = (line + 0.5F) * py;
            from = new Vector3f(start * px - before, y, 7.5F - OVERLAP);
            to = new Vector3f(end * px + after, y, 8.5F + OVERLAP);
            uv = new float[] {(start + INSET) * px, v, (end - INSET) * px, v};
        } else {
            float x = (side == 3 ? line + 1 : line) * px + (side == 3 ? -SINK : SINK), u = (line + 0.5F) * px;
            from = new Vector3f(x, 16 - end * py - after, 7.5F - OVERLAP);
            to = new Vector3f(x, 16 - start * py + before, 8.5F + OVERLAP);
            uv = new float[] {u, (start + INSET) * py, u, (end - INSET) * py};
        }
        Map<Direction, BlockElementFace> faces = new HashMap<>();
        faces.put(DIRECTIONS[side], new BlockElementFace(null, tint, texture, new BlockElementTexture(uv, 0)));
        return new BlockElement(from, to, faces, null, true);
    }
}
