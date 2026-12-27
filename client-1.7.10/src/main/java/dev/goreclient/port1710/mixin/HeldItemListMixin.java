package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.HeldItemLists;
import net.minecraft.client.render.ItemInHandRenderer;
import net.minecraft.client.render.vertex.Tesselator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandRenderer.class)
abstract class HeldItemListMixin {
    @Inject(method = "draw", at = @At("HEAD"), cancellable = true, require = 1)
    private static void gore1710$remembered(Tesselator vertices, float u0, float v0, float u1, float v1, int width, int height,
            float depth, CallbackInfo callback) {
        if (HeldItemLists.draw(vertices, u0, v0, u1, v1, width, height, depth)) callback.cancel();
    }
}
