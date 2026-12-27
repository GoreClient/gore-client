package gg.gore.client.mixin;

import gg.gore.client.performance.TerrainShortIndexTrial;
import java.nio.ByteBuffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "org.embeddedt.embeddium.impl.render.chunk.compile.sorting.QuadPrimitiveType", remap = false)
abstract class TerrainShortIndexMixin {
    @Shadow @Final private boolean triangulating;

    @Inject(method = "generateSimpleIndexBuffer", at = @At("HEAD"), cancellable = true)
    private void gore$shortIndices(ByteBuffer out, int count, CallbackInfo callback) {
        if (triangulating && TerrainShortIndexTrial.ENABLED) {
            TerrainShortIndexTrial.build(out, count);
            callback.cancel();
        }
    }
}
