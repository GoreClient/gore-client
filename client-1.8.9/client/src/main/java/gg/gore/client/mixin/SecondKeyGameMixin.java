package gg.gore.client.mixin;

import gg.gore.client.studio.SecondKeys;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Full screen and screenshot keys are compared by the game itself. */
@Mixin(Minecraft.class)
abstract class SecondKeyGameMixin {
    @ModifyVariable(method = "handleGuiKeyBindings()V", at = @At("STORE"), ordinal = 0, require = 1)
    private int gore$key(int key) { return SecondKeys.first(key); }
}
