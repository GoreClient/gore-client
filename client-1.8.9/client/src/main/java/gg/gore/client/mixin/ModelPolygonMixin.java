package gg.gore.client.mixin;

import gg.gore.client.performance.ModelBoxBatch;
import gg.gore.client.performance.RenderOptions;
import gg.gore.client.performance.StaticPartCache;
import net.minecraft.client.render.model.Polygon;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.Tesselator;
import net.minecraft.client.render.vertex.VertexFormat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Polygon.class)
abstract class ModelPolygonMixin {
    @Inject(method = "compile", at = @At("HEAD"), cancellable = true)
    private void gore$p04StaticPart(BufferBuilder vertices, float scale, CallbackInfo ci) {
        Polygon polygon = (Polygon) (Object) this;
        if (StaticPartCache.enabled() && RenderOptions.Feature.MODELS.enabled() && StaticPartCache.append(polygon,
                ((ModelPolygonAccessor) polygon).gore$flipsNormal(), scale, vertices)) ci.cancel();
    }

    @Redirect(method = "compile", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/vertex/BufferBuilder;begin(ILnet/minecraft/client/render/vertex/VertexFormat;)V"))
    private void gore$beginFace(BufferBuilder vertices, int mode, VertexFormat format) {
        if (!RenderOptions.Feature.MODELS.enabled() || !ModelBoxBatch.isActive(vertices)) {
            vertices.begin(mode, format);
        }
    }

    @Redirect(method = "compile", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/vertex/Tesselator;end()V"))
    private void gore$endFace(Tesselator tesselator) {
        if (!RenderOptions.Feature.MODELS.enabled() || !ModelBoxBatch.isActive(tesselator.getBuffer())) {
            tesselator.end();
        }
    }
}
