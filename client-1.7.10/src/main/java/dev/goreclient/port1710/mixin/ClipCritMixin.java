package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.clips.Moment;
import net.minecraft.client.entity.living.player.InputClientPlayerEntity;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(InputClientPlayerEntity.class)
abstract class ClipCritMixin {
    @Inject(method = "addCritParticles", at = @At("HEAD"), require = 1)
    private void gore$crit(Entity target, CallbackInfo ci) { Moment.crit(target, false); }
    @Inject(method = "addEnchantedCritParticles", at = @At("HEAD"), require = 1)
    private void gore$sharp(Entity target, CallbackInfo ci) { Moment.crit(target, true); }
}
