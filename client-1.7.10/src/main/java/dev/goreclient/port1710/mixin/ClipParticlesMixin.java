package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.clips.Project;
import dev.goreclient.port1710.clips.Replay;
import net.minecraft.client.ParticleManager;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Particles can be left out of a clip. */
@Mixin(value = ParticleManager.class, priority = 500)
abstract class ClipParticlesMixin {
    @Inject(method = {"render(Lnet/minecraft/entity/Entity;F)V", "renderLit(Lnet/minecraft/entity/Entity;F)V"}, at = @At("HEAD"), cancellable = true, require = 2)
    private void gore$clipParticles(Entity camera, float delta, CallbackInfo ci) {
        if (Replay.hides(Project.PARTICLES)) ci.cancel();
    }
}
