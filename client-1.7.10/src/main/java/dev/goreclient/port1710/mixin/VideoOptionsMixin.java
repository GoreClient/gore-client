package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.GraphicsChoice;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.menu.options.VideoOptionsScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vulkan or OpenGL beside Done. The rest of the screen stays vanilla. */
@Mixin(VideoOptionsScreen.class)
abstract class VideoOptionsMixin extends Screen {
    @Unique private ButtonWidget gore$graphics;

    @Inject(method = "init()V", at = @At("RETURN"))
    private void gore$addGraphics(CallbackInfo ci) {
        gore$graphics = null;
        if (!GraphicsChoice.offered()) return;
        for (int i = 0; i < buttons.size(); i++) {
            ButtonWidget done = (ButtonWidget) buttons.get(i);
            if (done.id != 200 || !done.visible || done.y != height - 27) continue;
            int half = Math.max(2, Math.min(150, (width - 20) / 2) & ~1);
            gore$graphics = new ButtonWidget(8703, width / 2 - 5 - half, done.y, half, 20, GraphicsChoice.label());
            buttons.set(i, new ButtonWidget(200, width / 2 + 5, done.y, half, 20, done.message));
            buttons.add(gore$graphics);
            return;
        }
    }

    @Inject(method = "buttonClicked(Lnet/minecraft/client/gui/widget/ButtonWidget;)V", at = @At("HEAD"), cancellable = true)
    private void gore$chooseGraphics(ButtonWidget button, CallbackInfo ci) {
        if (gore$graphics == null || button != gore$graphics) return;
        GraphicsChoice.toggle();
        button.message = GraphicsChoice.label();
        ci.cancel();
    }

    @Inject(method = "render(IIF)V", at = @At("RETURN"))
    private void gore$explainGraphics(int mouseX, int mouseY, float tickDelta, CallbackInfo ci) {
        if (gore$graphics != null && gore$graphics.visible && gore$graphics.isHovered())
            renderTooltip(textRenderer.split(GraphicsChoice.tip(), 200), mouseX, mouseY);
    }
}
