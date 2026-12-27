package gg.gore.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "org.embeddedt.embeddium.impl.gl.shader.uniform.GlUniformInt", remap = false)
abstract class TerrainUniformIntMixin {
    @Unique private static final boolean gore$enabled = Boolean.getBoolean("gore.trial.staticUniforms");
    @Unique private boolean gore$valid;
    @Unique private int gore$value;

    @Inject(method = "setInt", at = @At("HEAD"), cancellable = true)
    private void gore$avoidRepeatedUpload(int value, CallbackInfo callback) {
        if (!gore$enabled) return;
        if (gore$valid && gore$value == value) {
            callback.cancel();
            return;
        }
        gore$value = value;
        gore$valid = true;
    }
}
