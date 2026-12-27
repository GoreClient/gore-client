package gg.gore.client.mixin;

import gg.gore.client.performance.PlayerCrowd;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Ordinary players go on PlayerCrowd's list and are drawn together after the last entity. */
@Mixin(EntityRenderDispatcher.class)
abstract class PlayerCrowdMixin {
    @Shadow private boolean solidRender;

    @Inject(method = "render(Lnet/minecraft/entity/Entity;FZ)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void gore$list(Entity entity, float tickDelta, boolean hideHitbox, CallbackInfoReturnable<Boolean> callback) {
        if (PlayerCrowd.take((EntityRenderDispatcher) (Object) this, entity, tickDelta, hideHitbox, solidRender)) callback.setReturnValue(true);
    }
}
