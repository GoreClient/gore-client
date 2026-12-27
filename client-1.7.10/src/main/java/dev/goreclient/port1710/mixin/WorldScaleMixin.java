package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.WorldScale;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** The world sets the drawing area to the whole window; with WorldScale on, it is the smaller picture. */
@Mixin(GameRenderer.class)
abstract class WorldScaleMixin {
    @ModifyArg(method = "renderWorld(FJ)V", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glViewport(IIII)V", remap = false), index = 2, require = 1)
    private int gore1710$scaledWidth(int width) { return WorldScale.width(width); }

    @ModifyArg(method = "renderWorld(FJ)V", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glViewport(IIII)V", remap = false), index = 3, require = 1)
    private int gore1710$scaledHeight(int height) { return WorldScale.height(height); }
}
