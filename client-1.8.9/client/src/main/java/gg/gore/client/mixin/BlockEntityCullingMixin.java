package gg.gore.client.mixin;

import gg.gore.client.performance.BlockEntityVisibility;
import gg.gore.client.performance.RenderOptions;
import gg.gore.client.performance.SignVisibility;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.render.block.entity.BlockEntityRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockEntityRenderDispatcher.class)
abstract class BlockEntityCullingMixin {
    @Inject(method = "render(Lnet/minecraft/block/entity/BlockEntity;FI)V", at = @At("HEAD"), cancellable = true)
    private void gore$cullBoundedRenderer(BlockEntity entity, float tickDelta, int damage, CallbackInfo callback) {
        if (RenderOptions.Feature.BLOCK_ENTITIES.enabled() && damage < 0 &&
            (BlockEntityVisibility.isOutside((BlockEntityRenderDispatcher) (Object) this, entity)
                || SignVisibility.hidden((BlockEntityRenderDispatcher) (Object) this, entity))) {
            callback.cancel();
        }
    }

    @Redirect(method = "render(Lnet/minecraft/block/entity/BlockEntity;FI)V", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/block/entity/BlockEntityRenderDispatcher;render(Lnet/minecraft/block/entity/BlockEntity;DDDFI)V"))
    private void gore$sampleSign(BlockEntityRenderDispatcher d, BlockEntity b, double x, double y, double z, float delta, int damage) {
        boolean sample = damage < 0 && RenderOptions.Feature.BLOCK_ENTITIES.enabled() && SignVisibility.begin(d, b);
        try {
            d.render(b, x, y, z, delta, damage);
        } finally {
            if (sample) SignVisibility.end();
        }
    }
}
