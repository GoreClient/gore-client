package gg.gore.client.mixin;

import gg.gore.client.performance.ModelBoxBatch;
import gg.gore.client.performance.RenderOptions;
import net.minecraft.client.render.model.Box;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.vertex.BufferBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ModelPart.class)
abstract class ModelPartMixin {
    @Redirect(method = "compile(F)V", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/model/Box;compile(Lnet/minecraft/client/render/vertex/BufferBuilder;F)V"))
    private void gore$compileBox(Box box, BufferBuilder vertices, float scale) {
        if (RenderOptions.Feature.MODELS.enabled() && box.getClass() == Box.class) {
            ModelBoxBatch.append(box, vertices, scale);
        } else {
            ModelBoxBatch.flush();
            box.compile(vertices, scale);
        }
    }

    @Inject(method = "compile(F)V", at = @At(value = "INVOKE",
        target = "Lorg/lwjgl/opengl/GL11;glEndList()V", remap = false))
    private void gore$finishModelPart(float scale, CallbackInfo callback) {
        ModelBoxBatch.flush();
    }
}
