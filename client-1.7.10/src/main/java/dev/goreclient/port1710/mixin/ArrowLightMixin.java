package dev.goreclient.port1710.mixin;

import net.minecraft.client.render.entity.LivingEntityRenderer;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Arrows in a body turned the lights on again inside the body's own matrix, so everybody drawn after it was lit from below. */
@Mixin(LivingEntityRenderer.class)
abstract class ArrowLightMixin {
    @Redirect(method = "renderStuckArrows", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/platform/Lighting;turnOn()V"), require = 0, expect = 1)
    private void gore1710$onAgain() {
        GL11.glEnable(GL11.GL_LIGHTING);
        GL11.glEnable(GL11.GL_LIGHT0);
        GL11.glEnable(GL11.GL_LIGHT1);
        GL11.glEnable(GL11.GL_COLOR_MATERIAL);
    }
}
