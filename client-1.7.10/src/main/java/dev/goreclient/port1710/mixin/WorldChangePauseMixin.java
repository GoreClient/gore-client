package dev.goreclient.port1710.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Vanilla stops the game for a full memory clean-up on every world change. Java cleans up by itself when it needs to. */
@Mixin(Minecraft.class)
abstract class WorldChangePauseMixin {
    @Redirect(method = "setWorld(Lnet/minecraft/client/world/ClientWorld;Ljava/lang/String;)V",
        at = @At(value = "INVOKE", target = "Ljava/lang/System;gc()V", remap = false), require = 1, allow = 1)
    private void gore$noForcedCleanUp() {
        if (Boolean.getBoolean("gore.performance.worldChangeGc")) System.gc();
    }
}
