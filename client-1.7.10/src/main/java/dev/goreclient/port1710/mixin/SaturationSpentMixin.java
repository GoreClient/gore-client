package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.Saturation;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game counts this on both sides, but only the server uses it. */
@Mixin(PlayerEntity.class)
abstract class SaturationSpentMixin {
    @Inject(method = "addFatigue(F)V", at = @At("HEAD"), require = 1)
    private void gore1710$tired(float amount, CallbackInfo callback) {
        if ((Object) this == Minecraft.getInstance().player) Saturation.tired((PlayerEntity) (Object) this, amount);
    }

    @Inject(method = "attack(Lnet/minecraft/entity/Entity;)V", at = @At("HEAD"), require = 1)
    private void gore1710$attacked(Entity entity, CallbackInfo callback) {
        if ((Object) this == Minecraft.getInstance().player) {
            Saturation.attacked((PlayerEntity) (Object) this, entity);
            dev.goreclient.port1710.hud.Reach.attacked(entity);
            dev.goreclient.port1710.clips.Moment.attacked(entity);
        }
    }
}
