package dev.goreclient.port1710.performance;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * Vulkan or OpenGL. The launcher reads the saved choice before it starts the game, so a new one counts from the next start.
 * It says what it has started with -Dgore.vulkan; without that there is nothing to choose. The engine sets the property to
 * false, and gore.vulkan.failed to the reason, when this PC cannot run it.
 */
public final class GraphicsChoice {
    private static boolean chosen;
    private static boolean unsaved;

    private GraphicsChoice() {}

    public static boolean offered() {
        return System.getProperty("gore.vulkan") != null;
    }

    private static boolean running() {
        return Boolean.getBoolean("gore.vulkan");
    }

    private static boolean failed() {
        return !chosen && RenderOptions.vulkan() && !running() && System.getProperty("gore.vulkan.failed") != null;
    }

    public static String label() {
        boolean vulkan = RenderOptions.vulkan();
        if (vulkan == running() || failed()) return "Renderer: " + (running() ? "Vulkan" : "OpenGL");
        return (vulkan ? "Vulkan" : "OpenGL") + " on restart";
    }

    public static String tip() {
        if (unsaved) return "Could not save this choice. Try again.";
        if (failed()) return "Vulkan could not start on this PC, so the game uses OpenGL.";
        if (RenderOptions.vulkan() != running()) return "Close and start the game again to switch to " + (running() ? "OpenGL." : "Vulkan.");
        return running() ? "Vulkan gives the most FPS. Choose OpenGL if something looks wrong." : "Vulkan gives more FPS than OpenGL.";
    }

    public static void toggle() {
        boolean vulkan = !RenderOptions.vulkan();
        unsaved = false;
        try {
            RenderOptions.vulkan(vulkan);
            chosen = true;
            // Chosen again after bad starts: try again now, not after a day.
            String guard = System.getProperty("gore.vulkan.guard");
            if (vulkan && !running() && guard != null) Files.deleteIfExists(Paths.get(guard));
        } catch (IOException | RuntimeException error) {
            unsaved = RenderOptions.vulkan() != vulkan;
            System.err.println("[Gore] graphics choice: " + error);
        }
    }
}
