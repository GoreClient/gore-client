package dev.goreclient.port1710.performance;

import java.lang.invoke.MethodHandle;
import java.nio.ByteBuffer;

/** What the game builds in its Tesselator (sky, particles, weather, HUD, menus) goes to the Vulkan engine in one call. */
public final class Streams {
    private static final MethodHandle STREAM = Boolean.getBoolean("gore.performance.nativeStreams.forceOff") ? null
            : NativeParts.find("stream", boolean.class, int.class, ByteBuffer.class, int.class, int.class, long.class);
    public static final boolean ON = STREAM != null;

    private Streams() {}

    /** The Tesselator's one kind of vertex, 32 bytes. False: not drawn, the game has to do it. */
    public static boolean draw(int mode, ByteBuffer from, int count, boolean color, boolean picture, boolean light, boolean direction) {
        long what = 1 | (color ? (3L | 20 << 4) << 12 : 0) | (picture ? (2L | 12 << 4) << 24 : 0) | (light ? (5L | 28 << 4) << 36 : 0) | (direction ? (4L | 24 << 4) << 48 : 0);
        try {
            return (boolean) STREAM.invokeExact(mode, from, count, 32, what);
        } catch (Throwable t) {
            throw NativeParts.thrown(t);
        }
    }
}
