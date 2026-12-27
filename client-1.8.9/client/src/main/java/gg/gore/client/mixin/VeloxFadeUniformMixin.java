package gg.gore.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import gg.gore.client.performance.RenderOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "org.embeddedt.embeddium.impl.render.chunk.shader.DefaultChunkShaderInterface", remap = false)
abstract class VeloxFadeUniformMixin {
    // Use the same duration for the per-section progress uploaded by each linked program.
    // Older renderer builds implement fading separately and have no such invocation.
    @ModifyExpressionValue(method = "<init>", remap = false,
        at = @At(value = "INVOKE", remap = false, target =
            "Lorg/embeddedt/embeddium/impl/render/chunk/terrain/TerrainRenderPass;chunkFadeInDurationMs()I"),
        require = 0, allow = 1)
    private int gore$terrainFadeDuration(int duration) {
        return RenderOptions.terrainFadeDuration(duration);
    }
}
