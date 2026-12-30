package dev.goreclient.port1710.mixin;

import net.minecraft.client.render.entity.PlayerRenderer;
import net.minecraft.client.render.model.entity.HumanoidModel;
import net.minecraft.entity.living.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Your own arm is drawn with the model of the player drawn last. Somebody on a mount or a pet left it sitting, and your arm hung down. */
@Mixin(PlayerRenderer.class)
abstract class OwnArmMixin {
    @Shadow private HumanoidModel player;

    @Inject(method = "renderRightArm(Lnet/minecraft/entity/living/player/PlayerEntity;)V", at = @At("HEAD"), require = 1)
    private void gore$standing(PlayerEntity owner, CallbackInfo callback) {
        HumanoidModel model = player;
        model.riding = model.isBaby = model.sneaking = model.aimingBow = false;
        model.itemInRightHand = model.itemInLeftHand = 0;
    }
}
