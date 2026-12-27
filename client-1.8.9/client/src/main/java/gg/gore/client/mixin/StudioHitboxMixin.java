package gg.gore.client.mixin;

import gg.gore.client.studio.StudioConfig.Mod;
import gg.gore.client.studio.StudioHitboxes;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderDispatcher.class)
abstract class StudioHitboxMixin {
    // Request the existing visible-entity pass without overwriting the user's
    // F3+B preference. Vanilla's invisible and suppressed-render gates remain.
    @Redirect(method = "render(Lnet/minecraft/entity/Entity;DDDFFZ)Z", at = @At(value = "FIELD",
        target = "Lnet/minecraft/client/render/entity/EntityRenderDispatcher;renderHitboxes:Z"))
    private boolean gore$showBoxes(EntityRenderDispatcher dispatcher) {
        return Mod.HITBOX.enabled || dispatcher.shouldRenderHitboxes();
    }

    @Inject(method = "renderHitbox(Lnet/minecraft/entity/Entity;DDDFF)V", at = @At("HEAD"), cancellable = true)
    private void gore$styleHitbox(Entity entity, double x, double y, double z, float yaw, float delta, CallbackInfo ci) {
        if (!Mod.HITBOX.enabled) return;
        ci.cancel();
        StudioHitboxes.draw(entity, x, y, z, delta);
    }
}
