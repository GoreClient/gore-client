package gg.gore.client.mixin;

import gg.gore.client.performance.ArmorMerge;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.entity.living.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntityRenderer.class)
abstract class ArmorMergeNameMixin {
    @Inject(method = "renderNameTag(Lnet/minecraft/entity/living/LivingEntity;DDD)V", at = @At("HEAD"), cancellable = true)
    private void gore$later(LivingEntity subject, double x, double y, double z, CallbackInfo callback) {
        if (ArmorMerge.name((LivingEntityRenderer<?>) (Object) this, subject, x, y, z)) callback.cancel();
    }
}
