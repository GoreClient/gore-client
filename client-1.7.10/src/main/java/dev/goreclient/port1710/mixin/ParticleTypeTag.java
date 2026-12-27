package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

import net.minecraft.client.render.world.WorldRenderer;
import net.minecraft.client.entity.particle.Particle;
import dev.goreclient.port1710.studio.ParticleStyle;

@Mixin(WorldRenderer.class)
abstract class ParticleTypeTag {
    @Inject(method="tryAddParticle(Ljava/lang/String;DDDDDD)Lnet/minecraft/client/entity/particle/Particle;",
            at=@At("RETURN"),require=5,allow=5)
    private void gore1710$tag(String name,double x,double y,double z,double dx,double dy,double dz,
                             CallbackInfoReturnable<Particle> ci) {
        Particle p=ci.getReturnValue();
        if(p!=null) ((ParticleStyle)(Object)p).gore$group(ParticleStyle.group(name));
    }
}
