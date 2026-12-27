package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.NativeParts;
import net.minecraft.client.render.model.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** With the Vulkan engine the graphics card turns every plain body part of every creature. */
@Mixin(ModelPart.class)
abstract class NativePartMixin {
    @Inject(method = "render(F)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void gore1710$native(float scale, CallbackInfo callback) {
        if (NativeParts.ON && NativeParts.draw((ModelPart) (Object) this, scale)) callback.cancel();
    }
}
