package dev.goreclient.port1710.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** 1.7.10 lets the system hold a small packet back until the one before is confirmed. 1.8 sends it at once; so does this. */
@Mixin(targets = "net.minecraft.network.Connection__01284321")
abstract class PromptPacketsMixin {
    @Redirect(method = "initChannel(Lio/netty/channel/Channel;)V", at = @At(value = "INVOKE",
        target = "Ljava/lang/Boolean;valueOf(Z)Ljava/lang/Boolean;", remap = false), require = 1, allow = 1)
    private Boolean gore$noDelay(boolean vanilla) {
        return Boolean.TRUE;
    }
}
