package gg.gore.client.mixin;

import gg.gore.client.studio.SecondKeys;
import net.minecraft.client.options.GameOptions;
import net.minecraft.client.options.KeyBinding;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameOptions.class)
abstract class SecondKeyHeldMixin {
    @Inject(method = "isPressed(Lnet/minecraft/client/options/KeyBinding;)Z", at = @At("RETURN"), cancellable = true, require = 1)
    private static void gore$held(KeyBinding binding, CallbackInfoReturnable<Boolean> callback) {
        if (!callback.getReturnValue() && SecondKeys.down(SecondKeys.of(binding))) callback.setReturnValue(true);
    }
}
