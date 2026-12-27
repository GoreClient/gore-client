package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.ArmorMerge;
import net.minecraft.client.render.platform.GLX;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GLX.class)
abstract class ArmorMergeLightMixin {
    @Inject(method = "multiTexCoord2f", at = @At("HEAD"), require = 1)
    private static void gore1710$light(int unit, float u, float v, CallbackInfo callback) {
        if (unit == GLX.GL_TEXTURE1) ArmorMerge.light(u, v);
    }
}
