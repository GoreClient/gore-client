package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.clips.Export;
import dev.goreclient.port1710.clips.Moment;
import dev.goreclient.port1710.clips.Replay;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.pipeline.RenderTarget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Where a clip takes the place of the live game. */
@Mixin(Minecraft.class)
abstract class ClipGameMixin implements Export.Target {
    @Shadow private RenderTarget renderTarget;
    @Override public void gore$target(RenderTarget target) { renderTarget = target; }

    @org.spongepowered.asm.mixin.Final @Shadow private java.util.Queue tasks;
    /** This version only runs waiting jobs (skins, menus) in a game tick, and a paused clip has none. */
    @Inject(method = "runGame()V", at = @At("HEAD"), require = 1)
    private void gore$jobs(CallbackInfo ci) {
        if (!Replay.active()) return;
        while (true) {
            Runnable job;
            synchronized (tasks) { job = (Runnable) tasks.poll(); }
            if (job == null) return;
            job.run();
        }
    }

    /** The tick takes in what arrived, so everything until now belongs to it. */
    @Inject(method = "tick()V", at = @At("HEAD"), require = 1)
    private void gore$arrived(CallbackInfo ci) { dev.goreclient.port1710.clips.Clips.frame(); }

    @Redirect(method = "runGame()V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/GameRenderer;render(F)V"), require = 1, allow = 1)
    private void gore$frame(GameRenderer renderer, float part) {
        if (Replay.active()) { Replay.frame(renderer); return; }
        renderer.render(part);
        Moment.drawn((Minecraft) (Object) this, part);
    }
    @Inject(method = "openScreen", at = @At("HEAD"), cancellable = true, require = 1)
    private void gore$clipKeepsScreen(Screen next, CallbackInfo ci) {
        if (Replay.keepsScreen(next)) ci.cancel();
    }
    @Inject(method = "getTime", at = @At("HEAD"), cancellable = true, require = 1)
    private static void gore$clipTime(CallbackInfoReturnable<Long> ci) {
        long then = Replay.millis();
        if (then >= 0) ci.setReturnValue(then);
    }
}
