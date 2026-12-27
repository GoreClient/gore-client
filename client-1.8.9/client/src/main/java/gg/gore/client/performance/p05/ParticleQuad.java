package gg.gore.client.performance.p05;

/** Little-endian PARTICLE stream: POSITION, UV0, RGBA bytes, UV1 shorts. */
public final strictfp class ParticleQuad {
    public static final int INTS = 28;

    private ParticleQuad() {}

    public static void pack(int[] output, float x, float y, float z, float size,
            float rightX, float upY, float rightZ, float upX, float upZ,
            float u0, float u1, float v0, float v1, float r, float g, float b, float a,
            int light, double ox, double oy, double oz) {
        float s = 0.1f * size;
        float rx = rightX * s, ry = upY * s, rz = rightZ * s;
        float ux = upX * s, uz = upZ * s;
        int color = ((int) (r * 255f) & 255) | (((int) (g * 255f) & 255) << 8)
                | (((int) (b * 255f) & 255) << 16) | (((int) (a * 255f) & 255) << 24);
        vertex(output, 0, x-rx-ux, y-ry, z-rz-uz, u1, v1, color, light, ox, oy, oz);
        vertex(output, 7, x-rx+ux, y+ry, z-rz+uz, u1, v0, color, light, ox, oy, oz);
        vertex(output, 14, x+rx+ux, y+ry, z+rz+uz, u0, v0, color, light, ox, oy, oz);
        vertex(output, 21, x+rx-ux, y-ry, z+rz-uz, u0, v1, color, light, ox, oy, oz);
    }

    private static void vertex(int[] out, int i, float x, float y, float z, float u, float v,
            int color, int light, double ox, double oy, double oz) {
        out[i] = Float.floatToRawIntBits((float) ((double) x + ox));
        out[i+1] = Float.floatToRawIntBits((float) ((double) y + oy));
        out[i+2] = Float.floatToRawIntBits((float) ((double) z + oz));
        out[i+3] = Float.floatToRawIntBits(u);
        out[i+4] = Float.floatToRawIntBits(v);
        out[i+5] = color;
        // BufferBuilder.texture(high, low) writes low then high in UV1.
        out[i+6] = light;
    }
}
