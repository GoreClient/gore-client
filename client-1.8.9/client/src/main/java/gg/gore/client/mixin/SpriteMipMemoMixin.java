package gg.gore.client.mixin;

import gg.gore.client.performance.resource.AtlasMipGeneration;
import gg.gore.client.performance.resource.minecraft.MipKernelGuard;
import net.minecraft.client.render.texture.TextureAtlasSprite;
import net.minecraft.client.render.texture.TextureUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(TextureAtlasSprite.class)
abstract class SpriteMipMemoMixin {
    @Redirect(method = "applyMipmaps", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/texture/TextureUtil;generateMipmaps(II[[I)[[I"), require = 1, allow = 1)
    private int[][] gore$p06Memo(int level, int width, int[][] input) {
        if (!MipKernelGuard.requested()) return TextureUtil.generateMipmaps(level, width, input);
        return AtlasMipGeneration.generate(this, true, level, width, input, TextureUtil::generateMipmaps);
    }
}
