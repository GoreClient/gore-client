package gg.gore.client.mixin;

import gg.gore.client.studio.TntTimer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.PrimedTntEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Gives TNT the fuse the server told us. Only the copy on our screen; the server alone decides when it goes off. */
@Mixin(PrimedTntEntity.class)
abstract class TntFuseMixin {
    @Shadow public int fuseTimer;
    @Unique private boolean gore$seen;

    @Inject(method = "tick()V", at = @At("HEAD"), require = 1, allow = 1)
    private void gore$fuse(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (!self.world.isClient) return;
        fuseTimer = TntTimer.fuse(self.getNetworkId(), fuseTimer, !gore$seen);
        gore$seen = true;
    }
}
