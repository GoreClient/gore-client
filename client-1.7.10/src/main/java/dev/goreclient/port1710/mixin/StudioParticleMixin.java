package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.ParticleStyle;
import dev.goreclient.port1710.studio.StudioColors;
import dev.goreclient.port1710.studio.StudioConfig.Mod;
import net.minecraft.client.entity.particle.Particle;
import net.minecraft.client.render.vertex.Tesselator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Particle.class)
abstract class StudioParticleMixin implements ParticleStyle {
    @Shadow protected float size,red,green,blue,alpha;
    @Shadow protected int age,lifetime;
    @Unique private int gore$bucket;
    @Unique private float gore$scale=1f,gore$scaled;

    /** Many particles set their size again just before they draw. Scale it here then, unless it is still the scaled one. */
    @org.spongepowered.asm.mixin.injection.Redirect(method="render(Lnet/minecraft/client/render/vertex/Tesselator;FFFFFF)V",at=@org.spongepowered.asm.mixin.injection.At(value="FIELD",
        target="Lnet/minecraft/client/entity/particle/Particle;size:F",opcode=org.objectweb.asm.Opcodes.GETFIELD),require=1)
    private float gore$drawnSize(Particle particle){
        return gore$scale==1f||size==gore$scaled?size:size*gore$scale;
    }

    public float gore$size(){return gore$scale==1f||size==gore$scaled?size:size*gore$scale;}

    public void gore$group(int group){gore$bucket=group+1;}

    public void gore$renderStyled(Tesselator buffer,float delta,float rx,float ry,float rz,float ux,float uz){
        Particle particle=(Particle)(Object)this;
        int index=gore$bucket-1;
        if(index<0 || index>=ParticleStyle.COUNT || !Mod.PARTICLE_STYLE.enabled){
            particle.render(buffer,delta,rx,ry,rz,ux,uz);
            return;
        }
        Mod options=Mod.PARTICLE_STYLE;
        int amount=options.get(index);
        // Deterministic per instance, no frame flicker and no shared RNG calls.
        if(amount<=0 || amount<100 && (System.identityHashCode(this)&0x7fffffff)%100>=amount)return;
        int start=ParticleStyle.COUNT+index*4;
        float originalSize=size,r=red,g=green,b=blue,a=alpha;
        try{
            gore$scale=options.get(start)*.01f;
            size*=gore$scale;gore$scaled=size;
            int fade=options.get(start+1);
            if(fade>0&&lifetime>0){
                float window=lifetime*fade*.01f;
                alpha*=Math.min(1f,Math.max(0f,(lifetime-age-delta)/window));
            }
            if(options.get(start+2)!=0){
                int tint=StudioColors.argb(options.get(start+3));
                red=(tint>>16&255)/255f;
                green=(tint>>8&255)/255f;
                blue=(tint&255)/255f;
            }
            particle.render(buffer,delta,rx,ry,rz,ux,uz);
        }finally{
            gore$scale=1f;size=originalSize;red=r;green=g;blue=b;alpha=a;
        }
    }
}
