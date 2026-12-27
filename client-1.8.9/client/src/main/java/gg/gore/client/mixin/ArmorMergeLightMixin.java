package gg.gore.client.mixin;

import gg.gore.client.performance.ArmorMerge;
import net.minecraft.client.render.platform.GLX;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GLX.class)
abstract class ArmorMergeLightMixin {
    @Inject(method = "multiTexCoord2f", at = @At("HEAD"))
    private static void gore$light(int unit, float u, float v, CallbackInfo callback) {
        if (unit == GLX.GL_TEXTURE1) ArmorMerge.light(u, v);
    }
}
