package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.GroundShadows;
import dev.goreclient.port1710.performance.RenderOptions;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderer.class)
abstract class DistantShadowsMixin {
    @Inject(method="renderShadow(Lnet/minecraft/entity/Entity;DDDFF)V",at=@At("HEAD"),cancellable=true,require=1,allow=1)
    private void gore$skipDistantShadow(Entity entity,double x,double y,double z,float opacity,float delta,CallbackInfo ci){
        if(RenderOptions.Feature.SHADOWS.enabled()&&x*x+y*y+z*z>24.0*24.0
            ||GroundShadows.add((EntityRenderer)(Object)this,entity,x,y,z,opacity,delta))ci.cancel();
    }
}
