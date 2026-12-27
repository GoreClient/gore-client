package gg.gore.client.mixin;

import gg.gore.client.performance.FrameCap;
import net.minecraft.client.options.GameOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Max Framerate goes up to 1000. The option's own maximum stays 260, which the game shows as Unlimited. */
@Mixin(GameOptions.Option.class)
abstract class FrameCapSliderMixin {
    @Inject(method = "normalize(F)F", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void gore$capToSlider(float value, CallbackInfoReturnable<Float> cir) {
        if ((Object) this == GameOptions.Option.FRAMERATE_LIMIT) cir.setReturnValue(FrameCap.toSlider(value));
    }

    @Inject(method = "denormalize(F)F", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void gore$sliderToCap(float position, CallbackInfoReturnable<Float> cir) {
        if ((Object) this == GameOptions.Option.FRAMERATE_LIMIT) cir.setReturnValue(FrameCap.fromSlider(position));
    }
}
