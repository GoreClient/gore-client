package gg.gore.client.mixin;

import gg.gore.client.screenshot.ScreenshotChat;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.LiteralText;
import net.minecraft.text.Text;
import org.lwjgl.input.Mouse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChatScreen.class)
abstract class ScreenshotChatClickMixin extends Screen {
    @Inject(method = "mouseClicked(III)V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void gore$copyScreenshot(int x, int y, int button, CallbackInfo ci) {
        if (gg.gore.client.hud.HudProfiles.get().enabled(gg.gore.client.hud.HudProfiles.Widget.MEDIA)
                && gg.gore.client.hud.media.MediaCard.click(minecraft.textRenderer, x, y, button)) { ci.cancel(); return; }
        if (button != 0) return;
        // Same hit test and coordinate source as vanilla, including Gore's active chat filter.
        Text hit = minecraft.gui.getChat().getMessageAt(Mouse.getX(), Mouse.getY());
        String feedback = ScreenshotChat.copy(minecraft.gameDir, hit, isShiftDown());
        if (feedback == null) return;
        ci.cancel();
        if (!feedback.isEmpty()) minecraft.gui.getChat().addMessage(new LiteralText(feedback), 0);
    }
}
