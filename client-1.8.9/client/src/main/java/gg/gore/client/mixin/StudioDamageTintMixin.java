package gg.gore.client.mixin;

import gg.gore.client.studio.StudioVisuals;
import java.nio.FloatBuffer;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.entity.living.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntityRenderer.class)
abstract class StudioDamageTintMixin {
    @Shadow protected FloatBuffer tintBuffer;

    @Inject(method = "setupOverlayColor(Lnet/minecraft/entity/living/LivingEntity;FZ)Z",
        at = @At(value = "INVOKE", target = "Ljava/nio/FloatBuffer;put(F)Ljava/nio/FloatBuffer;",
                ordinal = 3, shift = At.Shift.AFTER, remap = false), require = 1, allow = 1)
    private void gore$tintHurtModel(LivingEntity entity, float delta, boolean layers,
            CallbackInfoReturnable<Boolean> ci) {
        StudioVisuals.damage(tintBuffer, entity, delta);
    }
}
