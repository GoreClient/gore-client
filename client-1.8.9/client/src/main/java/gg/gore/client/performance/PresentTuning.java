package gg.gore.client.performance;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Presentation tuning for pylon's SDL window (reached by reflection: pylon is not on the compile classpath).
 * <ul>
 * <li>Exclusive fullscreen: pylon defaults to borderless "desktop" fullscreen, which Windows still composites with a
 * full-screen copy every frame. Off with -Dgore.present.exclusive=false.</li>
 * <li>Opaque alpha fill: pylon clears the window's alpha channel before every swap on Windows. Fullscreen output
 * ignores alpha. Back on with -Dgore.present.opaqueAlpha=true.</li>
 * </ul>
 */
public final class PresentTuning {
    private PresentTuning() {}

    public static void apply(boolean fullscreen) {
        try {
            Class<?> sdl = Class.forName("pl.tomgirl.pylon.window.DisplaySdl");
            Object display = sdl.getMethod("instance").invoke(null);
            boolean keepAlpha = Boolean.getBoolean("gore.present.opaqueAlpha") || !RenderOptions.Startup.NO_ALPHA_FILL.enabled();
            if (!keepAlpha) {
                Method surfaceGetter = sdl.getDeclaredMethod("requireSurface");
                surfaceGetter.setAccessible(true);
                Object surface = surfaceGetter.invoke(display);
                Field alpha = surface.getClass().getDeclaredField("forceOpaqueAlpha");
                alpha.setAccessible(true);
                alpha.setBoolean(surface, false);
            }
            // On a Mac this would take the whole screen away. The normal way gives the game a desktop of its own.
            if (!gg.gore.menu.PackFolders.MAC && RenderOptions.Startup.EXCLUSIVE.enabled() && !"false".equals(System.getProperty("gore.present.exclusive"))) {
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
