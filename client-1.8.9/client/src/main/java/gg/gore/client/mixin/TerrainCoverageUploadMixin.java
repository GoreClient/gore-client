package gg.gore.client.mixin;

import gg.gore.client.performance.TerrainCoverageReplay;
import java.util.Collection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "org.embeddedt.embeddium.impl.render.chunk.region.RenderRegionManager$MeshUploader", remap = false)
abstract class TerrainCoverageUploadMixin {
    @Inject(method = "processResults", at = @At("HEAD"))
    private void gore$invalidateTerrainReplay(Collection<?> results, CallbackInfo callback) {
        if (!results.isEmpty()) {
            TerrainCoverageReplay.invalidate();
            gg.gore.client.performance.StableTerrainCommands.invalidate();
        }
    }
}
