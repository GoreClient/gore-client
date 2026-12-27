package gg.gore.client.mixin;

import gg.gore.client.performance.p05.FastCloudMesh;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import net.minecraft.client.render.vertex.VertexFormat;
import net.minecraft.client.render.world.WorldRenderer;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

@Mixin(WorldRenderer.class)
abstract class FastCloudMixin {
    @Unique private static final boolean gore$p05FastCloudEnabled = Boolean.getBoolean("gore.performance.p05FastCloudMesh")
            && !Boolean.getBoolean("gore.performance.p05FastCloudMesh.forceOff")
            && ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    @Unique private FastCloudMesh gore$p05CloudMesh;

    // Keep vanilla's dimension check, fancy dispatch, camera, weather, texture,
    // blend setup, anaglyph conversion and begin(). Replace only the fixed loop
    // and execute the same terminal draw and state calls.
    @Inject(method = "renderClouds(FI)V", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/render/vertex/BufferBuilder;begin(ILnet/minecraft/client/render/vertex/VertexFormat;)V"),
            locals = LocalCapture.CAPTURE_FAILSOFT, cancellable = true, require = 0)
    private void gore$p05FastCloudMesh(float delta, int pass, CallbackInfo ci,
            float cameraY, int cellSize, int cells, Tesselator tess, BufferBuilder buffer, Vec3d color,
            float red, float green, float blue, float scale, double time, double wrappedX, double wrappedZ,
            int wrapX, int wrapZ, float height, float scrollU, float scrollV) {
        if (!gore$p05FastCloudEnabled || ((Object)this).getClass() != WorldRenderer.class
                || tess.getClass() != Tesselator.class || buffer.getClass() != BufferBuilder.class
                || cellSize != 32 || cells != 8 || scale != 1f/2048f || buffer.getVertexCount() != 0
                || !Float.isFinite(height) || !Float.isFinite(scrollU) || !Float.isFinite(scrollV)
                || !Float.isFinite(red) || !Float.isFinite(green) || !Float.isFinite(blue)) return;
        VertexFormat format = buffer.getFormat();
        if (format != DefaultVertexFormat.POSITION_TEX_COLOR || format.getIntSize() != 6
                || format.getElementCount() != 3 || format.getElement(0) != DefaultVertexFormat.POSITION_ELEMENT
                || format.getElement(1) != DefaultVertexFormat.UV0_ELEMENT
                || format.getElement(2) != DefaultVertexFormat.COLOR_ELEMENT || buffer.getDrawMode() != 7) return;
        ParticleBufferAccess access = (ParticleBufferAccess) buffer;
        if (!access.gore$p05Building() || access.gore$p05Uncolored() || access.gore$p05ElementIndex() != 0) return;
        IntBuffer ints = access.gore$p05Ints();
        if (ints.limit() < FastCloudMesh.WORDS + 6 || ints.remaining() < FastCloudMesh.WORDS) return;
        double ox = access.gore$p05OffsetX(), oy = access.gore$p05OffsetY(), oz = access.gore$p05OffsetZ();
        if (!Double.isFinite(ox) || !Double.isFinite(oy) || !Double.isFinite(oz)) return;
        if (gore$p05CloudMesh == null) gore$p05CloudMesh = new FastCloudMesh();
        int pos = ints.position();
        buffer.vertices(gore$p05CloudMesh.pack(height, scrollU, scrollV, red, green, blue, ox, oy, oz));
        ints.position(pos);
        tess.end();
        GlStateManager.color4f(1f, 1f, 1f, 1f);
        GlStateManager.disableBlend();
        GlStateManager.enableCull();
        ci.cancel();
    }
}
