package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

import dev.goreclient.port1710.studio.StudioVisuals;

@Mixin(net.minecraft.client.render.ItemInHandRenderer.class)
abstract class HeldGlint {
    @Redirect(method="render(Lnet/minecraft/entity/living/LivingEntity;Lnet/minecraft/item/ItemStack;I)V",at=@At(value="INVOKE",remap=false,
            target="Lorg/lwjgl/opengl/GL11;glColor4f(FFFF)V",ordinal=0),require=1,allow=1)
    private void gore1710$glint(float r,float g,float b,float a) {
        StudioVisuals.glint(false,false,r,g,b,a);
    }

    @Unique
    private void gore1710$secondStroke() {
        if(Mod.GLINT_COLOR.enabled && Mod.GLINT_COLOR.get(2)!=0 && Mod.GLINT_COLOR.get(4)!=0)
            StudioVisuals.glint(false,true,1f,1f,1f,1f);
    }

    @Inject(method="render(Lnet/minecraft/entity/living/LivingEntity;Lnet/minecraft/item/ItemStack;I)V",at=@At(value="INVOKE",remap=false,
            target="Lorg/lwjgl/opengl/GL11;glRotatef(FFFF)V",ordinal=3),require=1,allow=1)
    private void gore1710$second(CallbackInfo ci) {
        gore1710$secondStroke();
    }
}
