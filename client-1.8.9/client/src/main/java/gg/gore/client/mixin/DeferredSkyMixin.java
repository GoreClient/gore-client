package gg.gore.client.mixin;

import gg.gore.client.performance.FramePhaseDiagnostics;
import gg.gore.client.performance.FramePhaseDiagnostics.Phase;

import net.minecraft.client.Minecraft;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.world.WorldRenderer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.glu.Project;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Opaque and cutout terrain fill the depth buffer first. Mapping the sky to the far
 * depth lets early Z reject covered pixels while retaining vanilla projection clipping.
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
    @Shadow private float fogRed;
    @Shadow private float fogGreen;
    @Shadow private float fogBlue;
    @Shadow private Minecraft minecraft;
    @Shadow private float renderDistance;
    @Unique private WorldRenderer gore$skyRenderer;
    @Unique private float gore$skyDelta;
    @Unique private int gore$skyPass;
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

    @Shadow protected abstract void renderClouds(WorldRenderer renderer, float tickDelta, int anaglyphPass);

    @Shadow protected abstract float getFov(float tickDelta, boolean useFovSetting);
    @Shadow protected abstract void setupFog(int mode, float tickDelta);

    @Unique
    private boolean gore$defersSky() {
        return gore$ENABLED && gg.gore.client.performance.RenderOptions.Feature.DEFER_SKY.enabled()
            && (minecraft.options.getCloudRenderMode() == 0 || gore$marks()) && !minecraft.options.anaglyph
            && minecraft.world.dimension.getId() == 0;
    }

    /** Fancy clouds write depth first and colour second, which is what the engine needs to put the sky between. */
    @Unique
    private boolean gore$marks() {
        return gore$ORDER != null && minecraft.options.getCloudRenderMode() == 2;
    }

    @Redirect(method = "render(IFJ)V", at = @At(value = "INVOKE", ordinal = 0,
        target = "Lnet/minecraft/client/render/platform/GlStateManager;clear(I)V"))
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
            GlStateManager.clear(GL11.GL_DEPTH_BUFFER_BIT);
            return;
        }
        // A colour clear cannot carry the vignette that the renderer applies while it draws.
        if ((mask & GL11.GL_COLOR_BUFFER_BIT) != 0 && gg.gore.client.performance.WorldShade.clear(fogRed, fogGreen, fogBlue)) {
            mask &= ~GL11.GL_COLOR_BUFFER_BIT;
        }
        GlStateManager.clear(mask);
    }

    /** Paints what the colour clear would have left wherever no terrain was drawn. Depth range is already (1, 1). */
    @Unique
    private void gore$paintBackground() {
        GlStateManager.matrixMode(GL11.GL_PROJECTION);
        GlStateManager.pushMatrix();
        GlStateManager.loadIdentity();
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);
        GlStateManager.pushMatrix();
        GlStateManager.loadIdentity();
        GlStateManager.disableTexture();
        GlStateManager.disableAlphaTest();
        GlStateManager.disableFog();
        GlStateManager.disableCull();
        GlStateManager.disableBlend();
        GlStateManager.depthMask(false);
        GlStateManager.color4f(fogRed, fogGreen, fogBlue, 0);
        GL11.glBegin(GL11.GL_TRIANGLES);
        GL11.glVertex2f(-1, -1);
        GL11.glVertex2f(3, -1);
        GL11.glVertex2f(-1, 3);
        GL11.glEnd();
        GlStateManager.color4f(1, 1, 1, 1);
        GlStateManager.depthMask(true);
        GlStateManager.enableCull();
        GlStateManager.enableFog();
        GlStateManager.enableAlphaTest();
        GlStateManager.enableTexture();
        GlStateManager.matrixMode(GL11.GL_PROJECTION);
        GlStateManager.popMatrix();
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);
        GlStateManager.popMatrix();
    }

    /**
     * The same where the sky's own disc is sure to cover the rest: a box around the eye, open at the top. The disc is a
     * square at height 16 that reaches 384 blocks, or to the far plane. The box ends a little above its edge.
     */
    @Unique
    private void gore$paintBelowSky() {
        float far = renderDistance * 2, r = far / 2, top = 16 * 1.56f * r / Math.min(far, 384), low = -r;
        GlStateManager.disableTexture();
        GlStateManager.disableAlphaTest();
        GlStateManager.disableFog();
        GlStateManager.disableCull();
        GlStateManager.disableBlend();
        GlStateManager.depthMask(false);
        GlStateManager.color4f(fogRed, fogGreen, fogBlue, 0);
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
        GlStateManager.color4f(1, 1, 1, 1);
        GlStateManager.depthMask(true);
        GlStateManager.enableCull();
        GlStateManager.enableFog();
        GlStateManager.enableAlphaTest();
        GlStateManager.enableTexture();
    }

    @Redirect(method = "render(IFJ)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/render/world/WorldRenderer;renderSky(FI)V"))
    private void gore$deferSky(WorldRenderer worldRenderer, float tickDelta, int anaglyphPass) {
        if (!gore$defersSky()) {
            gore$renderSky(worldRenderer, tickDelta, anaglyphPass);
            return;
        }
        // Deferring vanilla sky also defers its blend reset. A HUD can leave SRC_ALPHA
        // enabled: fast leaves then retain the fog clear colour but still write depth.
        GlStateManager.disableBlend();
        gore$skyRenderer = worldRenderer;
        gore$skyDelta = tickDelta;
        gore$skyPass = anaglyphPass;
        if (gore$marked) {
            GL11.glEnable(GL11.GL_STENCIL_TEST);
            GL11.glStencilFunc(GL11.GL_ALWAYS, 0, 255);
            GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_REPLACE);
        }
    }

    /** The first call is the one for a camera below the clouds, before the terrain. */
    @Redirect(method = "render(IFJ)V", at = @At(value = "INVOKE", ordinal = 0,
        target = "Lnet/minecraft/client/render/GameRenderer;renderClouds(Lnet/minecraft/client/render/world/WorldRenderer;FI)V"))
    private void gore$deferClouds(GameRenderer self, WorldRenderer worldRenderer, float tickDelta, int anaglyphPass) {
        if (gore$marked && gore$skyRenderer != null) gore$cloudsWait = true;
        else renderClouds(worldRenderer, tickDelta, anaglyphPass);
    }

    /** After the third terrain layer (cutout): all opaque depth is in place, translucent is not drawn yet. */
    @Inject(method = "render(IFJ)V", at = @At(value = "INVOKE", ordinal = 1, target =
        "Lnet/minecraft/client/render/platform/GlStateManager;shadeModel(I)V"))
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
        GlStateManager.matrixMode(GL11.GL_PROJECTION);
        GlStateManager.pushMatrix();
        GlStateManager.loadIdentity();
        Project.gluPerspective(getFov(delta, true), (float) minecraft.width / (float) minecraft.height, 0.05f, renderDistance * 2.0f);
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);
        GlStateManager.enableDepthTest();
        GlStateManager.depthFunc(gore$marked ? GL11.GL_ALWAYS : GL11.GL_LEQUAL);
        GL11.glDepthRange(1.0, 1.0);
        try {
            if (gore$paintBackground) {
                if (gore$ORDER != null && !gg.gore.sky.PackSky.active()) gore$paintBelowSky();
                else gore$paintBackground();
            }
            gore$renderSky(gore$skyRenderer, delta, gore$skyPass);
        } finally {
            GL11.glDepthRange(0.0, 1.0);
            GlStateManager.matrixMode(GL11.GL_PROJECTION);
            GlStateManager.popMatrix();
            GlStateManager.matrixMode(GL11.GL_MODELVIEW);
            GlStateManager.depthFunc(GL11.GL_LEQUAL);
            GlStateManager.color4f(1, 1, 1, 1);
            if (clouds && !gore$marked) {
                renderClouds(gore$skyRenderer, delta, gore$skyPass);
            } else if (clouds) {
                gore$order(1);
                GL11.glStencilFunc(GL11.GL_ALWAYS, 1, 255);
                GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_REPLACE);
                renderClouds(gore$skyRenderer, delta, gore$skyPass);
                gore$order(2);
            }
            // What follows expects the block picture. With the clouds' own left bound, "popFilter" changes that one instead.
            if (clouds) minecraft.getTextureManager().bind(net.minecraft.client.render.texture.TextureAtlas.BLOCKS_LOCATION);
            if (gore$marked) GL11.glDisable(GL11.GL_STENCIL_TEST);
            gore$marked = false;
            setupFog(0, delta);
            gore$skyRenderer = null;
        }
    }

    @Unique
    private void gore$renderSky(WorldRenderer renderer, float delta, int pass) {
        FramePhaseDiagnostics.begin(Phase.SKY);
        try {
            renderer.renderSky(delta, pass);
        } finally {
            FramePhaseDiagnostics.end(Phase.SKY);
        }
    }
}

