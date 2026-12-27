package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.RenderOptions;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game polls the driver for errors several times a frame, only to write a log line. */
@Mixin(Minecraft.class)
abstract class GlErrorPollMixin {
    @Inject(method="logGlError(Ljava/lang/String;)V",at=@At("HEAD"),cancellable=true,require=1,allow=1)
    private void gore$skipPoll(String where,CallbackInfo ci){
        if(RenderOptions.Feature.SKIP_GL_ERRORS.enabled())ci.cancel();
    }
}
