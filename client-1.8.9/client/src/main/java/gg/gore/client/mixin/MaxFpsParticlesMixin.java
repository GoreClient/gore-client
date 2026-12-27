package gg.gore.client.mixin;

import gg.gore.client.performance.RenderOptions;
import gg.gore.client.studio.StudioConfig.Mod;
import gg.gore.client.studio.ParticleStyle;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.injection.Redirect;
import net.minecraft.client.ParticleManager;
import net.minecraft.client.entity.particle.Particle;
import net.minecraft.entity.particle.ParticleType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ParticleManager.class)
abstract class MaxFpsParticlesMixin {
    @Unique private int gore$ambientCount;
    @Unique private final int[] gore$visibleFraction = new int[ParticleStyle.COUNT];

    @Unique private boolean gore$visible(ParticleType type) {
        int group=ParticleStyle.group(type);
        if(group<0)return true;
        gore$visibleFraction[group] += Mod.PARTICLE_STYLE.get(group);
        if (gore$visibleFraction[group] < 100) return false;
        gore$visibleFraction[group] -= 100;
        return true;
    }

    @Inject(method="addParticle(IDDDDDD[I)Lnet/minecraft/client/entity/particle/Particle;",at=@At("RETURN"))
    private void gore$markParticle(int id,double x,double y,double z,double vx,double vy,double vz,int[] args,
                                   CallbackInfoReturnable<Particle> callback){
        Particle particle=callback.getReturnValue();
        if(particle!=null&&Mod.PARTICLE_STYLE.enabled)
            ((ParticleStyle)particle).gore$group(ParticleStyle.group(ParticleType.byId(id)));
    }

    @Redirect(method={"render(Lnet/minecraft/entity/Entity;F)V","renderLit(Lnet/minecraft/entity/Entity;F)V"},
        at=@At(value="INVOKE",target="Lnet/minecraft/client/entity/particle/Particle;render(Lnet/minecraft/client/render/vertex/BufferBuilder;Lnet/minecraft/entity/Entity;FFFFFF)V"))
    private void gore$style(Particle particle,BufferBuilder buffer,Entity camera,float delta,float rx,float ry,float rz,float ux,float uz){
        if(Mod.PARTICLE_STYLE.enabled)
            ((ParticleStyle)particle).gore$renderStyled(buffer,camera,delta,rx,ry,rz,ux,uz);
        else particle.render(buffer,camera,delta,rx,ry,rz,ux,uz);
    }

    @Inject(method = "tick()V", at = @At("HEAD"))
    private void gore$resetAmbientBudget(CallbackInfo callback) {
        gore$ambientCount = 0;
    }

    @Inject(method = "addParticle(IDDDDDD[I)Lnet/minecraft/client/entity/particle/Particle;",
        at = @At("HEAD"), cancellable = true)
    private void gore$limitAmbientEffects(int id, double x, double y, double z,
            double vx, double vy, double vz, int[] args, CallbackInfoReturnable<Particle> callback) {
        if (!Mod.PARTICLE_STYLE.enabled && !RenderOptions.Feature.PARTICLES.enabled()) return;
        ParticleType type = ParticleType.byId(id);
        if (Mod.PARTICLE_STYLE.enabled && !gore$visible(type)) {callback.setReturnValue(null); return;}
        if (!RenderOptions.Feature.PARTICLES.enabled()) return;
        if (type == ParticleType.TOWN_AURA || type == ParticleType.SUSPENDED ||
            type == ParticleType.SUSPENDED_DEPTH || type == ParticleType.DRIP_WATER ||
            type == ParticleType.DRIP_LAVA) {
            if (gore$ambientCount >= 32) callback.setReturnValue(null);
            else gore$ambientCount++;
        }
    }
}
