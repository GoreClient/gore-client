package gg.gore.client.performance;

/** Extra depth interpolation for ordinary, axis-parallel AO faces. */
public final class InsetSmoothLighting {
    private static final float EDGE_EPSILON = .0001f;
    private InsetSmoothLighting() {}

    // Direction IDs are vanilla DOWN, UP, NORTH, SOUTH, WEST, EAST.
    // The first six shape entries contain min/max per axis, not inverted values.
    public static float adjacentWeight(float[] shape, int direction) {
        if (shape == null || shape.length < 6 || direction < 0 || direction >= 6) return 0f;
        for (int i = 0; i < 6; i++) {
            if (!Float.isFinite(shape[i]) || shape[i] < 0f || shape[i] > 1f) return 0f;
        }
        int axis = direction & ~1;
        float lo = shape[axis], hi = shape[axis + 1];
        if (hi < lo || hi - lo > EDGE_EPSILON || lo <= EDGE_EPSILON || hi >= 1f - EDGE_EPSILON) return 0f;
        float coordinate = (hi + lo) * .5f;
        return (direction & 1) == 0 ? 1f - coordinate : coordinate;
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
