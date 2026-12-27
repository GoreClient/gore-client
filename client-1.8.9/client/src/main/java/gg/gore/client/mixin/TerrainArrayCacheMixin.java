package gg.gore.client.mixin;

import gg.gore.client.performance.TerrainArrayTrial;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "org.embeddedt.embeddium.impl.gl.device.DirectMultiDrawBatch", remap = false)
abstract class TerrainArrayCacheMixin {
    @Unique private TerrainArrayTrial.Packet gore$packet;
    @Unique private int gore$reuse;

    @Inject(method = {"upload", "appendDrawCommand", "mergeIntoLastCommand", "delete"}, at = @At("HEAD"))
    private void gore$resetArrayCache(CallbackInfo callback) {
        gg.gore.client.performance.StableTerrainCommands.invalidate();
        gore$packet = null;
        gore$reuse = 0;
    }

    @Inject(method = "execute", at = @At("HEAD"), cancellable = true)
    private void gore$startArrayCache(CallbackInfo callback) {
        if (gg.gore.client.performance.StableTerrainCommands.ENABLED) {
            if (gg.gore.client.performance.StableTerrainCommands.skipEmpty(this)) {
                callback.cancel();
                return;
            }
            gg.gore.client.performance.StableTerrainCommands.owner = this;
        }
        if (!TerrainArrayTrial.CACHE || !TerrainArrayTrial.shouldDraw()) return;
        if (gore$packet == null && ++gore$reuse >= 4) gore$packet = new TerrainArrayTrial.Packet();
        TerrainArrayTrial.active = gore$packet;
    }

    @Inject(method = "execute", at = @At("RETURN"))
    private void gore$finishArrayCache(CallbackInfo callback) {
        TerrainArrayTrial.active = null;
        gg.gore.client.performance.StableTerrainCommands.owner = null;
    }
}
