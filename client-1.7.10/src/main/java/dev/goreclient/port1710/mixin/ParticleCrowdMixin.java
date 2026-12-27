package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.ParticleCrowd;
import java.util.List;
import net.minecraft.client.ParticleManager;
import net.minecraft.client.render.texture.TextureManager;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ParticleManager.class)
abstract class ParticleCrowdMixin implements ParticleCrowd.Holder {
    @Shadow private List[] particles;
    @Shadow private TextureManager textureManager;

    @Override public List[] gore$lists() { return particles; }

    @Inject(method = "render(Lnet/minecraft/entity/Entity;F)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void gore1710$together(Entity camera, float delta, CallbackInfo callback) {
        if (ParticleCrowd.draw(particles, textureManager, camera, delta)) callback.cancel();
    }

    @Inject(method = "setWorld(Lnet/minecraft/world/World;)V", at = @At("HEAD"), require = 1)
    private void gore1710$forget(World world, CallbackInfo callback) { ParticleCrowd.forget(); }
}
