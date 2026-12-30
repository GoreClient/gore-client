package dev.goreclient.port1710.mixin;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.game.inventory.InventoryMenuScreen;
import net.minecraft.client.options.GameOptions;
import net.minecraft.client.options.KeyBinding;
import net.minecraft.inventory.menu.InventoryMenu;
import net.minecraft.inventory.slot.InventorySlot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(InventoryMenuScreen.class)
abstract class InventoryHotbarMouseMixin extends Screen {
    @Shadow public InventoryMenu menu;
    @Shadow private InventorySlot hoveredSlot;
    @Shadow protected boolean isDraggingItem;
    @Shadow private InventorySlot getSlot(int x, int y) { throw new AssertionError(); }
    @Shadow protected abstract boolean moveHoveredSlotToHotbar(int keyCode);

    @Unique
    private boolean gore$isHotbarMouse(int button) {
        // Mouse 4/5 arrive as 3/4. Never map left, right, middle, motion or unbound (0).
        if (button < 3 || button >= 100 || minecraft.screen != this || minecraft.player == null
                || menu == null || minecraft.player.menu != menu) return false;
        GameOptions options = minecraft.options;
        int code = button - 100;
        if (options.touchscreen || dev.goreclient.port1710.studio.SecondKeys.matches(options.pickItemKey, code)
                || dev.goreclient.port1710.studio.SecondKeys.matches(options.attackKey, code) || dev.goreclient.port1710.studio.SecondKeys.matches(options.useKey, code)
                || dev.goreclient.port1710.studio.SecondKeys.matches(options.inventoryKey, code) || dev.goreclient.port1710.studio.SecondKeys.matches(options.dropKey, code)) return false;
        for (KeyBinding bind : options.hotbarKeyBindings) {
            if (dev.goreclient.port1710.studio.SecondKeys.matches(bind, code)) return true;
        }
        return false;
    }

    @Inject(method = "mouseClicked(III)V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void gore$hotbarPress(int x, int y, int button, CallbackInfo ci) {
        if (!gore$isHotbarMouse(button)) return;
        ci.cancel();
        // A pointer move can arrive before another render. Never swap a stale hover.
        if (isDraggingItem || hoveredSlot == null || hoveredSlot != getSlot(x, y) || !hoveredSlot.isActive()) return;
        // Same empty-cursor check, first matching binding, and slot action as a number key.
        moveHoveredSlotToHotbar(button - 100);
    }

    @Inject(method = "mouseReleased(III)V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void gore$hotbarRelease(int x, int y, int button, CallbackInfo ci) {
        // Vanilla otherwise treats an occupied cursor on release as another inventory click.
        if (gore$isHotbarMouse(button)) ci.cancel();
    }
}
