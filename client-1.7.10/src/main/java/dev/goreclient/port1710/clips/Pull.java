package dev.goreclient.port1710.clips;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.Deque;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL32;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import org.lwjgl.opengl.GLContext;

/**
 * Brings pictures from the graphics card to memory while it already draws the next ones. Waiting for each one right away
 * costs more time than drawing it.
 */
final class Pull {
    private static final int AHEAD = 3;
    private final int width, height, size;
    private final boolean later;
    private final int[] stores = new int[AHEAD];
    private final long[] done = new long[AHEAD];
    private final boolean fences;
    private final Deque<Object> with = new ArrayDeque<>();
    private int first, count;

    Pull(int width, int height) {
        this.width = width; this.height = height;
        size = width * height * 4;
        later = GLContext.getCapabilities().OpenGL21;
        fences = later && GLContext.getCapabilities().OpenGL32 && Fence.fine;
        if (!later) return;
        for (int i = 0; i < AHEAD; i++) {
            stores[i] = GL15.glGenBuffers();
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, stores[i]);
            GL15.glBufferData(GL21.GL_PIXEL_PACK_BUFFER, size, GL15.GL_STREAM_READ);
        }
        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
    }
    /** Whether the oldest one has to be taken before the next can come. */
    boolean full() { return count == (later ? AHEAD : 1); }
    boolean empty() { return count == 0; }
    /** Starts to bring what is bound for reading. note: comes back with it. */
    private ByteBuffer now;
    void start(Object note, ByteBuffer direct) {
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        if (later) {
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, stores[(first + count) % AHEAD]);
            GL11.glReadPixels(0, 0, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, 0L);
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
            if (fences) { done[(first + count) % AHEAD] = Fence.set(); GL11.glFlush(); }
        } else { direct.clear(); GL11.glReadPixels(0, 0, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, direct); now = direct; }
        with.add(note);
        count++;
    }
    boolean needsRoom() { return !later; }
    /** The oldest picture. Returns what was said about it. */
    Object take(ByteBuffer into) {
        if (later) {
            into.clear();
            into.limit(size);
            // Asks again and again. The driver would sleep, and Windows wakes it up to 15 ms too late.
            if (fences && done[first] != 0) {
                long end = System.nanoTime() + 5_000_000_000L;
                while (!Fence.passed(done[first]) && System.nanoTime() < end) Thread.yield();
                Fence.drop(done[first]);
                done[first] = 0;
            }
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, stores[first]);
            GL15.glGetBufferSubData(GL21.GL_PIXEL_PACK_BUFFER, 0L, into);
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
            first = (first + 1) % AHEAD;
        }
        count--;
        return with.remove();
    }
    ByteBuffer direct() { ByteBuffer b = now; now = null; return b; }
    void close() { if (later) for (int i = 0; i < AHEAD; i++) { GL15.glDeleteBuffers(stores[i]); if (done[i] != 0) Fence.drop(done[i]); } }

    /** The game is built against LWJGL 2 and runs on 3, where a fence is only a number. */
    private static final class Fence {
        static final boolean fine;
        private static MethodHandle set, ask, drop;
        static {
            boolean got = false;
            try {
                MethodHandles.Lookup l = MethodHandles.publicLookup();
                set = l.findStatic(GL32.class, "glFenceSync", MethodType.methodType(long.class, int.class, int.class));
                ask = l.findStatic(GL32.class, "glClientWaitSync", MethodType.methodType(int.class, long.class, int.class, long.class));
                drop = l.findStatic(GL32.class, "glDeleteSync", MethodType.methodType(void.class, long.class));
                got = true;
            } catch (ReflectiveOperationException | LinkageError other) { /* the driver waits then */ }
            fine = got;
        }
        static long set() { try { return (long) set.invokeExact(0x9117, 0); } catch (Throwable odd) { return 0; } }
        static boolean passed(long fence) { try { return (int) ask.invokeExact(fence, 1, 1L) != 0x911B; } catch (Throwable odd) { return true; } }
        static void drop(long fence) { try { drop.invokeExact(fence); } catch (Throwable odd) { /* it goes with the game */ } }
    }
}
