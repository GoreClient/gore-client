package gg.gore.sky.mixin;

import net.minecraft.client.render.texture.TextureManager;
import net.minecraft.client.resource.manager.ResourceManager;
import gg.gore.sky.PackSky;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TextureManager.class)
abstract class PackSkyReloadMixin {
    @Inject(method="reload(Lnet/minecraft/client/resource/manager/ResourceManager;)V",
            at=@At("RETURN"),require=1)
    private void gore$reloadPackSky(ResourceManager manager,CallbackInfo ci) {
        PackSky.reload(manager);
    }
}
