package dev.goreclient.port1710.performance;

import dev.goreclient.port1710.guard.PortFolders;
import dev.goreclient.port1710.guard.ProtectedProperties;
import dev.goreclient.port1710.studio.StudioConfig;
import java.io.IOException;
import java.util.Properties;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;

/** The live performance switches of the 1.8.9 client that also apply to this version. */
public final class RenderOptions {
    /** The same name as in 1.8.9: the launcher reads it and keeps both versions alike. */
    private static final String VULKAN = "startup.vulkan";
    private static final String CHUNK_FADE = "gore.performance.chunkFade";
    private static final ProtectedProperties store = new ProtectedProperties(
        () -> PortFolders.config("performance.properties"), 64 * 1024, "performance.properties");
    // Velox keeps the section timestamps and the fade uniforms. Both classes read the duration below.
    private static final boolean FADE_RENDERER =
        hasClass("org/taumc/celeritas/impl/render/terrain/StableSolids")
        && hasClass("org/embeddedt/embeddium/impl/render/chunk/shader/ChunkShaderOptions")
        && hasClass("org/embeddedt/embeddium/impl/render/chunk/shader/DefaultChunkShaderInterface");
    private static Properties saved = new Properties();
    private static volatile int fadeMs;
    private static final String WORLD_SCALE = "worldScale", TALL_GRASS = "tallGrass";
    private static int worldScale = 100, tallGrass = 100;

    public enum Feature {
        HUD("HUD batching", "hudBatching"),
        BLOCK_ENTITIES("Block entity culling", "blockEntityCulling"),
        LEAVES("Fast foliage", "fastLeaves"),
        SHADOWS("Distant shadow cutoff", "distantShadows"),
        PARTICLES("Ambient particle limit", "ambientParticles"),
        DEFER_SKY("Depth-tested sky", "deferredSky"),
        SINGLE_CLEAR("Trim duplicate clears", "singleClear"),
        SKIP_GL_ERRORS("Skip repeated GL error checks", "skipGlErrors");

        public final String label;
        private final String key;
        private volatile boolean enabled = true;

        Feature(String label, String key) {
            this.label = label;
            this.key = key;
        }

        public boolean enabled() { return enabled; }
        public boolean available() { return !store.readOnly(); }
    }

    private RenderOptions() {}

    private static boolean hasClass(String path) {
        return RenderOptions.class.getClassLoader().getResource(path + ".class") != null;
    }

    /** Once at startup, after the Studio settings and before the first world. */
    public static void load() {
        try {
            saved = store.load(values -> {});
        } catch (IOException error) {
            System.err.println("[Gore] " + error.getMessage());
        }
        apply();
        boolean fade = chunkFadeAvailable() && StudioConfig.Mod.CHUNK_FADE.enabled;
        System.setProperty(CHUNK_FADE, Boolean.toString(fade));
        fadeMs = fade ? 180 : 0;
    }

    public static boolean chunkFadeAvailable() {
        return FADE_RENDERER && !Boolean.getBoolean(CHUNK_FADE + ".forceOff");
    }

    // Both shader compilation and uniform setup must use the same boot preference.
    public static int terrainFadeDuration(int rendererMs) {
        return FADE_RENDERER ? fadeMs : rendererMs;
    }

    private static void apply() {
        worldScale = percent(WORLD_SCALE);
        tallGrass = percent(TALL_GRASS);
        GrassAmount.tell(tallGrass);
        for (Feature feature : Feature.values())
            feature.enabled = Boolean.parseBoolean(saved.getProperty(feature.key, "true"));
    }

    public static void toggle(Feature feature, Minecraft game) throws IOException {
        save(game, values -> values.setProperty(feature.key, Boolean.toString(!feature.enabled)));
    }

    public static boolean vulkan() { return Boolean.parseBoolean(saved.getProperty(VULKAN, "true")); }

    public static void vulkan(boolean on) throws IOException {
        save(Minecraft.getInstance(), values -> values.setProperty(VULKAN, Boolean.toString(on)));
    }

    private static int percent(String key) {
        try { return Integer.parseInt(saved.getProperty(key, "100").trim()); }
        catch (NumberFormatException odd) { return 100; }
    }

    /** Per cent of the tall grass that is drawn. */
    public static int tallGrass() { return tallGrass; }

    public static void tallGrass(int percent) throws IOException {
        save(Minecraft.getInstance(), settings -> settings.setProperty(TALL_GRASS, Integer.toString(percent)));
        Minecraft game = Minecraft.getInstance();
        if (game.world != null) game.worldRenderer.reload();
    }

    /** Per cent of the window's width and height the world is drawn in. The same name as in 1.8.9. */
    public static int worldScale() { return worldScale; }

    public static void worldScale(int percent) throws IOException {
        save(Minecraft.getInstance(), values -> values.setProperty(WORLD_SCALE, Integer.toString(percent)));
    }

    public static void setAllLive(boolean enabled, Minecraft game) throws IOException {
        save(game, values -> {
            for (Feature feature : Feature.values()) values.setProperty(feature.key, Boolean.toString(enabled));
        });
    }

    private static void save(Minecraft game, Consumer<Properties> edit) throws IOException {
        Properties next = new Properties();
        next.putAll(saved);
        edit.accept(next);
        store.save(next, "Gore 1.7.10 performance settings");
        boolean leaves = Feature.LEAVES.enabled;
        saved = next;
        apply();
        if (leaves != Feature.LEAVES.enabled && game.world != null) game.worldRenderer.reload();
    }
}
