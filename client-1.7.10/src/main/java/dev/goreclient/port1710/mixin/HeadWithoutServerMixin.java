package dev.goreclient.port1710.mixin;

import net.minecraft.block.entity.SkullBlockEntity;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 1.7.10 looks a head's owner up through the singleplayer server without checking that there is one. 1.8 checks. */
@Mixin(SkullBlockEntity.class)
abstract class HeadWithoutServerMixin {
    @Inject(method = "m_07391678()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/MinecraftServer;getInstance()Lnet/minecraft/server/MinecraftServer;", ordinal = 0),
        cancellable = true)
    private void gore$noServer(CallbackInfo ci) {
        if (MinecraftServer.getInstance() == null) ci.cancel();
    }
}
