package gg.gore.client.mixin;

import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import net.minecraft.client.ParticleManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Vanilla compares every particle with every finished one. With thousands of particles that alone causes a stutter. */
@Mixin(ParticleManager.class)
abstract class ParticleCleanupMixin {
    @Redirect(method = "tickParticles(Ljava/util/List;)V", at = @At(value = "INVOKE",
        target = "Ljava/util/List;removeAll(Ljava/util/Collection;)Z", remap = false), require = 1, allow = 1)
    private boolean gore$removeFinished(List<?> particles, Collection<?> finished) {
        if (finished.isEmpty()) return false;
        Set<Object> gone = Collections.newSetFromMap(new IdentityHashMap<>(finished.size() * 2));
        gone.addAll(finished);
        return particles.removeIf(gone::contains);
    }
}
