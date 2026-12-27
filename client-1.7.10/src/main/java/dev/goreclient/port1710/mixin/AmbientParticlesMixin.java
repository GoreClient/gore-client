package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.RenderOptions;
import net.minecraft.client.entity.particle.Particle;
import net.minecraft.client.render.world.WorldRenderer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(WorldRenderer.class)
abstract class AmbientParticlesMixin {
    @Unique private int gore$ambientCount;

    @Inject(method="tick()V",at=@At("HEAD"),require=1,allow=1)
    private void gore$resetAmbientBudget(CallbackInfo ci){gore$ambientCount=0;}

    @Inject(method="tryAddParticle(Ljava/lang/String;DDDDDD)Lnet/minecraft/client/entity/particle/Particle;",
        at=@At("HEAD"),cancellable=true,require=1,allow=1)
    private void gore$limitAmbientEffects(String name,double x,double y,double z,double dx,double dy,double dz,
                                          CallbackInfoReturnable<Particle> ci){
        if(!RenderOptions.Feature.PARTICLES.enabled())return;
        switch(name){
            case "townaura":case "suspended":case "depthsuspend":case "dripWater":case "dripLava":
                if(gore$ambientCount>=32)ci.setReturnValue(null);
                else gore$ambientCount++;
                break;
            default:
        }
    }
}
