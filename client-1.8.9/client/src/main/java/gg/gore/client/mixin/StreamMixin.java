package gg.gore.client.mixin;

import gg.gore.client.performance.Streams;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.BufferUploader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BufferUploader.class)
abstract class StreamMixin {
    @Inject(method = "end(Lnet/minecraft/client/render/vertex/BufferBuilder;)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void gore$native(BufferBuilder buffer, CallbackInfo callback) {
        if (!Streams.ON || buffer.getVertexCount() <= 0 || !Streams.draw(buffer)) return;
        if (buffer.getFormat().hasColor()) GlStateManager.clearColor();
        buffer.clear();
        callback.cancel();
    }
}
