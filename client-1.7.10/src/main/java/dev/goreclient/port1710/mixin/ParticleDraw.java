package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

import net.minecraft.client.ParticleManager;
import net.minecraft.client.entity.particle.Particle;
import net.minecraft.client.render.vertex.Tesselator;
import dev.goreclient.port1710.studio.ParticleStyle;

@Mixin(ParticleManager.class)
abstract class ParticleDraw {
    @Redirect(method={"render(Lnet/minecraft/entity/Entity;F)V","renderLit(Lnet/minecraft/entity/Entity;F)V"},
            at=@At(value="INVOKE",target="Lnet/minecraft/client/entity/particle/Particle;render(Lnet/minecraft/client/render/vertex/Tesselator;FFFFFF)V"),
            require=2,allow=2)
    private void gore1710$draw(Particle particle,Tesselator batch,float delta,float rx,float ry,float rz,float ux,float uz) {
        if(!Mod.PARTICLE_STYLE.enabled) particle.render(batch,delta,rx,ry,rz,ux,uz);
        else ((ParticleStyle)(Object)particle).gore$renderStyled(batch,delta,rx,ry,rz,ux,uz);
    }
}
