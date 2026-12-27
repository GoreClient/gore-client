package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.TntTimer;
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
    @Unique private boolean gore1710$seen;

    @Inject(method = "tick()V", at = @At("HEAD"), require = 1, allow = 1)
    private void gore1710$fuse(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (!self.world.isMultiplayer) return;
        fuseTimer = TntTimer.fuse(self.getNetworkId(), fuseTimer, !gore1710$seen);
        gore1710$seen = true;
    }
}
