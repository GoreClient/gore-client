package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.boot.LastWorld;
import net.minecraft.client.Minecraft;
import net.minecraft.world.WorldSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A new world waits until the last one is saved: see {@link LastWorld}. After {@code setWorld(null)}, which may stop a server itself. */
@Mixin(Minecraft.class)
abstract class NextWorldMixin {
    @Inject(method = "startGame", at = @At(value = "INVOKE", target = "Ljava/lang/System;gc()V", remap = false))
    private void gore1710$lastWorldSaved(String folder, String name, WorldSettings settings, CallbackInfo callback) {
        LastWorld.await();
    }
}
