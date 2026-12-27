package dev.goreclient.port1710.boot;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import org.lwjgl.opengl.Display;

/**
 * Proves the calling thread owns the game window's GL context before a boot draw.
 *
 * LWJGL2 answers through Display.isCurrent. Pylon's SDL drawable reports a constant
 * false there, so under Pylon the proof is SDL's own per-thread binding: a nonzero
 * current context whose current window is Pylon's window. Anything else is not current.
 */
public final class CurrentContext {
    private static final String PYLON_DISPLAY = "pl.tomgirl.pylon.window.DisplaySdl";
    private static final String SDL_VIDEO = "org.lwjgl.sdl.SDLVideo";
    private static Pylon pylon;
    private static boolean resolved;

    private CurrentContext() {}

    /** Returns null when the calling thread is current on the game window, else a short stable reason. */
    public static String check() {
        try {
            if (!Display.isCreated()) return "display_not_created";
            // The Vulkan engine has no GL context: SDL would answer "no context", yet the game thread may always draw.
            if (Boolean.getBoolean("gore.vulkan")) return null;
            Pylon sdl = pylon();
            if (sdl == null) return Display.isCurrent() ? null : "not_current";
            return sdl.check();
        } catch (Exception | LinkageError unavailable) {
            return "context_query_failed";
        }
    }

    private static synchronized Pylon pylon() {
        if (!resolved) {
            resolved = true;
            pylon = Pylon.resolve(Display.class.getClassLoader());
        }
        return pylon;
    }

    private static final class Pylon {
        private final MethodHandle instance, handle, currentWindow, currentContext;

        private Pylon(MethodHandle instance, MethodHandle handle, MethodHandle currentWindow, MethodHandle currentContext) {
            this.instance = instance; this.handle = handle;
            this.currentWindow = currentWindow; this.currentContext = currentContext;
        }

        static Pylon resolve(ClassLoader loader) {
            final Class<?> display;
            try { display = Class.forName(PYLON_DISPLAY, false, loader); }
            catch (ClassNotFoundException | LinkageError standardLwjgl) { return null; }
            try {
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                Class<?> video = Class.forName(SDL_VIDEO, true, loader);
                return new Pylon(
                    lookup.findStatic(display, "instance", MethodType.methodType(display)),
                    lookup.findVirtual(display, "getHandle", MethodType.methodType(long.class)),
                    lookup.findStatic(video, "SDL_GL_GetCurrentWindow", MethodType.methodType(long.class)),
                    lookup.findStatic(video, "SDL_GL_GetCurrentContext", MethodType.methodType(long.class)));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError changedPylon) {
                // Pylon is present but not the binding we verified: fail closed.
                return new Pylon(null, null, null, null);
            }
        }

        String check() throws Exception {
            if (instance == null) return "pylon_api_changed";
            try {
                Object sdl = instance.invoke();
                if (sdl == null) return "pylon_no_display";
                long window = (long) handle.invoke(sdl);
                if (window == 0L) return "pylon_no_window";
                if ((long) currentContext.invoke() == 0L) return "pylon_no_context";
                if ((long) currentWindow.invoke() != window) return "pylon_other_window";
                return null;
            } catch (Exception | Error rethrown) {
                throw rethrown;
            } catch (Throwable unexpected) {
                return "context_query_failed";
            }
        }
    }
}
