package dev.goreclient.port1710.mixin;

import java.awt.image.BufferedImage;
import net.minecraft.client.render.texture.HttpTexture;
import net.minecraft.client.resource.manager.ResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Once a skin or cape is on the graphics card, drop the second copy vanilla keeps in memory for the whole session. */
@Mixin(HttpTexture.class)
abstract class SkinImageMixin {
    @Shadow private BufferedImage image;
    @Shadow private boolean uploaded;

    @Inject(method = "upload()V", at = @At("RETURN"))
    private void gore$dropCopy(CallbackInfo ci) {
        if (uploaded) image = null;
    }

    /** Without the copy, a resource reload would put the default skin over the real one. The real one is still there. */
    @Inject(method = "load(Lnet/minecraft/client/resource/manager/ResourceManager;)V", at = @At("HEAD"), cancellable = true)
    private void gore$keepUploaded(ResourceManager resources, CallbackInfo ci) {
        if (uploaded) ci.cancel();
    }
}
