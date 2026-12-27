package gg.gore.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Pseudo
@Mixin(targets = "org.embeddedt.embeddium.impl.gl.shader.GlShader", remap = false)
abstract class TerrainShaderTrialMixin {
    @Unique private static final int gore$terrainShaderMode = Integer.getInteger("gore.trial.terrainShader", 0);

    @ModifyVariable(method = "compile", at = @At("HEAD"), ordinal = 1, argsOnly = true)
    private static String gore$terrainSource(String source) {
        if (gore$terrainShaderMode == 0 || !source.contains("v_RdhFactor") || !source.contains("v_MaterialMipBias"))
            return source;
        if ((gore$terrainShaderMode & 1) != 0) {
            source = source.replace("u_ProjectionMatrix * u_ModelViewMatrix * vec4(position, 1.0)",
                "u_ProjectionMatrix * (u_ModelViewMatrix * vec4(position, 1.0))");
        }
        if ((gore$terrainShaderMode & 2) != 0 && source.startsWith("#version 330")) {
            source = source.replace("out float v_Material", "flat out float v_Material")
                .replace("in float v_Material", "flat in float v_Material");
        }
        return source;
    }
}
