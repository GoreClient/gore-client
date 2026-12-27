package dev.goreclient.port1710.mixin;

import net.minecraft.client.gui.screen.menu.TitleScreen;
import net.minecraft.client.render.texture.DynamicTexture;
import net.minecraft.client.render.texture.TextureManager;
import net.minecraft.client.resource.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Vanilla makes a new 256x256 picture each time the title screen opens or resizes and never frees one. Keep a single one. */
@Mixin(TitleScreen.class)
abstract class TitleTextureMixin {
    @Unique private static DynamicTexture gore$picture;
    @Unique private static Identifier gore$pictureName;

    @Redirect(method = "init()V", at = @At(value = "NEW", target = "(II)Lnet/minecraft/client/render/texture/DynamicTexture;"), require = 1, allow = 1)
    private DynamicTexture gore$onePicture(int width, int height) {
        if (gore$picture == null) gore$picture = new DynamicTexture(width, height);
        return gore$picture;
    }

    @Redirect(method = "init()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/render/texture/TextureManager;register(Ljava/lang/String;Lnet/minecraft/client/render/texture/DynamicTexture;)Lnet/minecraft/client/resource/Identifier;"),
        require = 1, allow = 1)
    private Identifier gore$oneName(TextureManager textures, String name, DynamicTexture picture) {
        if (gore$pictureName == null) gore$pictureName = textures.register(name, picture);
        return gore$pictureName;
    }
}
