package gg.gore.client.mixin;

import gg.gore.client.performance.LiveModelBatch;
import gg.gore.client.performance.RenderOptions;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.model.entity.ArmorStandArmorModel;
import net.minecraft.client.render.model.entity.ArmorStandModel;
import net.minecraft.client.render.model.entity.EndermanModel;
import net.minecraft.client.render.model.entity.HumanoidModel;
import net.minecraft.client.render.model.entity.PlayerModel;
import net.minecraft.client.render.model.entity.SkeletonModel;
import net.minecraft.client.render.model.entity.ZombieModel;
import net.minecraft.client.render.model.entity.ZombieVillagerModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HumanoidModel.class)
abstract class HumanoidModelBatchMixin {
    @Redirect(method = "render", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/model/ModelPart;render(F)V"))
    private void gore$batchAdultBody(ModelPart part, float scale) {
        HumanoidModel model = (HumanoidModel) (Object) this;
        Class<?> type = model.getClass();
        boolean player = type == HumanoidModel.class || type == PlayerModel.class;
        boolean creature = type == ArmorStandModel.class || type == ArmorStandArmorModel.class ||
            type == EndermanModel.class || type == SkeletonModel.class || type == ZombieModel.class ||
            type == ZombieVillagerModel.class;
        LiveModelBatch.draw(part, scale, !model.isBaby &&
            ((player && RenderOptions.Feature.MODELS.enabled()) || (creature && RenderOptions.Feature.ENTITIES.enabled())));
    }

    @Inject(method = "render", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/platform/GlStateManager;popMatrix()V", ordinal = 1))
    private void gore$finishBody(CallbackInfo callback) {
        // An adult, non-sneaking player re-enters the same matrix for the skin overlay.
        if (!LiveModelBatch.joinsSkin((HumanoidModel) (Object) this)) LiveModelBatch.flush();
    }
}
