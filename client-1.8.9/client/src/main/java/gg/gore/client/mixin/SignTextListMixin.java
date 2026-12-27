package gg.gore.client.mixin;

import gg.gore.client.performance.SignTextLists;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.client.render.block.entity.SignRenderer;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sign text drawn from one cached display list per sign instead of wrapping, formatting and immediate-mode drawing
 * every glyph every frame (signs were 18% of the render thread in the bench world). Off: -Dgore.performance.signLists=false
 */
@Mixin(SignRenderer.class)
abstract class SignTextListMixin extends BlockEntityRenderer<SignBlockEntity> {
    @Unique private static final Text[] gore$NO_LINES = new Text[0];
    @Unique private boolean gore$drawn;

    @Inject(method = "render(Lnet/minecraft/block/entity/SignBlockEntity;DDDFI)V", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
        target = "Lnet/minecraft/client/render/platform/GlStateManager;depthMask(Z)V", ordinal = 0))
    private void gore$drawCachedText(SignBlockEntity sign, double x, double y, double z, float tickDelta, int destroyStage,
                                      CallbackInfo callback) {
        gore$drawn = destroyStage < 0 && SignTextLists.ENABLED
            && gg.gore.client.performance.RenderOptions.Feature.SIGN_LIST.enabled()
            && SignTextLists.draw(sign, getTextRenderer());
    }

    /** The first read of {@code lines} is the vanilla loop condition: an empty array skips the loop after a cached draw. */
    @Redirect(method = "render(Lnet/minecraft/block/entity/SignBlockEntity;DDDFI)V", at = @At(value = "FIELD", ordinal = 0,
        target = "Lnet/minecraft/block/entity/SignBlockEntity;lines:[Lnet/minecraft/text/Text;"))
    private Text[] gore$skipVanillaText(SignBlockEntity sign) {
        if (gore$drawn) {
            gore$drawn = false;
            return gore$NO_LINES;
        }
        return sign.lines;
    }
}
