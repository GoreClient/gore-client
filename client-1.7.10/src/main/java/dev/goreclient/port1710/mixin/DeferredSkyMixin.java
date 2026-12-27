package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.RenderOptions;

import net.minecraft.client.Minecraft;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.world.WorldRenderer;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Opaque and cutout terrain fill the depth buffer first. Mapping the sky to the far
 * depth lets early Z reject covered pixels. This version draws sky, terrain and clouds with one projection.
 * Keep clouds, stereo and other dimensions in their original pass order.
 * On the Vulkan engine fancy clouds wait as well. They cover terrain behind them, and there the sky has to show through,
 * so a stencil mark says who is in front: 0 terrain, 1 sky or cloud. The picture is the same as in the original order.
 * Off: -Dgore.performance.deferredSky=false
 */
@Mixin(GameRenderer.class)
abstract class DeferredSkyMixin {
    @Unique private static final boolean gore$ENABLED = !"false".equals(System.getProperty("gore.performance.deferredSky"));
    /**
     * With the sky deferred, terrain covers most of the window before anything else is drawn, so clearing its colour
     * first writes every pixel twice. Clear depth alone and paint the same colour behind the terrain instead.
     * Off: -Dgore.performance.lateBackground=false
     */
    @Unique private static final boolean gore$LATE_BACKGROUND = !"false".equals(System.getProperty("gore.performance.lateBackground"));
    @Unique private boolean gore$paintBackground;
    @Shadow float fogRed;
    @Shadow float fogGreen;
    @Shadow float fogBlue;
    @Shadow private Minecraft minecraft;
    @Shadow private float renderDistance;
    @Unique private WorldRenderer gore$skyRenderer;
    @Unique private float gore$skyDelta;
    /** gg.gore.vulkan.World.order, null on OpenGL. */
    @Unique private static final java.lang.invoke.MethodHandle gore$ORDER = gore$find("order", void.class, int.class);
    @Unique private static final java.lang.invoke.MethodHandle gore$MARKS = gore$find("marks", boolean.class);
    @Unique private boolean gore$marked, gore$cloudsWait;

    @Unique
    private static java.lang.invoke.MethodHandle gore$find(String name, Class<?> result, Class<?>... parameters) {
        if (!Boolean.getBoolean("gore.vulkan")) return null;
        try {
            return java.lang.invoke.MethodHandles.publicLookup().findStatic(Class.forName("gg.gore.vulkan.World"), name,
                java.lang.invoke.MethodType.methodType(result, parameters));
        } catch (ReflectiveOperationException | LinkageError absent) {
            return null;
        }
    }

    @Unique
    private static void gore$order(int step) {
        try { gore$ORDER.invokeExact(step); } catch (Throwable failure) { throw new IllegalStateException(failure); }
    }

    @Unique
    private static boolean gore$needsMarks() {
        try { return gore$MARKS == null || (boolean) gore$MARKS.invokeExact(); } catch (Throwable failure) { throw new IllegalStateException(failure); }
    }

    @Shadow protected abstract void renderClouds(WorldRenderer renderer, float tickDelta);
    @Shadow protected abstract void setupFog(int mode, float tickDelta);

    @Unique
    private boolean gore$defersSky() {
        return gore$ENABLED && RenderOptions.Feature.DEFER_SKY.enabled()
            && (!minecraft.options.renderClouds() || gore$marks()) && !minecraft.options.anaglyph
            && minecraft.world.dimension.id == 0;
    }

    /** Fancy clouds write depth first and colour second, which is what the engine needs to put the sky between. */
    @Unique
    private boolean gore$marks() {
        return gore$ORDER != null && minecraft.options.renderClouds() && minecraft.options.fancyGraphics;
    }

    @Redirect(method = "renderWorld(FJ)V", at = @At(value = "INVOKE", ordinal = 0,
        target = "Lorg/lwjgl/opengl/GL11;glClear(I)V", remap = false))
    private void gore$clearDepthOnly(int mask) {
        // The sky is only drawn, and so only deferred, from four chunks up.
        gore$marked = gore$marks() && minecraft.options.viewDistance >= 4 && gore$defersSky();
        if (gore$marked) {
            GL11.glClearStencil(1);
            GL11.glClear(GL11.GL_STENCIL_BUFFER_BIT);
        }
        gore$paintBackground = gore$LATE_BACKGROUND && mask == (GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT)
            && minecraft.options.viewDistance >= 4 && gore$defersSky();
        if (gore$paintBackground) {
            GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
            return;
        }
        // A colour clear cannot carry the vignette that the renderer applies while it draws.
        if ((mask & GL11.GL_COLOR_BUFFER_BIT) != 0 && dev.goreclient.port1710.performance.WorldShade.clear(fogRed, fogGreen, fogBlue)) {
            mask &= ~GL11.GL_COLOR_BUFFER_BIT;
        }
        GL11.glClear(mask);
    }

    /** Paints what the colour clear would have left wherever no terrain was drawn. Depth range is already (1, 1). */
    @Unique
    private void gore$paintBackground() {
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glDisable(GL11.GL_FOG);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDepthMask(false);
        GL11.glColor4f(fogRed, fogGreen, fogBlue, 0);
        GL11.glBegin(GL11.GL_TRIANGLES);
        GL11.glVertex2f(-1, -1);
        GL11.glVertex2f(3, -1);
        GL11.glVertex2f(-1, 3);
        GL11.glEnd();
        GL11.glColor4f(1, 1, 1, 1);
        GL11.glDepthMask(true);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_FOG);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPopMatrix();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPopMatrix();
    }

    /**
     * The same where the sky's own disc is sure to cover the rest: a box around the eye, open at the top. The disc is a
     * square at height 16 that reaches 384 blocks, or to the far plane. The box ends a little above its edge.
     */
    @Unique
    private void gore$paintBelowSky() {
        float far = renderDistance * 2, r = far / 2, top = 16 * 1.56f * r / Math.min(far, 384), low = -r;
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glDisable(GL11.GL_FOG);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDepthMask(false);
        GL11.glColor4f(fogRed, fogGreen, fogBlue, 0);
        GL11.glBegin(GL11.GL_QUADS);
        for (int i = 0; i < 4; i++) {
            float x = i == 0 || i == 3 ? -r : r, z = i < 2 ? -r : r, x2 = i < 2 ? r : -r, z2 = i == 0 || i == 3 ? -r : r;
            GL11.glVertex3f(x, low, z);
            GL11.glVertex3f(x2, low, z2);
            GL11.glVertex3f(x2, top, z2);
            GL11.glVertex3f(x, top, z);
        }
        GL11.glVertex3f(-r, low, -r);
        GL11.glVertex3f(r, low, -r);
        GL11.glVertex3f(r, low, r);
        GL11.glVertex3f(-r, low, r);
        GL11.glEnd();
        GL11.glColor4f(1, 1, 1, 1);
        GL11.glDepthMask(true);
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_FOG);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
    }

    @Redirect(method = "renderWorld(FJ)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/render/world/WorldRenderer;renderSky(F)V"))
    private void gore$deferSky(WorldRenderer worldRenderer, float tickDelta) {
        if (!gore$defersSky()) {
            worldRenderer.renderSky(tickDelta);
            return;
        }
        // Deferring vanilla sky also defers its blend reset. A HUD can leave SRC_ALPHA
        // enabled: fast leaves then retain the fog clear colour but still write depth.
        GL11.glDisable(GL11.GL_BLEND);
        gore$skyRenderer = worldRenderer;
        gore$skyDelta = tickDelta;
        if (gore$marked) {
            GL11.glEnable(GL11.GL_STENCIL_TEST);
            GL11.glStencilFunc(GL11.GL_ALWAYS, 0, 255);
            GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_REPLACE);
        }
    }

    /** The first call is the one for a camera below the clouds, before the terrain. */
    @Redirect(method = "renderWorld(FJ)V", at = @At(value = "INVOKE", ordinal = 0,
        target = "Lnet/minecraft/client/render/GameRenderer;renderClouds(Lnet/minecraft/client/render/world/WorldRenderer;F)V"))
    private void gore$deferClouds(GameRenderer self, WorldRenderer worldRenderer, float tickDelta) {
        if (gore$marked && gore$skyRenderer != null) gore$cloudsWait = true;
        else renderClouds(worldRenderer, tickDelta);
    }

    /** After the opaque terrain layer: all its depth is in place, translucent is not drawn yet. */
    @Inject(method = "renderWorld(FJ)V", at = @At(value = "INVOKE", ordinal = 1, target =
        "Lorg/lwjgl/opengl/GL11;glShadeModel(I)V", remap = false))
    private void gore$drawDeferredSky(CallbackInfo callback) {
        if (gore$skyRenderer == null) return;
        float delta = gore$skyDelta;
        boolean clouds = gore$cloudsWait;
        gore$cloudsWait = false;
        // Nothing the clouds could cover is in view: then plain depth gives the same picture and is quicker.
        if (gore$marked && !gore$needsMarks()) {
            GL11.glDisable(GL11.GL_STENCIL_TEST);
            gore$marked = false;
        }
        if (gore$marked) {
            gore$order(0);
            GL11.glStencilFunc(GL11.GL_EQUAL, 1, 255);
            GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);
        }
        setupFog(-1, delta);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthFunc(gore$marked ? GL11.GL_ALWAYS : GL11.GL_LEQUAL);
        GL11.glDepthRange(1.0, 1.0);
        try {
            if (gore$paintBackground) {
                if (gore$ORDER != null && !gg.gore.sky.PackSky.active()) gore$paintBelowSky();
                else gore$paintBackground();
            }
            gore$skyRenderer.renderSky(delta);
        } finally {
            GL11.glDepthRange(0.0, 1.0);
            GL11.glDepthFunc(GL11.GL_LEQUAL);
            GL11.glColor4f(1, 1, 1, 1);
            GL11.glEnable(GL11.GL_FOG);
            if (clouds && !gore$marked) {
                renderClouds(gore$skyRenderer, delta);
            } else if (clouds) {
                gore$order(1);
                GL11.glStencilFunc(GL11.GL_ALWAYS, 1, 255);
                GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_REPLACE);
                renderClouds(gore$skyRenderer, delta);
                gore$order(2);
            }
            // What follows expects the block picture. With the clouds' own left bound, "popFilter" changes that one instead.
            if (clouds) minecraft.getTextureManager().bind(net.minecraft.client.render.texture.TextureAtlas.BLOCKS_LOCATION);
            if (gore$marked) GL11.glDisable(GL11.GL_STENCIL_TEST);
            gore$marked = false;
            GL11.glEnable(GL11.GL_FOG);
            setupFog(0, delta);
            gore$skyRenderer = null;
        }
    }
}
