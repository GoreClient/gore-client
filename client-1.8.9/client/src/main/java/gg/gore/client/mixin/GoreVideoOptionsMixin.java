package gg.gore.client.mixin;

import gg.gore.client.gui.PerformanceScreen;
import gg.gore.client.performance.GraphicsChoice;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.VideoOptionsScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import org.lwjgl.input.Keyboard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only the stock footer changes. The two-column scrolling list and Done handler stay vanilla. */
@Mixin(VideoOptionsScreen.class)
abstract class GoreVideoOptionsMixin extends Screen {
    @Unique private ButtonWidget gore$performance;
    @Unique private ButtonWidget gore$graphics;

    @Inject(method = "init()V", at = @At("RETURN"))
    private void gore$installPerformance(CallbackInfo ci) {
        gore$performance = gore$graphics = null;
        ButtonWidget done = null;
        for (ButtonWidget button : buttons) {
            if (button.id == 200) done = button;
            else if (button.visible && button.y >= height - 32) return; // another mod owns the footer
        }
        if (done == null || !done.visible || done.y != height - 27) return;
        if (GraphicsChoice.offered()) {
            int each = Math.max(2, Math.min(130, (width - 30) / 3) & ~1), left = width / 2 - each / 2 - 5 - each;
            gore$performance = new ButtonWidget(8702, left, done.y, each, 20, each < 120 ? "Gore Performance" : "Gore Performance [P]");
            gore$graphics = new ButtonWidget(8703, left + each + 5, done.y, each, 20, GraphicsChoice.label());
            done.x = left + 2 * (each + 5);
            done.setWidth(each);
            buttons.add(gore$performance);
            buttons.add(gore$graphics);
            return;
        }
        int half = Math.max(2, Math.min(150, (width - 20) / 2) & ~1);
        done.x = width / 2 + 5;
        done.setWidth(half);
        gore$performance = new ButtonWidget(8702, width / 2 - 5 - half, done.y,
            half, 20, "Gore Performance [P]");
        buttons.add(gore$performance);
    }

    @Inject(method = "buttonClicked(Lnet/minecraft/client/gui/widget/ButtonWidget;)V",
        at = @At("HEAD"), cancellable = true)
    private void gore$openPerformance(ButtonWidget button, CallbackInfo ci) {
        if (button == gore$performance && button.active && button.visible) {
            minecraft.openScreen(new PerformanceScreen(this));
            ci.cancel();
        } else if (button == gore$graphics && button.active && button.visible) {
            GraphicsChoice.toggle();
            button.message = GraphicsChoice.label();
            ci.cancel();
        }
    }

    @Inject(method = "render(IIF)V", at = @At("RETURN"))
    private void gore$explainGraphics(int mouseX, int mouseY, float tickDelta, CallbackInfo ci) {
        if (gore$graphics != null && gore$graphics.visible && gore$graphics.isHovered())
            renderTooltip(textRenderer.split(GraphicsChoice.tip(), 200), mouseX, mouseY);
    }

    // 1.8.9 VideoOptionsScreen inherits Screen.keyPressed; preserve its Esc and other keys.
    @Override
    protected void keyPressed(char chr, int key) {
        if (key == Keyboard.KEY_P && gore$performance != null && gore$performance.active
                && gore$performance.visible && !isControlDown() && !isAltDown() && minecraft.screen == this) {
            minecraft.openScreen(new PerformanceScreen(this));
        } else {
            super.keyPressed(chr, key);
        }
    }
}
