package gg.gore.client.mixin;

import gg.gore.client.studio.SaturationBar;
import net.minecraft.client.render.texture.TextureManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TextureManager.class)
abstract class SaturationPackMixin {
    @Inject(method = "reload(Lnet/minecraft/client/resource/manager/ResourceManager;)V", at = @At("HEAD"), require = 1)
    private void gore$newIcons(CallbackInfo callback) { SaturationBar.packChanged(); }
}
