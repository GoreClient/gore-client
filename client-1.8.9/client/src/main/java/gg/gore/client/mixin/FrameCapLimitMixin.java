package gg.gore.client.mixin;

import gg.gore.client.performance.FrameCap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.options.GameOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Vanilla limits below 260 only. Velox's frame limiter takes the number from Display.sync and does the waiting. */
@Mixin(Minecraft.class)
abstract class FrameCapLimitMixin {
    @Redirect(method = "isFramerateValid()Z", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/options/GameOptions$Option;getMax()F"), require = 1, allow = 1)
    private float gore$limitAbove260(GameOptions.Option option) {
        return FrameCap.high(((Minecraft) (Object) this).getMaxFramerate()) ? Float.MAX_VALUE : option.getMax();
    }

    /** Vanilla holds every screen without a world at 30 FPS. Gore's main menu moves, so it gets up to 120. */
    @Inject(method = "getMaxFramerate()I", at = @At("HEAD"), cancellable = true)
    private void gore$menuFrames(CallbackInfoReturnable<Integer> result) {
        int frames = gg.gore.menu.GoreTitle.frames((Minecraft) (Object) this);
        if (frames > 0) result.setReturnValue(frames);
    }
}
