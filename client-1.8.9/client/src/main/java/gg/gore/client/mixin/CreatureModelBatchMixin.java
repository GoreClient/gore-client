package gg.gore.client.mixin;

import gg.gore.client.performance.LiveModelBatch;
import gg.gore.client.performance.RenderOptions;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.model.entity.ArmorStandModel;
import net.minecraft.client.render.model.entity.BlazeModel;
import net.minecraft.client.render.model.entity.ChickenModel;
import net.minecraft.client.render.model.entity.CreeperModel;
import net.minecraft.client.render.model.entity.EndermiteModel;
import net.minecraft.client.render.model.entity.GhastModel;
import net.minecraft.client.render.model.entity.IronGolemModel;
import net.minecraft.client.render.model.entity.MagmaCubeModel;
import net.minecraft.client.render.model.entity.QuadrupedModel;
import net.minecraft.client.render.model.entity.RabbitModel;
import net.minecraft.client.render.model.entity.SilverfishModel;
import net.minecraft.client.render.model.entity.SnowGolemModel;
import net.minecraft.client.render.model.entity.SpiderModel;
import net.minecraft.client.render.model.entity.SquidModel;
import net.minecraft.client.render.model.entity.VillagerModel;
import net.minecraft.client.render.model.entity.WolfModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({ArmorStandModel.class, BlazeModel.class, ChickenModel.class, CreeperModel.class,
    EndermiteModel.class, GhastModel.class, IronGolemModel.class, MagmaCubeModel.class,
    QuadrupedModel.class, RabbitModel.class, SilverfishModel.class, SnowGolemModel.class,
    SpiderModel.class, SquidModel.class, VillagerModel.class, WolfModel.class})
abstract class CreatureModelBatchMixin {
    @Redirect(method = "render", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/model/ModelPart;render(F)V"))
    private void gore$batchCreaturePart(ModelPart part, float scale) {
        LiveModelBatch.draw(part, scale, RenderOptions.Feature.ENTITIES.enabled() &&
            getClass().getName().startsWith("net.minecraft."));
    }

    // There are separate head/body transforms for some baby models. Finish each
    // group under its original transform instead of merging across matrix scopes.
    @Inject(method = "render", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/platform/GlStateManager;popMatrix()V"), require = 0)
    private void gore$finishCreatureMatrix(CallbackInfo callback) {
        LiveModelBatch.flush();
    }

    @Inject(method = "render", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/model/ModelPart;renderForceTransform(F)V"), require = 0)
    private void gore$finishBeforeVanillaPart(CallbackInfo callback) {
        LiveModelBatch.flush();
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void gore$finishCreature(CallbackInfo callback) {
        LiveModelBatch.flush();
    }
}
