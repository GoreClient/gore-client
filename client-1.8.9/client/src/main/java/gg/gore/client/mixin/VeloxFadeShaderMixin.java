package gg.gore.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import gg.gore.client.performance.RenderOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "org.embeddedt.embeddium.impl.render.chunk.shader.ChunkShaderOptions", remap = false)
abstract class VeloxFadeShaderMixin {
    // Enable the built-in fade shader variant. Velox still checks its page layout and fog mode.
    // Older renderer builds implement fading separately and have no such invocation.
    @ModifyExpressionValue(method = "constants()Lorg/embeddedt/embeddium/impl/gl/shader/ShaderConstants;", remap = false,
        at = @At(value = "INVOKE", remap = false, target =
            "Lorg/embeddedt/embeddium/impl/render/chunk/terrain/TerrainRenderPass;chunkFadeInDurationMs()I"),
        require = 0, allow = 1)
    private int gore$terrainFadeDuration(int duration) {
        return RenderOptions.terrainFadeDuration(duration);
    }
}
