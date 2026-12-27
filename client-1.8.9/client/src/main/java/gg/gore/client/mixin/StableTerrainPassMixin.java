package gg.gore.client.mixin;

import gg.gore.client.performance.StableTerrainCommands;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "org.embeddedt.embeddium.impl.render.chunk.DefaultChunkRenderer", remap = false)
abstract class StableTerrainPassMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void gore$beginStableTerrain(@Coerce Object matrices, @Coerce Object commandList,
                                         @Coerce Object renderLists, @Coerce Object pass,
                                         @Coerce Object occlusionCamera, @Coerce Object camera, CallbackInfo callback) {
        StableTerrainCommands.begin(matrices, pass, camera);
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void gore$endStableTerrain(CallbackInfo callback) {
        StableTerrainCommands.end();
    }
}
