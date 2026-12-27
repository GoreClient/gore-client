package gg.gore.client.mixin;

import gg.gore.client.performance.ItemQuadCache;
import java.nio.ByteOrder;
import net.minecraft.client.render.entity.ItemRenderer;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.VertexFormat;
import net.minecraft.client.resource.model.BakedQuad;
import net.minecraft.client.resource.manager.ResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemRenderer.class)
abstract class ItemQuadCacheMixin {
    @Unique private static final boolean gore$p04Items = Boolean.getBoolean("gore.performance.p04ItemQuads")
            && !Boolean.getBoolean("gore.performance.p04ItemQuads.forceOff")
            && ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    @Unique private final ItemQuadCache gore$p04Cache = gore$p04Items ? new ItemQuadCache() : null;

    @Inject(method = "renderQuad", at = @At("HEAD"), cancellable = true)
    private void gore$p04Quad(BufferBuilder buffer, BakedQuad quad, int color, CallbackInfo ci) {
        if (!gore$p04Items || buffer.getClass() != BufferBuilder.class) return;
        VertexFormat f = buffer.getFormat();
        if (f != DefaultVertexFormat.BLOCK_NORMALS || f.getIntSize() != 7 || f.getElementCount() != 5
                || f.getElement(0) != DefaultVertexFormat.POSITION_ELEMENT
                || f.getElement(1) != DefaultVertexFormat.COLOR_ELEMENT
                || f.getElement(2) != DefaultVertexFormat.UV0_ELEMENT
                || f.getElement(3) != DefaultVertexFormat.NORMAL_ELEMENT
                || f.getElement(4) != DefaultVertexFormat.PADDING_ELEMENT || buffer.getDrawMode() != 7) return;
        ParticleBufferAccess access = (ParticleBufferAccess) buffer;
        if (!access.gore$p05Building() || access.gore$p05ElementIndex() != 0 || access.gore$p05Uncolored()) return;
        int[] packed = gore$p04Cache.get(quad, color);
        if (packed == null) return;
        // Same bulk method and view-position semantics as vanilla renderQuad.
        buffer.vertices(packed);
        ci.cancel();
    }

    @Inject(method = "reload", at = @At("HEAD"))
    private void gore$p04Reload(ResourceManager resources, CallbackInfo ci) {
        if (gore$p04Cache != null) gore$p04Cache.clear();
    }
}
