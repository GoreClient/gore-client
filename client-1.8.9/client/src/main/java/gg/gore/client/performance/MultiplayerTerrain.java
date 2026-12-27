package gg.gore.client.performance;

import java.lang.reflect.InvocationTargetException;

/** One-time compatibility adjustment for a remote 1.8.9 world. */
public final class MultiplayerTerrain {
    private MultiplayerTerrain() {}

    public static void configure(Object world, boolean integrated) {
        if (integrated || world == null) return;
        // Celeritas is optional on Java 8. Resolve its existing tracker through the
        // public, unmapped extension; do not create a second queue or load chunks.
        try {
            Class<?> holder = Class.forName("org.embeddedt.embeddium.impl.render.chunk.map.ChunkTrackerHolder",
                    false, MultiplayerTerrain.class.getClassLoader());
            if (!holder.isInstance(world)) return;
            Object tracker = holder.getMethod("sodium$getTracker").invoke(world);
            // A server need not send an eight-column halo around an arena. The
            // stock 1.8.9 single/bulk receive and unload paths call notifyRegionChanged,
            // which expands the dirty area by one block and remeshes both border faces.
            tracker.getClass().getMethod("setRequiredNeighborRadius", int.class).invoke(tracker, 0);
        } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException unavailable) {
            // Vanilla/other renderer: do not change its chunk admission policy.
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Error) throw (Error) cause;
            if (cause instanceof RuntimeException) throw (RuntimeException) cause;
            throw new IllegalStateException("Could not initialize the multiplayer terrain tracker", cause);
        }
    }
}
