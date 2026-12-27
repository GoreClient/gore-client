package dev.goreclient.port1710.mixin;

import java.util.Map;
import net.minecraft.client.render.texture.AbstractTexture;
import net.minecraft.client.render.texture.Texture;
import net.minecraft.client.render.texture.TextureManager;
import net.minecraft.client.resource.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla frees a closed texture on the graphics card but keeps its pixels and old number forever, one per map seen. */
@Mixin(TextureManager.class)
abstract class ClosedTextureMixin {
    @Shadow @Final private Map<Identifier, Texture> textures;

    @Inject(method = "close(Lnet/minecraft/client/resource/Identifier;)V", at = @At("HEAD"), cancellable = true)
    private void gore$forget(Identifier name, CallbackInfo ci) {
        Texture texture = textures.get(name);
        if (!(texture instanceof AbstractTexture)) return;
        textures.remove(name);
        ((AbstractTexture) texture).clearGlId();
        ci.cancel();
    }
}
