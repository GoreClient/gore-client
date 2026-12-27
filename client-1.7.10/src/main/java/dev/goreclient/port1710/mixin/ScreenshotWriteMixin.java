package dev.goreclient.port1710.mixin;

import java.awt.image.RenderedImage;
import java.io.File;
import java.io.IOException;
import java.nio.IntBuffer;
import dev.goreclient.port1710.screenshot.ScreenshotChat;
import net.minecraft.client.Screenshot;
import net.minecraft.client.render.pipeline.RenderTarget;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Screenshot.class)
abstract class ScreenshotWriteMixin {
    @Redirect(method = "take(Ljava/io/File;Ljava/lang/String;IILnet/minecraft/client/render/pipeline/RenderTarget;)Lnet/minecraft/text/Text;",
        require = 1, allow = 1, at = @At(value = "INVOKE", remap = false, target =
        "Ljavax/imageio/ImageIO;write(Ljava/awt/image/RenderedImage;Ljava/lang/String;Ljava/io/File;)Z"))
    private static boolean gore$screenshotPng(RenderedImage image, String format, File destination,
                                             File game, String name, int width, int height, RenderTarget target)
            throws IOException {
        return ScreenshotChat.write(image, format, destination, name);
    }

    @Shadow private static IntBuffer pixels;
    @Shadow private static int[] pixelBuffer;

    /** Vanilla keeps both copies of the picture until the game closes. */
    @Inject(method = "take(Ljava/io/File;Ljava/lang/String;IILnet/minecraft/client/render/pipeline/RenderTarget;)Lnet/minecraft/text/Text;",
        at = @At("RETURN"), require = 1)
    private static void gore$dropCopies(CallbackInfoReturnable<Text> ci) {
        pixels = null;
        pixelBuffer = null;
    }
}
