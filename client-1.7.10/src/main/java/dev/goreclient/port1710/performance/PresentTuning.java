package dev.goreclient.port1710.performance;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * The 1.8.9 client's presentation settings for Pylon's window (by reflection: Pylon is not on the compile classpath).
 * Exclusive fullscreen avoids the desktop's extra full-screen copy; off with -Dgore.present.exclusive=false.
 * Clearing the window's alpha before every swap is not needed; back on with -Dgore.present.opaqueAlpha=true.
 */
public final class PresentTuning {
    private PresentTuning() {}

    public static void apply(boolean fullscreen) {
        try {
            Class<?> sdl = Class.forName("pl.tomgirl.pylon.window.DisplaySdl");
            Object display = sdl.getMethod("instance").invoke(null);
            boolean keepAlpha = Boolean.getBoolean("gore.present.opaqueAlpha");
            if (!keepAlpha) {
                Method getter = sdl.getDeclaredMethod("requireSurface");
                getter.setAccessible(true);
                Object surface = getter.invoke(display);
                Field alpha = surface.getClass().getDeclaredField("forceOpaqueAlpha");
                alpha.setAccessible(true);
                alpha.setBoolean(surface, false);
            }
            // On a Mac this would take the whole screen away. The normal way gives the game a desktop of its own.
            if (!gg.gore.menu.PackFolders.MAC && !"false".equals(System.getProperty("gore.present.exclusive"))) {
                sdl.getMethod("setExclusiveFullscreen", boolean.class).invoke(display, true);
                if (fullscreen) sdl.getMethod("setFullscreen", boolean.class).invoke(display, true);
            }
            System.out.println("event=gore_present exclusive=" + sdl.getMethod("isExclusiveFullscreen").invoke(display)
                + " opaqueAlpha=" + keepAlpha);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            System.out.println("event=gore_present_failed " + failure);
        }
    }
}
