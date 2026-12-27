package gg.gore.client.performance.p05;

/** Exact little-endian POSITION_TEX_COLOR quad for the owned bitmap HUD stream. */
public final strictfp class GlyphQuad {
    public static final int INTS = 24;
    private GlyphQuad() {}

    public static void pack(int[] out, int index, int advance, float x, float y,
            float r, float g, float b, float a, double ox, double oy, double oz) {
        float left = (index % 16) * 8;
        float top = (index / 16) * 8;
        float width = advance - 0.01f - 1.0f;
        float height = 7.99f;
        int color = ((int) (r*255f) & 255) | (((int) (g*255f) & 255) << 8)
                | (((int) (b*255f) & 255) << 16) | (((int) (a*255f) & 255) << 24);
        vertex(out, 0, x, y, left, top, color, ox, oy, oz);
        vertex(out, 6, x, y+height, left, top+height, color, ox, oy, oz);
        vertex(out, 12, x+width, y+height, left+width, top+height, color, ox, oy, oz);
        vertex(out, 18, x+width, y, left+width, top, color, ox, oy, oz);
    }

    private static void vertex(int[] out, int i, float x, float y, float u, float v,
            int color, double ox, double oy, double oz) {
        out[i] = Float.floatToRawIntBits((float) ((double) x + ox));
        out[i+1] = Float.floatToRawIntBits((float) ((double) y + oy));
        out[i+2] = Float.floatToRawIntBits((float) (0.0d + oz));
        out[i+3] = Float.floatToRawIntBits(u/128f);
        out[i+4] = Float.floatToRawIntBits(v/128f);
        out[i+5] = color;
    }
}
