package gg.gore.client.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.render.platform.GlStateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Removes per-frame work vanilla does in its loop that buys nothing at high frame rates. */
@Mixin(Minecraft.class)
abstract class GameLoopTrimMixin {
    @Unique private static final boolean gore$keepTurn = !Boolean.getBoolean("gore.performance.keepTurn.forceOff")
        && Runtime.getRuntime().availableProcessors() >= 4;
    @Unique private static boolean gore$ahead;

    // The game gives its core away after every frame. With other threads busy it can take 10 ms or more to get it back.
    // It also stands one step above them, so a chunk builder does not push it aside in the middle of a frame.
    @Redirect(method = "runGame()V", at = @At(value = "INVOKE", target = "Ljava/lang/Thread;yield()V", remap = false))
    private void gore$keepTurn() {
        if (!gore$keepTurn) { Thread.yield(); return; }
        if (!gore$ahead) {
            gore$ahead = true;
            try { Thread.currentThread().setPriority(Thread.NORM_PRIORITY + 2); } catch (SecurityException kept) { }
        }
    }

    @Unique private static final boolean gore$singleClear = !"false".equals(System.getProperty("gore.performance.singleClear"));

    // Fast Render leaves the back buffer bound. GameRenderer clears it again with the
    // correct fog colour before the first world draw. Keep the original menu/FBO clear.
    @Redirect(method = "runGame", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/render/platform/GlStateManager;clear(I)V"))
    private void gore$clearWindow(int mask) {
        Minecraft game = (Minecraft) (Object) this;
        if (!gore$singleClear || !gg.gore.client.performance.RenderOptions.Feature.SINGLE_CLEAR.enabled()
                || game.world == null || game.skipGameRender || game.options.fboEnable
                || game.options.anaglyph || game.screen != null) {
            GlStateManager.clear(mask);
        }
    }

    // Clears depth and sets up a GUI projection every frame for a broadcast's viewer count, broadcasting or not.
    // Whatever is drawn next (the next frame's world, a screen, a toast) sets up both again itself.
    @Redirect(method = "runGame", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/render/GameRenderer;renderStreamOverlay(F)V"))
    private void gore$streamOverlay(net.minecraft.client.render.GameRenderer renderer, float delta) {
        Minecraft game = (Minecraft) (Object) this;
        if (!gore$singleClear || game.world == null || game.screen != null || game.options.anaglyph
                || game.getTwitchStream().isBroadcasting()) renderer.renderStreamOverlay(delta);
    }

    /** glGetError forces a driver round trip; vanilla calls it several times per frame. */
    @Inject(method = "logGlError(Ljava/lang/String;)V", at = @At("HEAD"), cancellable = true)
    private void gore$skipGlErrorCheck(String location, CallbackInfo callback) {
        if (gg.gore.client.performance.RenderOptions.Feature.SKIP_GL_ERRORS.enabled()) callback.cancel();
    }
}

