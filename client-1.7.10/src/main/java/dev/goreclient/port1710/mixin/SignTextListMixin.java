package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.SignTextLists;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.client.render.block.entity.SignRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** An empty array at the first look at the lines skips vanilla's loop once the remembered text has been drawn. */
@Mixin(SignRenderer.class)
abstract class SignTextListMixin extends BlockEntityRenderer {
    @Unique private static final String[] gore1710$NONE = new String[0];

    // Only the loop test is asked again for every line; the reads inside the loop are other instructions.
    @Unique private boolean gore1710$vanilla;

    @Redirect(method = "render(Lnet/minecraft/block/entity/SignBlockEntity;DDDF)V", at = @At(value = "FIELD", ordinal = 0,
            target = "Lnet/minecraft/block/entity/SignBlockEntity;lines:[Ljava/lang/String;"), require = 1, allow = 1)
    private String[] gore1710$text(SignBlockEntity sign) {
        if (!gore1710$vanilla) {
            if (SignTextLists.draw(sign, getTextRenderer())) return gore1710$NONE;
            gore1710$vanilla = true;
        }
        return sign.lines;
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "render(Lnet/minecraft/block/entity/SignBlockEntity;DDDF)V", at = @At("HEAD"), require = 1, allow = 1)
    private void gore1710$fresh(SignBlockEntity sign, double x, double y, double z, float tickDelta, org.spongepowered.asm.mixin.injection.callback.CallbackInfo callback) {
        gore1710$vanilla = false;
    }
}
