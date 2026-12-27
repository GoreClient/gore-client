package gg.gore.client.mixin;

import gg.gore.client.performance.EntityFrustumCandidate;
import net.minecraft.client.render.Culler;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.util.math.Box;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(EntityRenderer.class)
abstract class EntityFrustumMixin {
    // This is after vanilla shape selection, distance and ignoreCameraFrustum checks.
    // Renderer overrides and all world/chunk/mount decisions remain unchanged.
    @Redirect(method = "shouldRender(Lnet/minecraft/entity/Entity;Lnet/minecraft/client/render/Culler;DDD)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/Culler;isVisible(Lnet/minecraft/util/math/Box;)Z"))
    private boolean gore$p04Frustum(Culler culler, Box box) {
        return EntityFrustumCandidate.visible(culler, box);
    }
}
