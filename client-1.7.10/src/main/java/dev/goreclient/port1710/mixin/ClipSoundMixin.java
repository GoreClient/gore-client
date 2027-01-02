package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.clips.Moment;
import dev.goreclient.port1710.clips.Replay;
import net.minecraft.client.sound.instance.SoundInstance;
import net.minecraft.client.sound.system.SoundManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SoundManager.class)
abstract class ClipSoundMixin {
    @Inject(method = {"play(Lnet/minecraft/client/sound/instance/SoundInstance;)V"}, at = @At("HEAD"), cancellable = true, require = 1)
    private void gore$clip(SoundInstance sound, CallbackInfo ci) {
        if (Replay.mute(sound)) ci.cancel(); else if (!Replay.active()) Moment.sound(sound);
    }
    @Inject(method = {"play(Lnet/minecraft/client/sound/instance/SoundInstance;I)V"}, at = @At("HEAD"), cancellable = true, require = 1)
    private void gore$clipLater(SoundInstance sound, int delay, CallbackInfo ci) {
        if (Replay.mute(sound)) ci.cancel(); else if (!Replay.active()) Moment.sound(sound);
    }
}
