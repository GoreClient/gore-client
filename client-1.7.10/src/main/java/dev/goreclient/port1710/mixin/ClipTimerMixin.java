package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.clips.Replay;
import net.minecraft.client.TickTimer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While a clip plays, its own clock says when the world moves. */
@Mixin(TickTimer.class)
abstract class ClipTimerMixin {
    @Shadow public int ticksThisFrame;
    @Shadow public float partialTick;
    @Inject(method = "advance", at = @At("RETURN"), require = 1)
    private void gore$clip(CallbackInfo ci) {
        if (!Replay.active()) return;
        ticksThisFrame = 0;
        partialTick = Replay.part();
    }
}
