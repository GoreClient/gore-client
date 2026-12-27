package gg.gore.client.mixin;

import gg.gore.client.performance.GroundShadows;
import gg.gore.client.performance.RenderOptions;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderer.class)
abstract class MaxFpsShadowsMixin {
    @Inject(method = "renderShadow", at = @At("HEAD"), cancellable = true)
    private void gore$skipDistantShadow(Entity entity, double x, double y, double z,
            float opacity, float tickDelta, CallbackInfo callback) {
        if (RenderOptions.Feature.SHADOWS.enabled() && x*x + y*y + z*z > 24.0 * 24.0
                || GroundShadows.add((EntityRenderer<?>) (Object) this, entity, x, y, z, opacity, tickDelta)) callback.cancel();
    }
}
