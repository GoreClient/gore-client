package gg.gore.client.mixin;

import net.minecraft.client.render.entity.layer.StuckArrowLayer;
import net.minecraft.client.render.platform.GlStateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * After the arrows stuck in somebody the game sets up its two lamps again, but inside that body's upside-down space: from
 * then on everybody else was lit from below. The lamps only have to go on again where they were.
 */
@Mixin(StuckArrowLayer.class)
abstract class ArrowLightMixin {
    @Redirect(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/platform/Lighting;turnOn()V"), require = 0, expect = 1)
    private void gore$onAgain() {
        GlStateManager.enableLighting();
        GlStateManager.enableLight(0);
        GlStateManager.enableLight(1);
        GlStateManager.enableColorMaterial();
    }
}
