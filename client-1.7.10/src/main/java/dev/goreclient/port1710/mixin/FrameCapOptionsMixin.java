package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.FrameCap;
import net.minecraft.client.options.GameOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameOptions.class)
abstract class FrameCapOptionsMixin {
    @Shadow public int fpsLimit;
    @Shadow public boolean vsync;

    /** A new game starts without VSync and without a limit. Whatever options.txt says is read after this and wins. */
    @Inject(method = "load()V", at = @At("HEAD"))
    private void gore$newGame(CallbackInfo ci) {
        fpsLimit = FrameCap.UNLIMITED;
        vsync = false;
    }

    @Inject(method = "load()V", at = @At("RETURN"))
    private void gore$checkSavedCap(CallbackInfo ci) {
        fpsLimit = FrameCap.fromFile(fpsLimit);
    }
}
