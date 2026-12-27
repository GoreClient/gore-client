package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.NativeParts;
import dev.goreclient.port1710.performance.PlayerCrowd;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The helpers of PlayerCrowd start as soon as the camera of a frame is set. */
@Mixin(GameRenderer.class)
abstract class PlayerCrowdStartMixin {
    @Inject(method = "renderWorld(FJ)V", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/Camera;setup(Lnet/minecraft/entity/living/player/PlayerEntity;Z)V", shift = At.Shift.AFTER), require = 1, allow = 1)
    private void gore1710$start(float tickDelta, long limit, CallbackInfo callback) {
        if (NativeParts.ON) PlayerCrowd.stage(tickDelta);
    }
}
