package dev.goreclient.port1710.mixin;

import net.minecraft.client.sound.system.SoundEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Redirect;
import paulscode.sound.SoundSystem;

/**
 * Vanilla sends the listener's place and direction on every frame, and each call wakes the sound thread. Send them when
 * they change, and twice a second anyway, because that wake-up also drives the sound library's own cleaning.
 */
@Mixin(SoundEngine.class)
abstract class SoundListenerMixin {
    @Unique private static final long gore$REPEAT = 500_000_000L;
    @Unique private final float[] gore$sent = new float[9];
    @Unique private SoundSystem gore$system;
    @Unique private long gore$sentAt;
    @Unique private boolean gore$moved;

    @Redirect(method = "update(Lnet/minecraft/entity/living/player/PlayerEntity;F)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/sound/system/SoundEngine__System;setListenerPosition(FFF)V"), require = 1, allow = 1)
    private void gore$position(@Coerce SoundSystem system, float x, float y, float z) {
        long now = System.nanoTime();
        gore$moved = system != gore$system || now - gore$sentAt >= gore$REPEAT
            || x != gore$sent[0] || y != gore$sent[1] || z != gore$sent[2];
        if (!gore$moved) return;
        gore$system = system; gore$sentAt = now;
        gore$sent[0] = x; gore$sent[1] = y; gore$sent[2] = z;
        system.setListenerPosition(x, y, z);
    }

    @Redirect(method = "update(Lnet/minecraft/entity/living/player/PlayerEntity;F)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/sound/system/SoundEngine__System;setListenerOrientation(FFFFFF)V"), require = 1, allow = 1)
    private void gore$direction(@Coerce SoundSystem system, float lx, float ly, float lz, float ux, float uy, float uz) {
        if (!gore$moved && lx == gore$sent[3] && ly == gore$sent[4] && lz == gore$sent[5]
            && ux == gore$sent[6] && uy == gore$sent[7] && uz == gore$sent[8]) return;
        gore$sent[3] = lx; gore$sent[4] = ly; gore$sent[5] = lz;
        gore$sent[6] = ux; gore$sent[7] = uy; gore$sent[8] = uz;
        system.setListenerOrientation(lx, ly, lz, ux, uy, uz);
    }
}
