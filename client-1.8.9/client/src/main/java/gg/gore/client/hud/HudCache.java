package gg.gore.client.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.pipeline.RenderTarget;
import net.minecraft.client.render.platform.GLX;
import net.minecraft.client.render.platform.GlStateManager;
import org.lwjgl.opengl.GL11;

/**
 * Renders the in-game HUD into an offscreen target a limited number of times per second and composites the cached
 * image on every other frame (the approach Patcher uses on 1.8.9). The crosshair is drawn live by the caller because
 * its inverting blend reads the world behind it.
 */
public final class HudCache {
    // Opt-in: measured 2026-12-14 at ~1400-1500 fps with the vanilla HUD, the full-screen composite cost more than it saved.
    private static final boolean ENABLED = Boolean.getBoolean("gore.performance.hudCache");
    private static final long PERIOD = 1_000_000_000L / Math.max(1, Integer.getInteger("gore.performance.hudCache.fps", 120));
    private static RenderTarget target;
    private static long nextRefresh;
    private static boolean capturing;
    private static int lastScreenHash;

    private HudCache() {}

    public static boolean capturing() {
        return capturing;
    }

    /**
     * Called before the vanilla HUD draws. Returns true when the cached image was drawn and the vanilla HUD should be
     * skipped this frame.
     */
    public static boolean begin(Minecraft game) {
        if (!ENABLED || gg.gore.client.clips.Replay.active() || !GLX.useFramebufferObjects || !game.options.fboEnable || game.width <= 0 || game.height <= 0) {
            return false;
        }
        if (target == null) {
            target = new RenderTarget(game.width, game.height, true);
            target.setClearColor(0f, 0f, 0f, 0f);
            nextRefresh = 0;
        } else if (target.width != game.width || target.height != game.height) {
            target.resize(game.width, game.height);
            target.setClearColor(0f, 0f, 0f, 0f);
            nextRefresh = 0;
        }
        int screenHash = System.identityHashCode(game.screen) * 31 + game.options.guiScale;
        long now = System.nanoTime();
        if (screenHash == lastScreenHash && now - nextRefresh < 0) {
            // Vanilla sets up the 2D GUI projection inside GameGui.render, which this frame skips.
            game.gameRenderer.setupGuiState();
            GlStateManager.disableLighting();
            draw(game);
            return true;
        }
        lastScreenHash = screenHash;
        nextRefresh = now + PERIOD;
        target.clear();
        target.bindWrite(false);
        capturing = true;
        return false;
    }

    /** Called after the vanilla HUD (and Gore's overlay) finished drawing. */
    public static void end(Minecraft game) {
        if (!capturing) return;
        capturing = false;
        game.getRenderTarget().bindWrite(true);
        draw(game);
    }

    private static void draw(Minecraft game) {
        Window window = new Window(game);
        double width = window.getScaledWidth();
        double height = window.getScaledHeight();
        GlStateManager.enableTexture();
        GlStateManager.bindTexture(target.colorTextureId);
        GlStateManager.color4f(1f, 1f, 1f, 1f);
        GlStateManager.enableBlend();
        GlStateManager.blendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GlStateManager.disableAlphaTest();
        GlStateManager.disableDepthTest();
        GlStateManager.depthMask(false);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glTexCoord2f(0f, 1f); GL11.glVertex2d(0, 0);
        GL11.glTexCoord2f(0f, 0f); GL11.glVertex2d(0, height);
        GL11.glTexCoord2f(1f, 0f); GL11.glVertex2d(width, height);
        GL11.glTexCoord2f(1f, 1f); GL11.glVertex2d(width, 0);
        GL11.glEnd();
        GlStateManager.depthMask(true);
        GlStateManager.enableDepthTest();
        GlStateManager.enableAlphaTest();
        GlStateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
    }
}
