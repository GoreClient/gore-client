package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

import dev.goreclient.port1710.studio.VisualMath;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.entity.living.player.PlayerEntity;

@Mixin(GameRenderer.class)
abstract class PotionLight {
    // Only scales a real potion; does not grant night vision.
    @Inject(method="getNightVisionScale(Lnet/minecraft/entity/living/player/PlayerEntity;F)F",
            at=@At("RETURN"),cancellable=true,require=2,allow=2)
    private void gore1710$potion(PlayerEntity player,float delta,CallbackInfoReturnable<Float> result) {
        if(Mod.NIGHT_VISION.enabled) result.setReturnValue(VisualMath.nightVision(
            result.getReturnValue(),Mod.NIGHT_VISION.get(0),Mod.NIGHT_VISION.get(1)==1));
    }
}
