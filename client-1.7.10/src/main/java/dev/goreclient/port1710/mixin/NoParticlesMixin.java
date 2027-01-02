package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
import net.minecraft.client.ParticleManager;
import net.minecraft.client.entity.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every particle goes through here before it is kept, so they cost nothing at all when they are off. */
@Mixin(ParticleManager.class)
abstract class NoParticlesMixin {
    @Inject(method="add(Lnet/minecraft/client/entity/particle/Particle;)V",at=@At("HEAD"),cancellable=true,require=1)
    private void gore1710$none(Particle particle,CallbackInfo callback) { if(Mod.NO_PARTICLES.enabled)callback.cancel(); }
}
