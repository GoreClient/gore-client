package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.SecondKeys;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Full screen and screenshot keys are compared by the game itself. */
@Mixin(Minecraft.class)
abstract class SecondKeyGameMixin {
    @ModifyVariable(method = "handleGuiKeyBindings()V", at = @At("STORE"), ordinal = 0, require = 1)
    private int gore1710$key(int key) { return SecondKeys.first(key); }
}
