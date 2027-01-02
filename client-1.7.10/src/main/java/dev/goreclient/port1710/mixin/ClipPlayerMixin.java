package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.clips.Replay;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.entity.PlayerRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The free camera of a clip does not show the inside of your own head when it is in your eyes. */
@Mixin(PlayerRenderer.class)
abstract class ClipPlayerMixin {
    @Inject(method = "render(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;DDDFF)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void gore$free(ClientPlayerEntity player, double x, double y, double z, float yaw, float delta, CallbackInfo ci) {
        if (player == Minecraft.getInstance().player && Replay.tooClose()) ci.cancel();
    }
}
