package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.ModelBoxBatch;
import net.minecraft.client.render.model.Polygon;
import net.minecraft.client.render.vertex.Tesselator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(Polygon.class)
abstract class ModelFaceListMixin {
    @Redirect(method = "compile", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/vertex/Tesselator;begin()V"), require = 1, allow = 1)
    private void gore1710$beginFace(Tesselator vertices) { if (!ModelBoxBatch.isOpen(vertices)) vertices.begin(); }

    @Redirect(method = "compile", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/vertex/Tesselator;end()I"), require = 1, allow = 1)
    private int gore1710$endFace(Tesselator vertices) { return ModelBoxBatch.isOpen(vertices) ? 0 : vertices.end(); }
}
