package gg.gore.client.performance;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.VertexFormat;

/** ENTITY vertices with signed, normalized bytes for CPU-rotated face normals. */
final class EntityVertexWriter {
    static final int INTS = 6;
    static final int QUAD_INTS = 4 * INTS;

    static boolean compatible(BufferBuilder buffer) {
        return buffer.getDrawMode() == 7 && compatibleLayout(buffer.getFormat());
    }

    static boolean compatibleLayout(VertexFormat f) {
        return f == DefaultVertexFormat.ENTITY && f.getIntSize() == INTS && f.getElementCount() == 4
                && f.getElement(0) == DefaultVertexFormat.POSITION_ELEMENT
                && f.getElement(1) == DefaultVertexFormat.UV0_ELEMENT
                && f.getElement(2) == DefaultVertexFormat.NORMAL_ELEMENT
                && f.getElement(3) == DefaultVertexFormat.PADDING_ELEMENT
                && f.getVertexSize() == 24 && f.getNormalOffset() == 20;
    }

    static boolean fits(BufferBuilder buffer, IntBuffer ints) {
        return ((long) buffer.getVertexCount() + 5) * INTS <= ints.limit()
                && ints.remaining() >= QUAD_INTS;
    }

    static void pack(int[] quad, int vertex, int padding, double x, double y, double z,
            float u, float v, int normalBytes, double ox, double oy, double oz) {
        int i = vertex * INTS;
        quad[i] = Float.floatToRawIntBits((float) (x + ox));
        quad[i + 1] = Float.floatToRawIntBits((float) (y + oy));
        quad[i + 2] = Float.floatToRawIntBits((float) (z + oz));
        quad[i + 3] = Float.floatToRawIntBits(u);
        quad[i + 4] = Float.floatToRawIntBits(v);
        quad[i + 5] = (padding & 0xff000000) | normalBytes;
    }

    // Unlike a display list, LiveModelBatch has already rotated each box on the CPU.
    // Casting first would turn almost every non-axis-aligned normal into (0,0,0).
    static int normalBytes(float x, float y, float z) {
        return component(x) | component(y) << 8 | component(z) << 16;
    }

    private static int component(float value) {
        if (!Float.isFinite(value)) return 0;
        if (value >= 1f) return 127;
        if (value <= -1f) return 129; // signed -127
        return (int) (value * 127f + (value < 0f ? -0.5f : 0.5f)) & 255;
    }

    // 1.8.9 BufferBuilder.normal advances the element cursor but truncates before
    // scaling. Replace only XYZ, never the adjacent padding or the buffer position.
    // Read the current buffer before nextVertex(), which may grow and replace it.
    static void correctNormal(BufferBuilder vertices, int normalBytes) {
        ByteBuffer buffer = vertices.getBuffer();
        int offset = vertices.getVertexCount() * 24 + 20;
        buffer.put(offset, (byte) normalBytes);
        buffer.put(offset + 1, (byte) (normalBytes >>> 8));
        buffer.put(offset + 2, (byte) (normalBytes >>> 16));
    }

    static void append(BufferBuilder buffer, IntBuffer ints, int[] quad) {
        int position = ints.position();
        buffer.vertices(quad);
        ints.position(position);
    }
}
