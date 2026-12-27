package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.PlayerCrowd;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Ordinary players go on PlayerCrowd's list and are drawn together after the last entity. */
@Mixin(EntityRenderDispatcher.class)
abstract class PlayerCrowdMixin {
    @Inject(method = "render(Lnet/minecraft/entity/Entity;FZ)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void gore1710$list(Entity entity, float tickDelta, boolean staticOnly, CallbackInfoReturnable<Boolean> callback) {
        if (PlayerCrowd.take(entity, tickDelta, staticOnly)) callback.setReturnValue(true);
    }
}
