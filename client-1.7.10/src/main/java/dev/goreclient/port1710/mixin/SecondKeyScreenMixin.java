package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.SecondKeys;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.menu.options.ControlsOptionsScreen;
import net.minecraft.client.options.GameOptions;
import net.minecraft.client.options.KeyBinding;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Minecraft's controls with a second key for each action: choosing, resetting and the warning. */
@Mixin(ControlsOptionsScreen.class)
abstract class SecondKeyScreenMixin extends Screen {
    @Unique private static final String[] gore1710$WARNING = {"Two keys for one action.", "Some servers may not allow this."};

    @Inject(method = "init()V", at = @At("HEAD"), require = 1)
    private void gore1710$fresh(CallbackInfo callback) { SecondKeys.choosing = false; }

    @Redirect(method = {"mouseClicked(III)V", "keyPressed(CI)V"}, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/options/GameOptions;setKeyCode(Lnet/minecraft/client/options/KeyBinding;I)V"), require = 3)
    private void gore1710$choose(GameOptions options, KeyBinding binding, int key) { SecondKeys.choose(minecraft, binding, key); }

    @Redirect(method = "buttonClicked(Lnet/minecraft/client/gui/widget/ButtonWidget;)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/options/KeyBinding;setKeyCode(I)V"), require = 1)
    private void gore1710$resetAll(KeyBinding binding, int key) { SecondKeys.clear(binding); binding.setKeyCode(key); }

    /** Reset is there for a second key too. */
    @Redirect(method = "render(IIF)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/options/KeyBinding;getDefaultKeyCode()I"), require = 1)
    private int gore1710$changed(KeyBinding binding) {
        return SecondKeys.of(binding) != 0 ? binding.getKeyCode() + 1 : binding.getDefaultKeyCode();
    }

    @Inject(method = "render(IIF)V", at = @At("HEAD"), require = 1)
    private void gore1710$before(int mouseX, int mouseY, float delta, CallbackInfo callback) { SecondKeys.hovered = false; }

    @Inject(method = "render(IIF)V", at = @At("RETURN"), require = 1)
    private void gore1710$warn(int mouseX, int mouseY, float delta, CallbackInfo callback) {
        if (!SecondKeys.hovered || mouseY < 63 || mouseY > height - 32) return;
        int w = 0;
        for (String line : gore1710$WARNING) w = Math.max(w, textRenderer.getWidth(line));
        int x = Math.max(6, Math.min(mouseX + 12, width - w - 6)), y = mouseY > height - 70 ? mouseY - 32 : mouseY + 14;
        fillGradient(x - 4, y - 4, x + w + 4, y + 23, 0xF0100010, 0xF0100010);
        fillGradient(x - 4, y - 4, x + w + 4, y - 3, 0xFF5000A0, 0xFF5000A0);
        fillGradient(x - 4, y + 22, x + w + 4, y + 23, 0xFF28005A, 0xFF28005A);
        fillGradient(x - 4, y - 4, x - 3, y + 23, 0xFF5000A0, 0xFF28005A);
        fillGradient(x + w + 3, y - 4, x + w + 4, y + 23, 0xFF5000A0, 0xFF28005A);
        for (int i = 0; i < 2; i++) drawString(textRenderer, gore1710$WARNING[i], x, y + i * 11, i == 0 ? 0xFFFFFF : 0xAAAAAA);
    }
}
