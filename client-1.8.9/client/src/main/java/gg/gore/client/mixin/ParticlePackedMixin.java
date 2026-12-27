package gg.gore.client.mixin;

import gg.gore.client.performance.ParticleCrowd;
import gg.gore.client.performance.p05.ParticleQuad;
import gg.gore.client.studio.ParticleStyle;
import gg.gore.client.performance.p05.ParticleBaseEligibility;
import gg.gore.client.performance.p05.P05StackGuard;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import net.minecraft.client.entity.particle.*;
import net.minecraft.client.render.texture.TextureAtlasSprite;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.VertexFormat;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Particle.class)
abstract class ParticlePackedMixin {
    @Unique private static final boolean gore$p05Enabled = Boolean.getBoolean("gore.performance.p05PackedParticles")
            && !Boolean.getBoolean("gore.performance.p05PackedParticles.forceOff")
            && ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    @Unique private static final boolean gore$p05Expanded = Boolean.getBoolean("gore.performance.p05ExpandedParticles")
            && !Boolean.getBoolean("gore.performance.p05ExpandedParticles.forceOff")
            && ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    @Unique private static final ThreadLocal<int[]> gore$p05Scratch = ThreadLocal.withInitial(() -> new int[ParticleQuad.INTS]);
    @Shadow protected int spriteRow, spriteColumn;
    @Shadow protected float size, red, green, blue, alpha;
    @Shadow protected TextureAtlasSprite sprite;

    @Inject(method = "render(Lnet/minecraft/client/render/vertex/BufferBuilder;Lnet/minecraft/entity/Entity;FFFFFF)V",
            at = @At("HEAD"), cancellable = true)
    private void gore$p05PackedQuad(BufferBuilder buffer, Entity camera, float delta,
            float rx, float ry, float rz, float ux, float uz, CallbackInfo ci) {
        Particle self = (Particle) (Object) this;
        if (buffer instanceof ParticleCrowd.Piece) {
            float a0 = spriteRow / 16f, a1 = a0 + 0.0624375f, b0 = spriteColumn / 16f, b1 = b0 + 0.0624375f;
            if (sprite != null) {
                a0 = sprite.getUMin(); a1 = sprite.getUMax(); b0 = sprite.getVMin(); b1 = sprite.getVMax();
            }
            ((ParticleCrowd.Piece) buffer).quad((float) (self.lastX + (self.x - self.lastX) * delta - Particle.lerpCameraX),
                    (float) (self.lastY + (self.y - self.lastY) * delta - Particle.lerpCameraY), (float) (self.lastZ + (self.z - self.lastZ) * delta - Particle.lerpCameraZ),
                    ((ParticleStyle) self).gore$size(), a0, a1, b0, b1, (int) (red * 255f) & 255 | ((int) (green * 255f) & 255) << 8 | ((int) (blue * 255f) & 255) << 16
                    | (int) (alpha * 255f) << 24, self.getLightLevel(delta));
            ci.cancel();
            return;
        }
        if (!gore$p05Enabled && !gore$p05Expanded) return;
        Class<?> kind = self.getClass();
        // Existing inherited paths and separately enabled exact mapped classes whose
        // own render methods either inherit or invoke this base method.
        boolean original = kind == Particle.class || kind == WaterBubbleParticle.class
                || kind == SuspendedParticle.class || kind == DepthSuspendParticle.class
                || kind == RainSplashParticle.class || kind == LiquidDripParticle.class;
        if (!(gore$p05Enabled && original) && !(gore$p05Expanded && ParticleBaseEligibility.added(kind)
                && P05StackGuard.allowed())) return;
        if (buffer.getClass() != BufferBuilder.class || !(buffer instanceof ParticleBufferAccess)) return;
        if (sprite != null && sprite.getClass() != TextureAtlasSprite.class) return;
        VertexFormat format = buffer.getFormat();
        if (format != DefaultVertexFormat.PARTICLE || format.getIntSize() != 7 || format.getElementCount() != 4
                || format.getElement(0) != DefaultVertexFormat.POSITION_ELEMENT
                || format.getElement(1) != DefaultVertexFormat.UV0_ELEMENT
                || format.getElement(2) != DefaultVertexFormat.COLOR_ELEMENT
                || format.getElement(3) != DefaultVertexFormat.UV1_ELEMENT || buffer.getDrawMode() != 7) return;
        ParticleBufferAccess access = (ParticleBufferAccess) buffer;
        if (!access.gore$p05Building() || access.gore$p05Uncolored() || access.gore$p05ElementIndex() != 0) return;
        IntBuffer ints = access.gore$p05Ints();
        // Never take ownership of buffer growth; retain a full spare vertex as the fluent path does.
        if (((long) buffer.getVertexCount() + 5) * 7 > ints.limit() || ints.remaining() < ParticleQuad.INTS) return;
        float u0 = spriteRow / 16f, u1 = u0 + 0.0624375f;
        float v0 = spriteColumn / 16f, v1 = v0 + 0.0624375f;
        if (sprite != null) {
            u0 = sprite.getUMin(); u1 = sprite.getUMax(); v0 = sprite.getVMin(); v1 = sprite.getVMax();
        }
        float x = (float) (self.lastX + (self.x - self.lastX) * delta - Particle.lerpCameraX);
        float y = (float) (self.lastY + (self.y - self.lastY) * delta - Particle.lerpCameraY);
        float z = (float) (self.lastZ + (self.z - self.lastZ) * delta - Particle.lerpCameraZ);
        int light = self.getLightLevel(delta);
        int[] packed = gore$p05Scratch.get();
        ParticleQuad.pack(packed, x, y, z, ((ParticleStyle) self).gore$size(), rx, ry, rz, ux, uz, u0, u1, v0, v1,
                red, green, blue, alpha, light, access.gore$p05OffsetX(), access.gore$p05OffsetY(), access.gore$p05OffsetZ());
        int position = ints.position();
        buffer.vertices(packed);
        ints.position(position); // fluent calls don't advance this view; preserve mixed-path state.
        ci.cancel();
    }
}
