package dev.goreclient.port1710.mixin;

import net.minecraft.client.options.GameOptions;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draws straight to the window, not to an extra framebuffer that is copied afterwards. Same as the 1.8.9 client. */
@Mixin(GameOptions.class)
abstract class DirectWindowMixin {
    @Shadow public boolean fboEnable;

    @Inject(method="load()V",at=@At("RETURN"),require=1)
    private void gore1710$directToWindow(CallbackInfo ci) {
        fboEnable = Boolean.getBoolean("gore.performance.mainFramebuffer");
    }
}
