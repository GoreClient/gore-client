package gg.gore.client.mixin;

import gg.gore.client.performance.ArmorMerge;
import gg.gore.client.performance.LiveModelBatch;
import gg.gore.client.performance.EntityPassRecords;
import gg.gore.client.performance.PlayerCrowd;
import gg.gore.client.performance.RenderOptions;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.layer.AbstractArmorLayer;
import net.minecraft.client.render.model.Model;
import net.minecraft.client.render.model.entity.PlayerModel;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Group;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin({LivingEntityRenderer.class, AbstractArmorLayer.class})
abstract class EntityModelPassMixin {
    @Group(name = "modelPass", min = 1)
    @Redirect(method = {"renderModel", "renderArmor"}, at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/model/Model;render(Lnet/minecraft/entity/Entity;FFFFFF)V"), require = 0)
    private void gore$drawOpaquePass(Model model, Entity entity, float movement, float distance,
            float age, float yaw, float pitch, float scale) {
        boolean batchPlayers = RenderOptions.Feature.MODELS.enabled();
        boolean allowed = LiveModelBatch.allows(entity);
        if (allowed && batchPlayers && entity instanceof LivingEntity && (Object) this instanceof AbstractArmorLayer
                && ArmorMerge.take(model, (LivingEntity) entity, movement, distance, age, yaw, pitch, scale)) return;
        if (PlayerCrowd.Check.on()) {
            ArmorMerge.check(model, movement, distance, age, yaw, pitch, scale, (Object) this instanceof AbstractArmorLayer);
            return;
        }
        boolean previous = LiveModelBatch.setAllowed(allowed);
        PlayerModel previousPlayer = LiveModelBatch.setJoinedPlayer(
            allowed && batchPlayers && EntityPassRecords.isPlayerModel(this, model, entity) &&
                !((PlayerModel) model).isBaby && !entity.isSneaking() ? (PlayerModel) model : null);
        try {
            model.render(entity, movement, distance, age, yaw, pitch, scale);
        } finally {
            LiveModelBatch.flush();
            LiveModelBatch.setJoinedPlayer(previousPlayer);
            LiveModelBatch.setAllowed(previous);
        }
    }
}
