package dev.goreclient.port1710.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.goreclient.port1710.performance.RenderOptions;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;

/** Chunk Fade: the shader variant and its uniforms must agree on one duration. */
@Pseudo
@Mixin(targets="org.embeddedt.embeddium.impl.render.chunk.shader.DefaultChunkShaderInterface",remap=false)
abstract class VeloxFadeUniformMixin {
    @ModifyExpressionValue(method="<init>",remap=false,at=@At(value="INVOKE",remap=false,
        target="Lorg/embeddedt/embeddium/impl/render/chunk/terrain/TerrainRenderPass;chunkFadeInDurationMs()I"),
        require=0,allow=1)
    private int gore$terrainFadeDuration(int duration){return RenderOptions.terrainFadeDuration(duration);}
}
