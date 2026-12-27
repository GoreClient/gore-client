package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.boot.LastWorld;
import net.minecraft.server.integrated.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Remembers the thread that still has to save the world being left, see {@link LastWorld}. 1.7.10 does not wait here, so it can not hang like 1.8.9. */
@Mixin(IntegratedServer.class)
abstract class LeaveWorldMixin {
    @Inject(method = "stop()V", at = @At("HEAD"), require = 1)
    private void gore1710$leaving(CallbackInfo callback) {
        LastWorld.saving = LastWorld.running;
    }
}
