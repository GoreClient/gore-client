package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.SignTextLists;
import net.minecraft.client.render.TextRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TextRenderer.class)
abstract class FontReloadMixin {
    @Inject(method = "reload", at = @At("HEAD"), require = 1, allow = 1)
    private void gore1710$forget(CallbackInfo callback) { SignTextLists.clear(); }
}
