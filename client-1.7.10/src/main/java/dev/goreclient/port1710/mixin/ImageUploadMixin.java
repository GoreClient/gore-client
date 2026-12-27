package dev.goreclient.port1710.mixin;

import java.awt.image.BufferedImage;
import net.minecraft.client.render.texture.TextureUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Vanilla makes a 16 MiB array for every skin, cape and plain texture. This makes it as large as the image. */
@Mixin(TextureUtil.class)
abstract class ImageUploadMixin {
    // The number of pixels sent at once. Larger images keep vanilla's limit and are still sent in parts.
    @ModifyConstant(method = "upload(Ljava/awt/image/BufferedImage;IIZZ)V",
        constant = @Constant(intValue = 4194304), require = 1, allow = 1)
    private static int gore$imageSize(int most, BufferedImage image, int x, int y, boolean blur, boolean clamp) {
        return (int) Math.min(1048576L, (long) image.getWidth() * image.getHeight());
    }

    // Every picture goes through one buffer. A quarter of vanilla's 16 MiB is enough: larger pictures are sent in parts.
    @ModifyConstant(method = {"<clinit>", "upload(I[IIIIIZZZ)V"}, constant = @Constant(intValue = 4194304), require = 2, allow = 2)
    private static int gore$smallerBuffer(int pixels) { return 1048576; }
}
