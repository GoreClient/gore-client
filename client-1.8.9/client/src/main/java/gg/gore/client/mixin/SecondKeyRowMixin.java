package gg.gore.client.mixin;

import gg.gore.client.studio.SecondKeys;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.options.ControlsListWidget.KeyBindingEntry;
import net.minecraft.client.gui.screen.options.ControlsOptionsScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.options.GameOptions;
import net.minecraft.client.options.KeyBinding;
import net.minecraft.text.Formatting;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The second key box, next to Minecraft's own. */
@Mixin(KeyBindingEntry.class)
abstract class SecondKeyRowMixin {
    @Shadow @Final private KeyBinding keyBinding;
    @Unique private ButtonWidget gore$second;

    @ModifyConstant(method = "<init>(Lnet/minecraft/client/gui/screen/options/ControlsListWidget;Lnet/minecraft/client/options/KeyBinding;)V", constant = @Constant(intValue = 75), require = 1)
    private int gore$box(int width) { return SecondKeys.box(); }

    @ModifyConstant(method = "render(IIIIIIIZ)V", constant = @Constant(intValue = 190), require = 1)
    private int gore$reset(int x) { return x + SecondKeys.wider(); }

    @Redirect(method = "render(IIIIIIIZ)V", at = @At(value = "FIELD",
        target = "Lnet/minecraft/client/gui/screen/options/ControlsOptionsScreen;selectedKeyBinding:Lnet/minecraft/client/options/KeyBinding;"), require = 1)
    private KeyBinding gore$chosen(ControlsOptionsScreen screen) { return SecondKeys.choosing ? null : screen.selectedKeyBinding; }

    /** Reset is there for a second key too. */
    @Redirect(method = "render(IIIIIIIZ)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/options/KeyBinding;getDefaultKeyCode()I"), require = 1)
    private int gore$changed(KeyBinding binding) {
        return SecondKeys.of(binding) != 0 ? binding.getKeyCode() + 1 : binding.getDefaultKeyCode();
    }

    @Inject(method = "render(IIIIIIIZ)V", at = @At("RETURN"), require = 1)
    private void gore$draw(int index, int x, int y, int rowWidth, int rowHeight, int mouseX, int mouseY, boolean over, CallbackInfo callback) {
        Minecraft game = Minecraft.getInstance();
        if (gore$second == null) gore$second = new ButtonWidget(0, 0, 0, SecondKeys.box(), 20, "");
        ButtonWidget box = gore$second;
        box.x = x + 105 + SecondKeys.box() + 3;
        box.y = y;
        int key = SecondKeys.of(keyBinding);
        String name = key == 0 ? "" : GameOptions.getKeyName(key);
        boolean choosing = SecondKeys.choosing && game.screen instanceof ControlsOptionsScreen
            && ((ControlsOptionsScreen) game.screen).selectedKeyBinding == keyBinding;
        box.message = choosing ? Formatting.WHITE + "> " + Formatting.YELLOW + name + Formatting.WHITE + " <"
            : key != 0 && SecondKeys.shared(keyBinding, key) ? Formatting.RED + name : name;
        box.render(game, mouseX, mouseY);
        if (mouseX >= box.x && mouseX < box.x + SecondKeys.box() && mouseY >= y && mouseY < y + 20) SecondKeys.hovered = true;
    }

    @Inject(method = "mouseClicked(IIIIII)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void gore$click(int index, int mouseX, int mouseY, int button, int x, int y, CallbackInfoReturnable<Boolean> callback) {
        Minecraft game = Minecraft.getInstance();
        SecondKeys.choosing = false;
        if (gore$second == null || !(game.screen instanceof ControlsOptionsScreen) || !gore$second.mouseClicked(game, mouseX, mouseY)) return;
        SecondKeys.choosing = true;
        ((ControlsOptionsScreen) game.screen).selectedKeyBinding = keyBinding;
        callback.setReturnValue(true);
    }

    @Redirect(method = "mouseClicked(IIIIII)Z", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/options/GameOptions;setKeyCode(Lnet/minecraft/client/options/KeyBinding;I)V"), require = 1)
    private void gore$reset(GameOptions options, KeyBinding binding, int key) {
        SecondKeys.clear(binding);
        options.setKeyCode(binding, key);
    }
}
