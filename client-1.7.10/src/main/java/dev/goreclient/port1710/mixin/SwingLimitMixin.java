package dev.goreclient.port1710.mixin;

import net.minecraft.entity.living.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Servers like Hypixel give haste and mining fatigue of levels the game was not made for. Haste VI makes a swing last zero ticks:
 * the game then divides by zero and the arm is gone. High mining fatigue makes one swing last many seconds.
 */
@Mixin(LivingEntity.class)
abstract class SwingLimitMixin {
    @Inject(method = "getArmSwingDuration()I", at = @At("RETURN"), cancellable = true, require = 1)
    private void gore$limit(CallbackInfoReturnable<Integer> callback) {
        int ticks = callback.getReturnValueI();
        if (ticks < 1 || ticks > 20) callback.setReturnValue(ticks < 1 ? 1 : 20);
    }
}
