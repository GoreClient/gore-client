package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.PlayerCrowd;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.model.Model;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Test only: the body the usual way would draw, for PlayerCrowd's comparison. */
@Mixin(LivingEntityRenderer.class)
abstract class PlayerCrowdCheckMixin {
    @Redirect(method = "renderModel", at = @At(value = "INVOKE", ordinal = 0, target =
        "Lnet/minecraft/client/render/model/Model;render(Lnet/minecraft/entity/Entity;FFFFFF)V"), require = 1, allow = 1)
    private void gore1710$body(Model model, Entity entity, float movement, float distance, float age, float yaw, float pitch, float scale) {
        if (PlayerCrowd.Check.on()) PlayerCrowd.Check.model(model, movement, distance, age, yaw, pitch, scale, null, -1);
        else model.render(entity, movement, distance, age, yaw, pitch, scale);
    }
}
