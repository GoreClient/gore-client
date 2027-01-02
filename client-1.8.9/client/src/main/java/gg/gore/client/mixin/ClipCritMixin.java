package gg.gore.client.mixin;

import gg.gore.client.clips.Moment;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalClientPlayerEntity.class)
abstract class ClipCritMixin {
    @Inject(method = "addCritParticles", at = @At("HEAD"), require = 1)
    private void gore$crit(Entity target, CallbackInfo ci) { Moment.crit(target, false); }
    @Inject(method = "addEnchantedCritParticles", at = @At("HEAD"), require = 1)
    private void gore$sharp(Entity target, CallbackInfo ci) { Moment.crit(target, true); }
}
