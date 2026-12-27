package gg.gore.client.performance;

import java.lang.invoke.MethodHandle;
import java.nio.ByteBuffer;
import java.util.IdentityHashMap;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.VertexFormat;
import net.minecraft.client.render.vertex.VertexFormatElement;

/** What the game builds in its own vertex buffer (sky, particles, weather, HUD, menus) goes to the Vulkan engine in one call. */
public final class Streams {
    private static final MethodHandle STREAM = Boolean.getBoolean("gore.performance.nativeStreams.forceOff") ? null
            : NativeParts.find("stream", boolean.class, int.class, ByteBuffer.class, int.class, int.class, long.class);
    public static final boolean ON = STREAM != null;
    private static final IdentityHashMap<VertexFormat, long[]> KNOWN = new IdentityHashMap<>();

    private Streams() {}

    /** False: not drawn, the game has to do it. */
    public static boolean draw(BufferBuilder buffer) {
        VertexFormat format = buffer.getFormat();
        int stride = format.getVertexSize();
        long[] known = KNOWN.get(format);
        if (known == null || known[1] != stride) {
            if (KNOWN.size() > 256) KNOWN.clear();
            KNOWN.put(format, known = new long[] { layout(format), stride });
        }
        if (known[0] == 0) return false;
        try {
            return (boolean) STREAM.invokeExact(buffer.getDrawMode(), buffer.getBuffer(), buffer.getVertexCount(), stride, known[0]);
        } catch (Throwable t) {
            throw NativeParts.thrown(t);
        }
    }

    /** See Models.stream; 0 when something in it is unusual. */
    private static long layout(VertexFormat format) {
        long all = 0;
        for (int i = 0; i < format.getElementCount(); i++) {
            VertexFormatElement part = format.getElement(i);
            int at = format.getOffset(i), type = part.getType().getGlCode(), count = part.getCount(), slot, kind;
            if (at > 255) return 0;
            if (part.isPosition()) { slot = 0; kind = type == 0x1406 && count == 3 ? 1 : 0; }
            else if (format.hasColor() && at == format.getColorOffset()) { slot = 1; kind = type == 0x1401 && count == 4 ? 3 : 0; }
            else if (format.hasNormal() && at == format.getNormalOffset()) { slot = 4; kind = type == 0x1400 && count == 3 ? 4 : 0; }
            else if (format.hasUv(0) && at == format.getUvOffset(0)) { slot = 2; kind = type == 0x1406 && count == 2 ? 2 : 0; }
            else if (format.hasUv(1) && at == format.getUvOffset(1)) { slot = 3; kind = type == 0x1402 && count == 2 ? 5 : 0; }
            else continue; // the game leaves these out too
            if (kind == 0) return 0;
            all |= (long) (kind | at << 4) << slot * 12;
        }
        return (all & 15) == 0 ? 0 : all;
    }
}
