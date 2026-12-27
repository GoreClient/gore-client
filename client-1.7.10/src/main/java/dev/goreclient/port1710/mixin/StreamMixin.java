package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.HeldItemLists;
import dev.goreclient.port1710.performance.Streams;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import net.minecraft.client.render.vertex.Tesselator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Tesselator.class)
abstract class StreamMixin {
    @Shadow private ByteBuffer byteBuffer;
    @Shadow private IntBuffer intBuffer;
    @Shadow private int[] vertexBuffer;
    @Shadow private int vertexCount, index, drawMode;
    @Shadow private boolean tesselating, colored, textured, hasBrightness, hasNormals;
    @Shadow private void clear() { throw new AssertionError(); }

    @Inject(method = "end()I", at = @At("HEAD"), cancellable = true, require = 1)
    private void gore1710$native(CallbackInfoReturnable<Integer> callback) {
        if (!Streams.ON || !tesselating || vertexCount <= 0) return;
        if (!HeldItemLists.takes(vertexBuffer, vertexCount, drawMode)) {
            intBuffer.clear();
            intBuffer.put(vertexBuffer, 0, index);
            if (!Streams.draw(drawMode, byteBuffer, vertexCount, colored, textured, hasBrightness, hasNormals)) return;
        }
        tesselating = false;
        int bytes = index * 4;
        clear();
        callback.setReturnValue(bytes);
    }
}
