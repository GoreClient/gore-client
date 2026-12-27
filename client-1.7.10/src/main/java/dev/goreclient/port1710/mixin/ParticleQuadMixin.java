package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.ParticleCrowd;
import dev.goreclient.port1710.studio.ParticleStyle;
import net.minecraft.client.entity.particle.Particle;
import net.minecraft.client.render.texture.Sprite;
import net.minecraft.client.render.vertex.Tesselator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Particle.class)
abstract class ParticleQuadMixin {
    @Shadow protected int spriteRow, spriteColumn;
    @Shadow protected float red, green, blue, alpha;
    @Shadow protected Sprite sprite;

    @Inject(method = "render(Lnet/minecraft/client/render/vertex/Tesselator;FFFFFF)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void gore1710$quad(Tesselator into, float delta, float rx, float ry, float rz, float ux, float uz, CallbackInfo callback) {
        if (into == Tesselator.INSTANCE) return;
        Particle self = (Particle) (Object) this;
        float a0 = spriteRow / 16f, a1 = a0 + 0.0624375f, b0 = spriteColumn / 16f, b1 = b0 + 0.0624375f;
        if (sprite != null) {
            a0 = sprite.getUMin(); a1 = sprite.getUMax(); b0 = sprite.getVMin(); b1 = sprite.getVMax();
        }
        if (ParticleCrowd.quad(into, self.lastX + (self.x - self.lastX) * delta, self.lastY + (self.y - self.lastY) * delta, self.lastZ + (self.z - self.lastZ) * delta,
                ((ParticleStyle) self).gore$size(), a0, a1, b0, b1, red, green, blue, alpha)) callback.cancel();
    }
}
