package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

import dev.goreclient.port1710.studio.StudioVisuals;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.entity.living.LivingEntity;

@Mixin(LivingEntityRenderer.class)
abstract class DamageAndArmorTint {
    @Redirect(method="render(Lnet/minecraft/entity/living/LivingEntity;DDDFF)V",
            at=@At(value="INVOKE",target="Lorg/lwjgl/opengl/GL11;glColor4f(FFFF)V",remap=false,ordinal=1),
            require=1,allow=1)
    private void gore1710$armor(float r,float g,float b,float a) {
        StudioVisuals.glint(true,false,r,g,b,a);
    }

    @Redirect(method="render(Lnet/minecraft/entity/living/LivingEntity;DDDFF)V",
            at=@At(value="INVOKE",target="Lorg/lwjgl/opengl/GL11;glColor4f(FFFF)V",remap=false,ordinal=3),
            require=1,allow=1)
    private void gore1710$bodyFlash(float r,float g,float b,float a,LivingEntity entity,
                                  double x,double y,double z,float yaw,float delta) {
        StudioVisuals.damage(r,g,b,a,entity,delta);
    }

    @Redirect(method="render(Lnet/minecraft/entity/living/LivingEntity;DDDFF)V",
            at=@At(value="INVOKE",target="Lorg/lwjgl/opengl/GL11;glColor4f(FFFF)V",remap=false,ordinal=4),
            require=1,allow=1)
    private void gore1710$armorFlash(float r,float g,float b,float a,LivingEntity entity,
                                  double x,double y,double z,float yaw,float delta) {
        StudioVisuals.damage(r,g,b,a,entity,delta);
    }
}
