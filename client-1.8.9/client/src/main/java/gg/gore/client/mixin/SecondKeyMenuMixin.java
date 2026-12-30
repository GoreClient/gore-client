package gg.gore.client.mixin;

import gg.gore.client.studio.SecondKeys;
import net.minecraft.client.gui.screen.inventory.menu.InventoryMenuScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Chests and the inventory compare keys by themselves: closing, dropping, picking and the hotbar numbers. */
@Mixin(InventoryMenuScreen.class)
abstract class SecondKeyMenuMixin {
    @ModifyVariable(method = {"keyPressed(CI)V", "moveHoveredSlotToHotbar(I)Z"}, at = @At("HEAD"), argsOnly = true, require = 2)
    private int gore$key(int key) { return SecondKeys.first(key); }

    @ModifyVariable(method = {"mouseClicked(III)V", "mouseReleased(III)V"}, at = @At("HEAD"), argsOnly = true, ordinal = 2, require = 2)
    private int gore$button(int button) { return SecondKeys.firstButton(button); }
}
