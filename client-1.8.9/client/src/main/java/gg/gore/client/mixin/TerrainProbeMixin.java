package gg.gore.client.mixin;

import gg.gore.client.performance.PipelineTrial;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "org.taumc.celeritas.lwjgl.lwjgl3.LWJGL3Service", remap = false)
abstract class TerrainProbeMixin {
    @Inject(method = "glMultiDrawElementsBaseVertex", at = @At("HEAD"), cancellable=true)
    private void gore$batch(int mode, long counts, int type, long offsets, int size, long bases, CallbackInfo ci) {
        if (PipelineTrial.PROFILE) PipelineTrial.batch(mode, counts, type, offsets, size, bases);
        if (PipelineTrial.PROFILE && gg.gore.client.performance.TerrainCoverageReplay.draw(mode, counts, type, offsets, size, bases)) {
            ci.cancel();
            return;
        }
        if (gg.gore.client.performance.TerrainShortIndexTrial.draw(mode, counts, type, offsets, size, bases)
            || gg.gore.client.performance.StableTerrainCommands.draw(mode, counts, type, offsets, size, bases)
            || (PipelineTrial.PROFILE && gg.gore.client.performance.TerrainAudit.step(mode,counts,type,offsets,size,bases))
            || gg.gore.client.performance.TerrainArrayTrial.draw(mode, counts, type, offsets, size, bases)) ci.cancel();
    }
}
