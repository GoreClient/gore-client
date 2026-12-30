package dev.goreclient.port1710.studio;

import java.lang.ref.WeakReference;
import java.util.function.IntConsumer;

/** Render-thread-owned texture names and non-owning world/camera identity. No GL calls here. */
final class MotionHistory {
    int front, back, width, height;
    private Thread owner;
    private WeakReference<Object> generation = new WeakReference<>(null);
    private WeakReference<Object> world = new WeakReference<>(null);
    private WeakReference<Object> camera = new WeakReference<>(null);

    boolean claim(Object currentGeneration) {
        if (currentGeneration == null || owner != null && owner != Thread.currentThread()) return false;
        if (generation.get() != currentGeneration) {
            // A name from a previous context may already refer to a different texture
            // in the current one. Forget it, never delete it in the new context.
            front = back = width = height = 0;
            forgetSubjects();
            generation = new WeakReference<>(currentGeneration);
        }
        owner = Thread.currentThread();
        return true;
    }

    boolean onOwner() { return owner == Thread.currentThread(); }
    boolean hasTextures() { return front != 0 || back != 0; }

    boolean matches(Object w, Object c) {
        return w != null && c != null && world.get() == w && camera.get() == c;
    }

    void remember(Object w, Object c) {
        if (!onOwner()) return;
        if (world.get() != w) world = new WeakReference<>(w);
        if (camera.get() != c) camera = new WeakReference<>(c);
    }

    private void forgetSubjects() { world.clear(); camera.clear(); }

    boolean resetSize(int w, int h, Object currentGeneration, IntConsumer delete) {
        if (!owns(currentGeneration) || w <= 0 || h <= 0) return false;
        if (front != 0 && width == w && height == h) return false;
        retireBoth(delete);
        width = w;
        height = h;
        return true;
    }

    /** The next {@link #resetSize} starts over, whatever the size. */
    void idleSize() { width = height = 0; }

    void dropBack(Object currentGeneration, IntConsumer delete) {
        if (!owns(currentGeneration) || back == 0) return;
        int discard = back;
        back = 0;
        if (discard != front) delete.accept(discard);
    }

    /**
     * A null token means no current GL context; forget the subjects immediately,
     * but keep the names for a later valid same-context call. A different valid
     * generation retires the names without calling GL.
     */
    void idle(Object currentGeneration, IntConsumer delete) {
        if (!onOwner()) return;
        forgetSubjects();
        if (currentGeneration == null) return;
        try {
            if (owns(currentGeneration)) retireBoth(delete);
            else front = back = width = height = 0;
        } finally {
            generation.clear();
            owner = null;
        }
    }

    private boolean owns(Object token) {
        return onOwner() && token != null && generation.get() == token;
    }

    private void retireBoth(IntConsumer delete) {
        // Clear first so neither retries nor a later generation can double-delete.
        int a = front, b = back;
        front = back = width = height = 0;
        forgetSubjects();
        try { if (a != 0) delete.accept(a); }
        finally { if (b != 0 && b != a) delete.accept(b); }
    }
}
