package gg.gore.client.mixin;

import gg.gore.client.performance.WorldScale;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** The world sets the drawing area to the whole window; with WorldScale on, it is the smaller picture. */
@Mixin(GameRenderer.class)
abstract class WorldScaleMixin {
    @ModifyArg(method = "render(IFJ)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/platform/GlStateManager;viewport(IIII)V"), index = 2, require = 1)
    private int gore$scaledWidth(int width) { return WorldScale.width(width); }

    @ModifyArg(method = "render(IFJ)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/platform/GlStateManager;viewport(IIII)V"), index = 3, require = 1)
    private int gore$scaledHeight(int height) { return WorldScale.height(height); }
}
