package gg.gore.client.performance;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Properties;

/** Startup-only graphics choices that must be available before Minecraft.init. */
public final class GraphicsStartup {
    public static final String FANCY_CLOUD_REPLAY = "fancyCloudReplay";
    public static final String ENHANCED_AO = "insetSmoothLighting";
    private static final String QA = "gore.qa.";
    private static final String PERFORMANCE = "gore.performance.";
    private static final boolean MANAGED_PLAY = Boolean.getBoolean("gore.graphics.managedPlay")
        && !Boolean.getBoolean(PERFORMANCE + "isolated");

    private static final class Initial {
        static final Properties SETTINGS = read();
        private static Properties read() {
            Properties result = new Properties();
            java.nio.file.Path file = Paths.get("gore-performance.properties");
            if (Files.isRegularFile(file)) {
                try (InputStream in = Files.newInputStream(file)) {
                    result.load(in);
                } catch (IOException | IllegalArgumentException error) {
                    // Same fallback as RenderOptions. Do not use a partially read file.
                    result.clear();
                }
            }
            return result;
        }
    }

    public static boolean requested(String feature) {
        return resolve(feature, MANAGED_PLAY, System.getProperty(QA + feature),
            Boolean.getBoolean(QA + feature + ".forceOff") || Boolean.getBoolean(PERFORMANCE + feature + ".forceOff"),
            MANAGED_PLAY ? Initial.SETTINGS : null);
    }

    static boolean resolve(String feature, boolean managedPlay, String qa, boolean forceOff, Properties settings) {
        if ((!FANCY_CLOUD_REPLAY.equals(feature) && !ENHANCED_AO.equals(feature)) || forceOff) return false;
        if (qa != null) return Boolean.parseBoolean(qa);
        return managedPlay && Boolean.parseBoolean(settings.getProperty(feature, "true"));
    }

    private GraphicsStartup() {}
}
