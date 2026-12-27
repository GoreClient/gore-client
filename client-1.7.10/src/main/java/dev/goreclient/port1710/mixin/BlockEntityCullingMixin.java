package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.BlockEntityVisibility;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.render.block.entity.BlockEntityRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockEntityRenderDispatcher.class)
abstract class BlockEntityCullingMixin {
    @Inject(method="render(Lnet/minecraft/block/entity/BlockEntity;F)V",at=@At("HEAD"),cancellable=true,require=1,allow=1)
    private void gore$skipOffscreen(BlockEntity entity,float delta,CallbackInfo ci){
        if(BlockEntityVisibility.isOutside((BlockEntityRenderDispatcher)(Object)this,entity))ci.cancel();
    }
}
