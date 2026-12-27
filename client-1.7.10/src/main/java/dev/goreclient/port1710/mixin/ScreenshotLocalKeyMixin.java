package dev.goreclient.port1710.mixin;

import java.io.File;
import dev.goreclient.port1710.screenshot.ScreenshotChat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.render.pipeline.RenderTarget;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(Minecraft.class)
abstract class ScreenshotLocalKeyMixin {
    @Redirect(method = "handleGuiKeyBindings()V", require = 1, allow = 1, at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/Screenshot;take(Ljava/io/File;IILnet/minecraft/client/render/pipeline/RenderTarget;)Lnet/minecraft/text/Text;"))
    private Text gore$screenshotKey(File game, int width, int height, RenderTarget target) {
        return ScreenshotChat.take(game, () -> Screenshot.take(game, width, height, target));
    }
}
