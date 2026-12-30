package gg.gore.client.mixin;

import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.entity.PlayerRenderer;
import net.minecraft.client.render.model.entity.PlayerModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Your own arm is drawn with the model of the player drawn last. Somebody on a mount or a pet left it sitting, and your arm hung down. */
@Mixin(PlayerRenderer.class)
abstract class OwnArmMixin {
    @Shadow public abstract PlayerModel getModel();

    @Inject(method = {"renderRightHand", "renderPlayerLeftHandModel"}, at = @At("HEAD"), require = 2)
    private void gore$standing(ClientPlayerEntity player, CallbackInfo callback) {
        PlayerModel model = getModel();
        model.riding = model.isBaby = false;
    }
}
