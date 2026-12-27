package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.FrameCap;
import dev.goreclient.port1710.performance.FramePacer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.options.GameOptions__Option;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
abstract class FrameCapLimitMixin {
    // Vanilla limits below 260 only.
    @Redirect(method = "isFramerateValid()Z", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/options/GameOptions__Option;getMax()F"), require = 1, allow = 1)
    private float gore$limitAbove260(GameOptions__Option option) {
        return FrameCap.high(((Minecraft) (Object) this).getMaxFramerate()) ? Float.MAX_VALUE : option.getMax();
    }

    /** Vanilla holds every screen without a world at 30 FPS. Gore's main menu moves, so it gets up to 120. */
    @Inject(method = "getMaxFramerate()I", at = @At("HEAD"), cancellable = true)
    private void gore$menuFrames(CallbackInfoReturnable<Integer> result) {
        int frames = gg.gore.menu.GoreTitle.frames((Minecraft) (Object) this);
        if (frames > 0) result.setReturnValue(frames);
    }

    // Display.sync keeps every cap it had. Higher ones wait here, and sync(0) then returns at once.
    @ModifyArg(method = "runGame()V", at = @At(value = "INVOKE",
        target = "Lorg/lwjgl/opengl/Display;sync(I)V", remap = false), index = 0, require = 1, allow = 1)
    private int gore$paceHighCap(int fps) {
        if (!FrameCap.high(fps)) return fps;
        FramePacer.GAME.await(fps);
        return 0;
    }
}
