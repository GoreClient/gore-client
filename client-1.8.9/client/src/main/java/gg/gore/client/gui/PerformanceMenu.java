package gg.gore.client.gui;

import gg.gore.client.performance.RenderOptions;
import gg.gore.client.performance.RenderOptions.Feature;
import java.io.IOException;
import java.util.EnumMap;
import static gg.gore.client.performance.RenderOptions.Feature.*;

/** Pure menu state. There are no writes, GL calls or world reloads while browsing. */
final class PerformanceMenu {
    static final String[] TABS = {"Graphics", "Terrain", "Models", "Advanced", "Startup"};
    static final int STARTUP = TABS.length - 1, ROWS = 7;
    static final int FIRST_ROW = TABS.length, UNDO = FIRST_ROW + ROWS, APPLY = UNDO + 1, BACK = APPLY + 1;

    static final class Option {
        final Feature feature;
        final String name, help;
        Option(Feature feature, String name, String help) {
            this.feature = feature;
            this.name = name;
            this.help = help;
        }
    }

    static final Option[][] PAGES = {
        {
            new Option(LEAVES, "Fast leaves", "Use opaque leaves even on Fancy graphics. Applying rebuilds chunks."),
            new Option(SHADOWS, "Distant shadow cutoff", "Stop drawing entity shadows past 24 blocks. Near shadows stay unchanged."),
            new Option(PARTICLES, "Ambient particle limit", "Cap drips and floating motes at 32 per tick. Combat particles are unaffected."),
            new Option(ATLAS, "Visible animated textures", "Prioritize texture updates for visible terrain. Applying rebuilds chunks."),
            new Option(DEFER_SKY, "Depth-tested sky", "Draw terrain before the sky in the Overworld. Requires clouds and anaglyph off."),
            new Option(LIGHTMAP_STATE, "Reuse lightmap filtering", "Avoid setting the same light filter twice in a world pass."),
            new Option(CLOUD_REPLAY, "Fancy Cloud Replay (restart)", "Replay cloud geometry on supported setups. Requires Fancy clouds. Restart Minecraft to apply.")
        }, {
            new Option(TERRAIN, "Chunk upload budget", "Spread non-urgent uploads across frames. Distant chunks may appear later."),
            new Option(STABLE_TERRAIN, "Still-camera culling", "Skip hidden terrain when standing still. Requires direct rendering and clouds off."),
            new Option(EMPTY_TERRAIN, "Skip empty terrain passes", "Avoid duplicate draw calls when the renderer combines terrain layers."),
            new Option(MODEL_SCRATCH, "Reuse block model data", "Reuse temporary data while building chunk meshes to reduce allocation."),
            new Option(BLOCK_ENTITIES, "Block entity culling", "Skip supported block entities outside the camera's view."),
            new Option(ENTITY_OCCLUSION, "Hidden props (test)", "Skip covered drops and armor stands. Turn off if props disappear too soon.")
        }, {
            new Option(MODELS, "Batch players and armor", "Group compatible model parts into fewer draws. Disable for visual glitches."),
            new Option(ENTITIES, "Batch creature models", "Draw compatible creature parts together instead of one piece at a time."),
            new Option(NAMETAGS, "Batch nametags", "Group name label text without changing which names are visible."),
            new Option(CHEST_LISTS, "Closed chest cache", "Reuse closed chest geometry. Opening and closing animations stay live."),
            new Option(SIGN_LIST, "Sign text cache", "Reuse sign lettering until the text or font changes."),
            new Option(SIGN_OCCLUSION, "Hidden sign culling", "Skip covered signs in first person. Editing a sign still shows its text.")
        }, {
            new Option(HUD, "Batch HUD text", "Group compatible HUD labels. This does not hide or move any widgets."),
            new Option(OVERLAY_LIST, "HUD draw cache", "Reuse unchanged HUD labels between updates. Requires HUD text batching."),
            new Option(EMPTY_HOTBAR, "Skip empty hotbar draws", "Skip the item layer when all nine slots are empty. The bar stays visible."),
            new Option(GL_STATE, "Reuse graphics state", "Avoid repeating graphics commands. Turn off for rendering conflicts."),
            new Option(SINGLE_CLEAR, "Skip duplicate clears", "Clear the world buffer once on the direct rendering path."),
            new Option(SKIP_GL_ERRORS, "Skip repeated GL checks", "Avoid checking for graphics errors every frame. Turn off for diagnostics."),
            new Option(ENHANCED_AO, "Enhanced AO (restart)", "Blend light across inset faces. Requires Maximum smooth lighting. Restart Minecraft to apply.")
        }
    };

    int page;
    private final EnumMap<Feature, Boolean> edits = new EnumMap<>(Feature.class);

    boolean value(Feature feature) {
        Boolean draft = edits.get(feature);
        return draft != null ? draft : feature.enabled();
    }

    boolean changed(Feature feature) { return edits.containsKey(feature); }
    int count() { return edits.size(); }
    boolean rebuild() { return changed(LEAVES) || changed(ATLAS); }

    String lock(Feature feature) {
        if (!feature.supported()) return "Needs Celeritas";
        if (!feature.configurable()) return "Locked at launch";
        if (feature == OVERLAY_LIST && !value(HUD)) return "Needs HUD batching";
        if (feature == SIGN_OCCLUSION && !value(BLOCK_ENTITIES)) return "Needs block culling";
        if (feature == STABLE_TERRAIN && !value(DEFER_SKY)) return "Needs depth-tested sky";
        return null;
    }

    void toggle(Feature feature) {
        if (lock(feature) != null) return;
        if (changed(feature)) edits.remove(feature);
        else edits.put(feature, !feature.enabled());
        // Never silently commit a draft for a control that is now disabled.
        if (!value(HUD)) edits.remove(OVERLAY_LIST);
        if (!value(BLOCK_ENTITIES)) edits.remove(SIGN_OCCLUSION);
        if (!value(DEFER_SKY)) edits.remove(STABLE_TERRAIN);
    }

    void undo() { edits.clear(); }

    boolean apply() throws IOException {
        boolean rebuild = RenderOptions.saveChanges(edits);
        edits.clear(); // keep the draft if saving failed
        return rebuild;
    }

    /** Logical Minecraft pixels. The stock minimum GUI is 320 x 240 at every scale. */
    static final class Layout {
        final int left, top, width, rowPitch, tabsY, rowsY, helpY, actionsY;
        Layout(int screenWidth, int screenHeight) {
            width = Math.min(464, Math.max(1, screenWidth - 20));
            left = (screenWidth - width) / 2;
            rowPitch = Math.max(12, Math.min(30, (screenHeight - 100) / ROWS));
            top = (screenHeight - (100 + ROWS * rowPitch)) / 2;
            tabsY = top + 21;
            rowsY = tabsY + 24;
            helpY = rowsY + ROWS * rowPitch + 1;
            actionsY = helpY + 28;
        }
        int rowY(int row) { return rowsY + row * rowPitch; }
        int colX(int slot, int total) { return left + slot * (width + 2) / total; }
        int colWidth(int slot, int total) { return colX(slot + 1, total) - colX(slot, total) - 2; }
    }
}
