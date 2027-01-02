package gg.gore.client.mixin;

import gg.gore.client.clips.Replay;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.entity.PlayerRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The free camera of a clip sees your own player too. */
@Mixin(PlayerRenderer.class)
abstract class ClipPlayerMixin {
    @Redirect(method = "render(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;DDDFF)V", require = 1, allow = 1,
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;isLocal()Z"))
    private boolean gore$free(ClientPlayerEntity player) { return player.isLocal() && !Replay.showsMe(); }
}
