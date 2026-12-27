package gg.gore.client.performance;

import gg.gore.client.mixin.ParticleBufferAccess;
import java.nio.IntBuffer;
import net.minecraft.client.render.vertex.BufferBuilder;

public final class BulkVertices {
    private BulkVertices() {}

    /** Adds finished vertices in one copy, however many calls made them. */
    public static void append(BufferBuilder buffer, int[] data, int length, int intsPerVertex) {
        ParticleBufferAccess access = (ParticleBufferAccess) buffer;
        int count = buffer.getVertexCount();
        IntBuffer ints = access.gore$p05Ints();
        int kept = ints.position();
        ints.position(count * intsPerVertex);
        access.gore$grow(length + intsPerVertex);
        ints = access.gore$p05Ints();
        ints.put(data, 0, length);
        ints.position(kept);
        access.gore$vertexCount(count + length / intsPerVertex);
    }
}
