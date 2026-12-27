package gg.gore.client.performance.p05;

import net.minecraft.client.entity.particle.*;

/** Exact vanilla classes whose inherited or explicit super call reaches Particle.render. */
public final class ParticleBaseEligibility {
    private ParticleBaseEligibility() {}

    public static boolean added(Class<?> kind) {
        return kind == EnchantingParticle.class || kind == ExplosionParticle.class
                || kind == WakeParticle.class || kind == WaterSplashParticle.class
                || kind == CriticalHitParticle.class || kind == EmotionParticle.class
                || kind == FlameParticle.class || kind == NoteParticle.class
                || kind == PortalParticle.class || kind == CloudParticle.class
                || kind == SmokeParticle.class || kind == LargeSmokeParticle.class
                || kind == SpellParticle.class || kind == RedstoneParticle.class
                || kind == SnowShovelParticle.class || kind == LavaParticle.class
                || kind == FireworksParticles.Spark.class;
    }
}
