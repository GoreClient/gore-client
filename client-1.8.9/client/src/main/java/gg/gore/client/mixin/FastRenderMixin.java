package gg.gore.client.mixin;

import net.minecraft.client.options.GameOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Starts in fullscreen and draws the world straight to the window instead of an offscreen framebuffer that is then copied to the screen
 * (OptiFine's "Fast Render"). Measured 2026-12-14 back to back in the bench world: ~1560 fps on, ~1710 fps off.
 * Opt back in with -Dgore.performance.mainFramebuffer=true (needed for entity outline shaders).
 */
@Mixin(GameOptions.class)
abstract class FastRenderMixin {
    @Shadow public boolean fboEnable;
    @Shadow public boolean fullscreen;

    @Inject(method = "load()V", at = @At("RETURN"))
    private void gore$directToWindow(CallbackInfo callback) {
        fboEnable = Boolean.getBoolean("gore.performance.mainFramebuffer")
            || !gg.gore.client.performance.RenderOptions.Startup.DIRECT_WINDOW.enabled();
        // Exclusive fullscreen skips desktop composition: 1922 vs 1625 fps average windowed (2026-12-14, 60k frames).
        // F11 still toggles for the session; every launch starts fullscreen. Opt out: -Dgore.performance.windowed=true
        fullscreen = !Boolean.getBoolean("gore.performance.windowed");
    }
}
