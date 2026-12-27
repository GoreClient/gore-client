package gg.gore.client.mixin;

import gg.gore.client.performance.resource.AtlasMipGeneration;
import gg.gore.client.performance.resource.minecraft.MipKernelGuard;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.texture.TextureAtlas;
import net.minecraft.client.render.texture.TextureAtlasSprite;
import net.minecraft.client.render.texture.TextureUtil;
import net.minecraft.client.resource.manager.ResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(TextureAtlas.class)
abstract class AtlasMipOwnerMixin {
    @Redirect(method = "load(Lnet/minecraft/client/resource/manager/ResourceManager;Lnet/minecraft/client/texture/SpriteSource;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/texture/TextureAtlas;loadAndStitch(Lnet/minecraft/client/resource/manager/ResourceManager;)V"), require = 1, allow = 1)
    private void gore$p06Load(TextureAtlas atlas, ResourceManager manager) {
        if (!MipKernelGuard.requested()) { atlas.loadAndStitch(manager); return; }
        Minecraft game = Minecraft.getInstance();
        boolean eligible = atlas.getClass() == TextureAtlas.class && game != null && game.isOnSameThread() && MipKernelGuard.allowed();
        AtlasMipGeneration.load(atlas, eligible, TextureUtil::generateMipmaps, () -> atlas.loadAndStitch(manager));
    }

    @Redirect(method = "loadAndStitch", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/texture/TextureAtlasSprite;applyMipmaps(I)V"), require = 2, allow = 2)
    private void gore$p06Sprite(TextureAtlasSprite sprite, int level) {
        if (!MipKernelGuard.requested()) { sprite.applyMipmaps(level); return; }
        AtlasMipGeneration.sprite(this, sprite, sprite.getClass() == TextureAtlasSprite.class, () -> sprite.applyMipmaps(level));
    }
}
