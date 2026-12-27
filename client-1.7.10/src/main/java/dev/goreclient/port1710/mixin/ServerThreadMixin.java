package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.boot.LastWorld;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 1.7.10 keeps no reference to the thread its server runs on, so the thread says so itself: see {@link LastWorld}. */
@Mixin(MinecraftServer.class)
abstract class ServerThreadMixin {
    @Inject(method = "run()V", at = @At("HEAD"), require = 1)
    private void gore1710$started(CallbackInfo callback) {
        LastWorld.running = Thread.currentThread();
    }
}
