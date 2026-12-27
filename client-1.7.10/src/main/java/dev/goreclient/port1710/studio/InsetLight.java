package dev.goreclient.port1710.studio;

import net.minecraft.block.Block;
import net.minecraft.world.WorldView;
import net.minecraft.client.render.texture.Sprite;

/** One scratch buffer per owning block renderer; nothing stored globally. */
public final class InsetLight {
    public interface Probe {
        void gore1710$sample(InsetLight target, WorldView source, Sprite sprite,
                            Block block, int x, int y, int z, float r, float g, float b,
                            double x0, double y0, double z0, double x1, double y1, double z1);
    }
    public final float[] color = new float[12];
    public final int[] light = new int[4];
    public int face;
    public boolean captured;

    // DOWN, UP, NORTH, SOUTH, WEST, EAST. A RenderBlocks face is on one
    // exact side of the box, not its midpoint. Never extrapolate multipart bounds.
    public static float weight(int face, double x0, double y0, double z0,
                               double x1, double y1, double z1) {
        if (!(x0 >= 0 && y0 >= 0 && z0 >= 0 && x1 <= 1 && y1 <= 1 && z1 <= 1
                && x0 <= x1 && y0 <= y1 && z0 <= z1)) return 0;
        double p;
        switch (face) {
            case 0: p=y0; break;
            case 1: p=y1; break;
            case 2: p=z0; break;
            case 3: p=z1; break;
            case 4: p=x0; break;
            case 5: p=x1; break;
            default: return 0;
        }
        return p <= .0001 || p >= .9999 ? 0f : (float)((face & 1)==0 ? 1-p : p);
    }

    public static float blend(float inside, float outside, float weight) {
        return inside + (outside - inside) * weight;
    }

    public static int blendLight(int inside, int outside, float weight) {
        if (inside == outside || weight == 0f) return inside;
        if (weight == 1f) return outside;
        int sky = Math.round(blend((inside >>> 16) & 255, (outside >>> 16) & 255, weight));
        int block = Math.round(blend(inside & 255, outside & 255, weight));
        return sky << 16 | block;
    }
}
