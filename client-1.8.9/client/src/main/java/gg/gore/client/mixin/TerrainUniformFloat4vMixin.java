package gg.gore.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "org.embeddedt.embeddium.impl.gl.shader.uniform.GlUniformFloat4v", remap = false)
abstract class TerrainUniformFloat4vMixin {
    @Unique private static final boolean gore$enabled = Boolean.getBoolean("gore.trial.staticUniforms");
    @Unique private boolean gore$valid;
    @Unique private int gore$a, gore$b, gore$c, gore$d;

    @Inject(method = "set([F)V", at = @At("HEAD"), cancellable = true)
    private void gore$avoidRepeatedUpload(float[] value, CallbackInfo callback) {
        if (!gore$enabled) return;
        if (value == null || value.length != 4) {
            gore$valid = false;
            return;
        }
        int a = Float.floatToRawIntBits(value[0]), b = Float.floatToRawIntBits(value[1]);
        int c = Float.floatToRawIntBits(value[2]), d = Float.floatToRawIntBits(value[3]);
        if (gore$valid && gore$a == a && gore$b == b && gore$c == c && gore$d == d) {
            callback.cancel();
            return;
        }
        gore$a = a; gore$b = b; gore$c = c; gore$d = d;
        gore$valid = true;
    }
}
