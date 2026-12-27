package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.ModelBoxBatch;
import net.minecraft.client.render.model.Box;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.vertex.Tesselator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ModelPart.class)
abstract class ModelPartListMixin {
    @Redirect(method = "compile(F)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/render/model/Box;compile(Lnet/minecraft/client/render/vertex/Tesselator;F)V"), require = 1, allow = 1)
    private void gore1710$joinBox(Box box, Tesselator vertices, float scale) { ModelBoxBatch.append(box, vertices, scale); }

    @Inject(method = "compile(F)V", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glEndList()V", remap = false), require = 1)
    private void gore1710$finishPart(float scale, CallbackInfo ci) { ModelBoxBatch.flush(); }
}
