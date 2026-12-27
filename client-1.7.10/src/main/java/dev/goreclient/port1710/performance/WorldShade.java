package dev.goreclient.port1710.performance;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Talks to the renderer's in-place vignette (absent in other renderers, then every call is a no-op).
 * Drawing in the world with raw GL state must call {@link #sync()} after setting it and again after restoring it.
 */
public final class WorldShade {
    private static final MethodHandle ALLOW = find("allow", void.class, boolean.class), SYNC = find("sync", void.class), HOLD = find("hold", void.class, boolean.class);
    private static final MethodHandle CLEAR = find("clear", boolean.class, float.class, float.class, float.class);

    private WorldShade() {}

    private static MethodHandle find(String name, Class<?> result, Class<?>... args) {
        try {
            return MethodHandles.publicLookup().findStatic(Class.forName("org.taumc.velox.fullscreen.ShadedVignette"),
                name, MethodType.methodType(result, args));
        } catch (ReflectiveOperationException | LinkageError absent) {
            return null;
        }
    }

    /** Before each frame: false while something reads or recolours the finished world before the HUD. */
    public static void allow(boolean value) {
        if (ALLOW == null) return;
        try { ALLOW.invokeExact(value); } catch (Throwable failure) { throw new IllegalStateException(failure); }
    }

    /** Fills the window with a darkened background. False if the vignette is not applied in place: clear it instead. */
    public static boolean clear(float red, float green, float blue) {
        if (CLEAR == null) return false;
        try { return (boolean) CLEAR.invokeExact(red, green, blue); } catch (Throwable failure) { throw new IllegalStateException(failure); }
    }

    public static void sync() {
        if (SYNC == null) return;
        try { SYNC.invokeExact(); } catch (Throwable failure) { throw new IllegalStateException(failure); }
    }

    /** Around display list compilation, so no uniform changes are recorded. */
    public static void hold(boolean on) {
        if (HOLD == null) return;
        try { HOLD.invokeExact(on); } catch (Throwable failure) { throw new IllegalStateException(failure); }
    }
}
