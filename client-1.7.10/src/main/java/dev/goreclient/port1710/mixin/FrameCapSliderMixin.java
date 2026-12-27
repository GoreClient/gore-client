package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.FrameCap;
import net.minecraft.client.options.GameOptions__Option;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Max Framerate goes up to 1000. The option's own maximum stays 260, which the game shows as Unlimited. */
@Mixin(GameOptions__Option.class)
abstract class FrameCapSliderMixin {
    @Inject(method = "normalize(F)F", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void gore$capToSlider(float value, CallbackInfoReturnable<Float> cir) {
        if ((Object) this == GameOptions__Option.FRAMERATE_LIMIT) cir.setReturnValue(FrameCap.toSlider(value));
    }

    @Inject(method = "denormalize(F)F", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void gore$sliderToCap(float position, CallbackInfoReturnable<Float> cir) {
        if ((Object) this == GameOptions__Option.FRAMERATE_LIMIT) cir.setReturnValue(FrameCap.fromSlider(position));
    }
}
