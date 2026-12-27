package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
import gg.gore.menu.InventoryPlace;
import net.minecraft.client.gui.screen.game.inventory.InventoryMenuScreen;
import net.minecraft.client.gui.screen.game.inventory.PlayerInventoryScreen;
import net.minecraft.inventory.menu.InventoryMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game moves the inventory right to make room for the effect list. This keeps it in the middle, see InventoryPlace. */
@Mixin(PlayerInventoryScreen.class)
abstract class InventoryPlaceMixin extends InventoryMenuScreen {
    private InventoryPlaceMixin(InventoryMenu menu) { super(menu); }

    @Inject(method = "init()V", at = @At("TAIL"), require = 1, allow = 1)
    private void gore$center(CallbackInfo ci) {
        if (Mod.CENTERED_INVENTORY.enabled) x = InventoryPlace.left(width, backgroundWidth, x);
    }

    @ModifyConstant(method = "drawStatusEffects()V", constant = @Constant(intValue = 124), require = 1, allow = 1)
    private int gore$listOnScreen(int gap) { return Mod.CENTERED_INVENTORY.enabled ? InventoryPlace.gap(gap, x) : gap; }
}
