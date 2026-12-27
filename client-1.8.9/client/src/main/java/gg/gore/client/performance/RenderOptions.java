package gg.gore.client.performance;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Properties;
import net.minecraft.client.Minecraft;
import gg.gore.client.studio.StudioConfig;

public final class RenderOptions {
    private static final String PREFIX = "gore.performance.";
    // Velox still reads these two keys.
    private static final String RIDGE_COMPAT_PREFIX = "wiped.performance.";
    private static final boolean MAX_FPS = Boolean.getBoolean(PREFIX + "maxFps");
    private static final String PROFILE = System.getProperty(PREFIX + "preset", "standard");
    private static final boolean FIXTURE = Boolean.getBoolean(PREFIX + "isolated");
    private static final boolean CELERITAS = hasCeleritas();
    private static final String LEGACY_CHUNK_FADE = "chunkFade";
    // Velox has its own section timestamps and fade uniforms. Its renderer
    // does not have the other features guarded by CELERITAS.
    private static final boolean VELOX_FADE = hasRendererClass("org/taumc/celeritas/impl/render/terrain/StableSolids")
        && hasRendererClass("org/embeddedt/embeddium/impl/render/chunk/shader/ChunkShaderOptions")
        && hasRendererClass("org/embeddedt/embeddium/impl/render/chunk/shader/DefaultChunkShaderInterface");
    private static final boolean FADE_RENDERER = VELOX_FADE
        || (CELERITAS && hasRendererClass("org/embeddedt/embeddium/impl/render/chunk/GoreChunkFade"));
    private static volatile int veloxFadeMs;
    private static final Path SETTINGS = Paths.get("gore-performance.properties");
    private static final gg.gore.client.studio.KeptSettings KEPT = new gg.gore.client.studio.KeptSettings(SETTINGS);
    private static final Properties saved = new Properties();
    private static boolean loaded;
    private static int worldScale = 100, tallGrass = 100;

    public enum Feature {
        HUD("HUD batching", "hudBatching", false),
        NAMETAGS("Nametag batching", "nametagBatching", false),
        MODELS("Player and armor models", "modelBatching", false),
        ENTITIES("More entity models", "entityBatching", false),
        BLOCK_ENTITIES("Block entity culling", "blockEntityCulling", false),
        GL_STATE("GL state reuse", "glState", false),
        ATLAS("Animated atlas uploads", "atlasUploads", false),
        TERRAIN("Terrain upload budget", "uploadBudget", false),
        LEAVES("Fast foliage", "fastLeaves", true),
        SHADOWS("Distant shadow cutoff", "distantShadows", true),
        PARTICLES("Ambient particle limit", "ambientParticles", true),
        MODEL_SCRATCH("Block model allocations", "modelScratch", false),
        STABLE_TERRAIN("Stable-view terrain culling", "stableOpaque", false),
        EMPTY_TERRAIN("Skip empty terrain passes", "emptyTerrain", false),
        LIGHTMAP_STATE("Reuse lightmap filtering", "lightmapState", false),
        CHEST_LISTS("Closed chest draw cache", "chestLists", false),
        EMPTY_HOTBAR("Skip empty item pass", "emptyHotbar", false),
        OVERLAY_LIST("HUD draw cache", "overlayList", false),
        SIGN_LIST("Sign text draw cache", "signLists", false),
        SIGN_OCCLUSION("Sign occlusion", "signOcclusion", false),
        DEFER_SKY("Depth-tested sky", "deferredSky", false),
        SINGLE_CLEAR("Trim duplicate clears", "singleClear", false),
        SKIP_GL_ERRORS("Skip repeated GL error checks", "skipGlErrors", false),
        ENTITY_OCCLUSION("Prop occlusion (test)", "entityOcclusion", false),
        CLOUD_REPLAY("Fancy Cloud Replay (restart)", GraphicsStartup.FANCY_CLOUD_REPLAY, false),
        ENHANCED_AO("Enhanced AO (restart)", GraphicsStartup.ENHANCED_AO, false);

        public final String label;
        private final String key;
        private final boolean cosmetic;
        private volatile boolean enabled;

        Feature(String label, String key, boolean cosmetic) {
            this.label = label;
            this.key = key;
            this.cosmetic = cosmetic;
            // Start optimized. Saved preferences are applied after renderer discovery.
            this.enabled = !restartOnly();
        }

        public boolean enabled() { return enabled; }

        boolean restartOnly() { return key.equals(GraphicsStartup.FANCY_CLOUD_REPLAY) || key.equals(GraphicsStartup.ENHANCED_AO); }

        public boolean supported() {
            return CELERITAS || (this != ATLAS && this != TERRAIN && this != ENTITY_OCCLUSION
                && this != STABLE_TERRAIN && this != EMPTY_TERRAIN);
        }

        public boolean available() {
            return supported() && !Boolean.getBoolean(PREFIX + key + ".forceOff")
                && (!usesRidgePropertyAlias(this) || !Boolean.getBoolean(RIDGE_COMPAT_PREFIX + key + ".forceOff"));
        }

        /** UI eligibility only. Keep the renderer defaults and trial launch overrides intact. */
        public boolean configurable() {
            if (FIXTURE || !available()) return false;
            switch (this) {
                case STABLE_TERRAIN: return StableTerrainCommands.ENABLED;
                case SIGN_LIST: case SIGN_OCCLUSION: case OVERLAY_LIST: case SINGLE_CLEAR: case DEFER_SKY:
                    return !"false".equals(System.getProperty(PREFIX + key));
                default: return true;
            }
        }

        private String preferenceKey() { return cosmetic ? PROFILE + "." + key : key; }
    }

    public enum Startup {
        CELERITAS_RENDERER("Celeritas renderer", "celeritas", true),
        SARCIO("Sarcio", "sarcio", true),
        ASYNC_LOGGER("AsyncLogger", "async-logger", true),
        DYNAMIC_FPS("Background FPS", "dynamic-fps", true),
        COMPACT("Compact vertices", "compact-vertices", true),
        FRAME_QUEUE("Adaptive frame queue (test)", "frame-queue", false),
        WINDOWS_PRIORITY("Windows scheduling", "windows-priority-boost", true),
        DIRECT_WINDOW("Direct framebuffer rendering", "direct-window", true),
        EXCLUSIVE("Exclusive fullscreen", "exclusive", true),
        NO_ALPHA_FILL("Skip fullscreen alpha fill", "skip-alpha-fill", true),
        VULKAN("Vulkan", "vulkan", true);

        public final String label;
        private final String key;
        private final boolean defaultValue;

        Startup(String label, String key, boolean defaultValue) {
            this.label = label;
            this.key = "startup." + key;
            this.defaultValue = defaultValue;
        }

        public boolean enabled() {
            read();
            return value(key, defaultValue);
        }
    }

    private RenderOptions() {}

    private static boolean usesRidgePropertyAlias(Feature feature) {
        return VELOX_FADE && (feature == Feature.GL_STATE || feature == Feature.MODEL_SCRATCH);
    }

    private static boolean hasRendererClass(String path) {
        return RenderOptions.class.getClassLoader().getResource(path + ".class") != null;
    }

    private static boolean hasCeleritas() {
        return RenderOptions.class.getClassLoader().getResource(
            "org/taumc/celeritas/impl/render/terrain/AnimatedAtlas.class") != null;
    }

    public static void load() {
        read();
        apply();
        // Keep the existing Celeritas boot flag, but only the Studio module owns its value.
        boolean enabled = chunkFadeAvailable() && StudioConfig.Mod.CHUNK_FADE.enabled;
        System.setProperty(PREFIX + LEGACY_CHUNK_FADE, Boolean.toString(enabled));
        veloxFadeMs = VELOX_FADE && enabled ? 180 : 0;
    }

    // Both shader compilation and uniform setup must use the same boot preference.
    public static int terrainFadeDuration(int rendererMs) {
        return VELOX_FADE ? veloxFadeMs : rendererMs;
    }

    public static boolean chunkFadeAvailable() {
        return FADE_RENDERER && !FIXTURE && !Boolean.getBoolean(PREFIX + LEGACY_CHUNK_FADE + ".forceOff");
    }

    /** One-way migration fallback. Never write this key from the Studio module. */
    public static boolean legacyChunkFadePreference() {
        read();
        return value(LEGACY_CHUNK_FADE, true);
    }

    private static void read() {
        if (loaded) return;
        loaded = true;
        if (!FIXTURE && Files.isRegularFile(SETTINGS)) {
            try {
                KEPT.read(() -> {
                    saved.clear();
                    try (InputStream input = Files.newInputStream(SETTINGS)) { saved.load(input); }
                });
            } catch (IOException | IllegalArgumentException error) {
                saved.clear();
                System.err.println("Gore: could not load performance settings: " + error.getMessage());
            }
        }
    }

    public static void toggle(Feature feature, Minecraft game) throws IOException {
        save(game, settings -> settings.setProperty(feature.preferenceKey(), Boolean.toString(!feature.enabled())));
    }

    public static boolean vulkan() { return Startup.VULKAN.enabled(); }

    public static void vulkan(boolean on) throws IOException {
        write(settings -> settings.setProperty(Startup.VULKAN.key, Boolean.toString(on)));
    }

    private static final String WORLD_SCALE = "worldScale", TALL_GRASS = "tallGrass";

    private static int percent(String key) {
        try { return Integer.parseInt(saved.getProperty(key, "100").trim()); }
        catch (NumberFormatException odd) { return 100; }
    }

    /** Per cent of the tall grass that is drawn. */
    public static int tallGrass() { return tallGrass; }

    public static void tallGrass(int percent) throws IOException {
        write(settings -> settings.setProperty(TALL_GRASS, Integer.toString(percent)));
        Minecraft game = Minecraft.getInstance();
        if (game.world != null) game.worldRenderer.reload();
    }

    /** Per cent of the window's width and height the world is drawn in. The launcher keeps both versions alike. */
    public static int worldScale() { return worldScale; }

    public static void worldScale(int percent) throws IOException {
        write(settings -> settings.setProperty(WORLD_SCALE, Integer.toString(percent)));
    }

    public static void toggle(Startup option, Minecraft game) throws IOException {
        save(game, settings -> settings.setProperty(option.key, Boolean.toString(!option.enabled())));
    }

    public static void setAllLive(boolean enabled, Minecraft game) throws IOException {
        save(game, settings -> {
            for (Feature feature : Feature.values()) {
                if (!feature.restartOnly()) settings.setProperty(feature.preferenceKey(), Boolean.toString(enabled));
            }
        });
    }

    public static void preset(boolean max, Minecraft game) throws IOException {
        save(game, settings -> {
            for (Feature feature : Feature.values()) {
                if (feature == Feature.ENTITY_OCCLUSION || feature.restartOnly()) continue;
                if (feature.cosmetic || feature.available()) {
                    settings.setProperty(feature.preferenceKey(), Boolean.toString(feature.cosmetic ? max : true));
                }
            }
        });
    }

    private static boolean value(String key, boolean fallback) {
        return Boolean.parseBoolean(saved.getProperty(key, Boolean.toString(fallback)));
    }

    private static void apply() {
        worldScale = percent(WORLD_SCALE);
        tallGrass = percent(TALL_GRASS);
        GrassAmount.tell(tallGrass);
        for (Feature feature : Feature.values()) {
            feature.enabled = feature.available() && (feature.restartOnly()
                ? !FIXTURE && value(feature.preferenceKey(), true)
                : FIXTURE || value(feature.preferenceKey(), true));
        }
        // Keep the setting in sync with the renderer.
        // The renderer may read its keys only once, so a change can need a restart.
        for (Feature feature : new Feature[] {Feature.ATLAS, Feature.TERRAIN, Feature.GL_STATE, Feature.ENTITY_OCCLUSION, Feature.MODEL_SCRATCH}) {
            String enabled = Boolean.toString(feature.enabled);
            System.setProperty(PREFIX + feature.key, enabled);
            if (usesRidgePropertyAlias(feature)) {
                System.setProperty(RIDGE_COMPAT_PREFIX + feature.key, enabled);
            }
        }
    }

    /** Commit only edited live keys, never a preset. Return a single chunk rebuild request. */
    public static boolean saveChanges(Map<Feature, Boolean> edits) throws IOException {
        if (edits.isEmpty()) return false;
        for (Feature feature : edits.keySet()) {
            if (!feature.configurable()) throw new IOException("Feature locked: " + feature.label);
        }
        return write(settings -> edits.forEach((feature, enabled) ->
            settings.setProperty(feature.preferenceKey(), Boolean.toString(enabled))));
    }

    private static void save(Minecraft game, java.util.function.Consumer<Properties> edit) throws IOException {
        if (write(edit) && game.world != null) game.worldRenderer.reload();
    }

    private static boolean write(java.util.function.Consumer<Properties> edit) throws IOException {
        read();
        Properties next = new Properties();
        next.putAll(saved);
        edit.accept(next);
        KEPT.beforeSave();
        Path temporary = Files.createTempFile(SETTINGS.toAbsolutePath().getParent(), "gore-performance-", ".tmp");
        try {
            try (OutputStream output = Files.newOutputStream(temporary)) {
                next.store(output, "Gore performance settings");
            }
            try {
                Files.move(temporary, SETTINGS, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unavailable) {
                Files.move(temporary, SETTINGS, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
        boolean fastLeaves = Feature.LEAVES.enabled;
        boolean atlasUploads = Feature.ATLAS.enabled;
        saved.clear();
        saved.putAll(next);
        apply();
        return fastLeaves != Feature.LEAVES.enabled || atlasUploads != Feature.ATLAS.enabled;
    }
}
