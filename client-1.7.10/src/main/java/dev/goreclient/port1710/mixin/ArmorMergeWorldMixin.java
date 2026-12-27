package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.ArmorMerge;
import dev.goreclient.port1710.performance.NativeParts;
import dev.goreclient.port1710.performance.PlayerCrowd;
import net.minecraft.client.render.Culler;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.client.render.world.WorldRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Collects from the first entity and draws after the last one, before chests and signs. */
@Mixin(WorldRenderer.class)
abstract class ArmorMergeWorldMixin {
    @Inject(method = "renderEntities(Lnet/minecraft/entity/living/LivingEntity;Lnet/minecraft/client/render/Culler;F)V", at = @At(value = "INVOKE_STRING", target =
        "Lnet/minecraft/util/profiler/Profiler;swap(Ljava/lang/String;)V", args = "ldc=global"), require = 1, allow = 1)
    private void gore1710$collect(LivingEntity camera, Culler culler, float tickDelta, CallbackInfo callback) { ArmorMerge.begin(tickDelta); }

    @Inject(method = "renderEntities(Lnet/minecraft/entity/living/LivingEntity;Lnet/minecraft/client/render/Culler;F)V", at = @At(value = "INVOKE_STRING", target =
        "Lnet/minecraft/util/profiler/Profiler;swap(Ljava/lang/String;)V", args = "ldc=blockentities"), require = 1, allow = 1)
    private void gore1710$finish(CallbackInfo callback) { ArmorMerge.finish(); }

    @Inject(method = "renderEntities(Lnet/minecraft/entity/living/LivingEntity;Lnet/minecraft/client/render/Culler;F)V", at = @At("RETURN"), require = 1)
    private void gore1710$settle(CallbackInfo callback) { if (NativeParts.ON) PlayerCrowd.settle(); }
}
