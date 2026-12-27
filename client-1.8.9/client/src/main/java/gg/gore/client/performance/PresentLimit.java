package gg.gore.client.performance;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.Display;

/** Ends frames through the renderer's PresentLimiter (-Dvelox.presentCap) where it applies, otherwise as vanilla does. */
public final class PresentLimit {
    private static final MethodHandle FRAME, PRESENTED, STOP;

    static {
        MethodHandle frame = null, presented = null, stop = null;
        if (Integer.getInteger("velox.presentCap", 0) > 0) {
            try {
                Class<?> limiter = Class.forName("org.taumc.velox.present.PresentLimiter");
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                frame = lookup.findStatic(limiter, "frame", MethodType.methodType(boolean.class, boolean.class, int.class, int.class));
                presented = lookup.findStatic(limiter, "presented", MethodType.methodType(void.class, boolean.class, int.class, int.class));
                stop = lookup.findStatic(limiter, "stop", MethodType.methodType(void.class));
            } catch (ReflectiveOperationException | LinkageError absent) {
                frame = null; // another renderer
            }
        }
        FRAME = frame;
        PRESENTED = presented;
        STOP = stop;
    }

    private PresentLimit() {}

    public static void update(Minecraft game) {
        if (FRAME == null) {
            Display.update();
            return;
        }
        // With VSync or a frame limit the swap isn't what holds the game back. Post effects use their own buffer.
        boolean allowed = game.world != null && !game.options.vsync && game.options.fpsLimit == FrameCap.UNLIMITED
            && !game.options.fboEnable && !game.options.anaglyph && Display.isActive();
        try {
            if ((boolean) FRAME.invokeExact(allowed, game.width, game.height)) {
                Display.processMessages();
            } else {
                Display.update();
                PRESENTED.invokeExact(allowed, game.width, game.height);
            }
        } catch (Throwable failure) {
            throw new IllegalStateException(failure);
        }
    }

    /** Before the window or the context goes away or changes mode. */
    public static void stop() {
        if (FRAME == null) return;
        try { STOP.invokeExact(); } catch (Throwable failure) { throw new IllegalStateException(failure); }
    }
}
