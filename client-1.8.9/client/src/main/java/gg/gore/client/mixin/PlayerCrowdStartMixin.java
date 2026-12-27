package gg.gore.client.mixin;

import gg.gore.client.performance.NativeParts;
import gg.gore.client.performance.PlayerCrowd;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The camera of the frame is set: from here on the helpers can work the players out. */
@Mixin(GameRenderer.class)
abstract class PlayerCrowdStartMixin {
    @Inject(method = "render(IFJ)V", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/Camera;setup(Lnet/minecraft/entity/living/player/PlayerEntity;Z)V", shift = At.Shift.AFTER), require = 1, allow = 1)
    private void gore$start(int pass, float tickDelta, long limit, CallbackInfo callback) {
        if (NativeParts.ON) PlayerCrowd.stage(tickDelta);
    }
}
