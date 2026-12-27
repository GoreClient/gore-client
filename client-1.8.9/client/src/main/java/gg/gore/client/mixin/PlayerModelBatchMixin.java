package gg.gore.client.mixin;

import gg.gore.client.performance.LiveModelBatch;
import gg.gore.client.performance.RenderOptions;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.model.entity.PlayerModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerModel.class)
abstract class PlayerModelBatchMixin {
    @Redirect(method = "render", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/model/ModelPart;render(F)V"))
    private void gore$batchOuterSkin(ModelPart part, float scale) {
        PlayerModel model = (PlayerModel) (Object) this;
        LiveModelBatch.draw(part, scale, RenderOptions.Feature.MODELS.enabled() &&
            !model.isBaby && model.getClass() == PlayerModel.class);
    }

    @Inject(method = "render", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/platform/GlStateManager;popMatrix()V"))
    private void gore$finishOuterSkin(CallbackInfo callback) {
        LiveModelBatch.flush();
    }
}
