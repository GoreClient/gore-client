package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.RenderOptions.Feature;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.GameRenderer;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

/** Leaves out work the game loop repeats every frame, and keeps full screen when another window is in front. */
@Mixin(Minecraft.class)
abstract class GameLoopTrimMixin {
    @Unique private static final boolean gore1710$keepTurn = !Boolean.getBoolean("gore.performance.keepTurn.forceOff")
        && Runtime.getRuntime().availableProcessors() >= 4;
    @Unique private static boolean gore1710$ahead;

    // The game gives its core away after every frame. With other threads busy it can take 10 ms or more to get it back.
    // It also stands one step above them, so a chunk builder does not push it aside in the middle of a frame.
    @Redirect(method = "runGame()V", at = @At(value = "INVOKE", target = "Ljava/lang/Thread;yield()V", remap = false))
    private void gore1710$keepTurn() {
        if (!gore1710$keepTurn) { Thread.yield(); return; }
        if (!gore1710$ahead) {
            gore1710$ahead = true;
            try { Thread.currentThread().setPriority(Thread.NORM_PRIORITY + 2); } catch (SecurityException kept) { }
        }
    }

    // The world pass clears the window again, with the right fog colour, before it draws anything.
    @Redirect(method="runGame()V",at=@At(value="INVOKE",
        target="Lorg/lwjgl/opengl/GL11;glClear(I)V",remap=false),require=1,allow=1)
    private void gore1710$clearWindow(int mask) {
        Minecraft game=(Minecraft)(Object)this;
        if(!Feature.SINGLE_CLEAR.enabled() || game.world==null || game.skipGameRender || game.options.fboEnable
            || game.options.anaglyph || game.screen!=null)GL11.glClear(mask);
    }

    // This version leaves full screen for good as soon as another window is in front. The window comes back by itself, as on 1.8.9.
    @Redirect(method="runGame()V",at=@At(value="INVOKE",target="Lorg/lwjgl/opengl/Display;isActive()Z",remap=false),require=1,allow=1)
    private boolean gore1710$keepFullscreen() { return true; }

    // Clears depth and sets up a projection for a broadcast's viewer count, broadcasting or not.
    @Redirect(method="runGame()V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/render/GameRenderer;renderStreamOverlay(F)V"),require=1,allow=1)
    private void gore1710$streamOverlay(GameRenderer renderer,float delta) {
        Minecraft game=(Minecraft)(Object)this;
        if(!Feature.SINGLE_CLEAR.enabled() || game.world==null || game.screen!=null || game.options.anaglyph
            || game.getTwitchStream().isBroadcasting())renderer.renderStreamOverlay(delta);
    }
}
