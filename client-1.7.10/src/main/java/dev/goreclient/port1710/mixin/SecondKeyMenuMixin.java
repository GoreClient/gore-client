package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.SecondKeys;
import net.minecraft.client.gui.screen.game.inventory.InventoryMenuScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Chests and the inventory compare keys by themselves: closing, dropping, picking and the hotbar numbers. */
@Mixin(InventoryMenuScreen.class)
abstract class SecondKeyMenuMixin {
    @ModifyVariable(method = {"keyPressed(CI)V", "moveHoveredSlotToHotbar(I)Z"}, at = @At("HEAD"), argsOnly = true, require = 2)
    private int gore1710$key(int key) { return SecondKeys.first(key); }

    @ModifyVariable(method = {"mouseClicked(III)V", "mouseReleased(III)V"}, at = @At("HEAD"), argsOnly = true, ordinal = 2, require = 2)
    private int gore1710$button(int button) { return SecondKeys.firstButton(button); }
}
