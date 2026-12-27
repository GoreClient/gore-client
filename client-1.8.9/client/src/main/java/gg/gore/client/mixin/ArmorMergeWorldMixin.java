package gg.gore.client.mixin;

import gg.gore.client.performance.ArmorMerge;
import gg.gore.client.performance.NativeParts;
import gg.gore.client.performance.PlayerCrowd;
import net.minecraft.client.render.Culler;
import net.minecraft.client.render.world.WorldRenderer;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Collects from the first entity and draws after the last one, before chests and signs. */
@Mixin(WorldRenderer.class)
abstract class ArmorMergeWorldMixin {
    @Inject(method = "renderEntities", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/entity/EntityRenderDispatcher;setCameraPos(DDD)V"), require = 1, allow = 1)
    private void gore$collect(Entity camera, Culler culler, float tickDelta, CallbackInfo callback) { ArmorMerge.begin(tickDelta); }

    @Inject(method = "renderEntities", at = @At(value = "INVOKE_STRING", target =
        "Lnet/minecraft/util/profiler/Profiler;swap(Ljava/lang/String;)V", args = "ldc=blockentities"), require = 1, allow = 1)
    private void gore$finish(CallbackInfo callback) { ArmorMerge.finish(); }

    @Inject(method = "renderEntities", at = @At("RETURN"), require = 1)
    private void gore$settle(CallbackInfo callback) { if (NativeParts.ON) PlayerCrowd.settle(); }
}
