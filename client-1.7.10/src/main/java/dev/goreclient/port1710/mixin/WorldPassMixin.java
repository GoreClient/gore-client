package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.BlockEntityVisibility;
import net.minecraft.client.render.Culler;
import net.minecraft.client.render.world.WorldRenderer;
import net.minecraft.entity.living.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WorldRenderer.class)
abstract class WorldPassMixin {
    @Inject(method="renderEntities(Lnet/minecraft/entity/living/LivingEntity;Lnet/minecraft/client/render/Culler;F)V",
        at=@At("HEAD"),require=1,allow=1)
    private void gore$frustum(LivingEntity camera,Culler culler,float delta,CallbackInfo ci){BlockEntityVisibility.begin(culler);}
    @Inject(method="renderEntities(Lnet/minecraft/entity/living/LivingEntity;Lnet/minecraft/client/render/Culler;F)V",
        at=@At("RETURN"),require=1)
    private void gore$noFrustum(LivingEntity camera,Culler culler,float delta,CallbackInfo ci){BlockEntityVisibility.end();}
}
