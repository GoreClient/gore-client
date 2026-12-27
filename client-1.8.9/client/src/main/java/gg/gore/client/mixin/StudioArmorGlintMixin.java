package gg.gore.client.mixin;

import gg.gore.client.studio.StudioConfig.Mod;
import gg.gore.client.studio.StudioVisuals;
import net.minecraft.client.render.entity.layer.AbstractArmorLayer;
import net.minecraft.client.render.model.Model;
import net.minecraft.entity.Entity;
import org.lwjgl.opengl.GL11;
import gg.gore.client.performance.LiveModelBatch;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(AbstractArmorLayer.class)
abstract class StudioArmorGlintMixin {
    @Redirect(method = "renderEnchantmentGlint(Lnet/minecraft/entity/living/LivingEntity;Lnet/minecraft/client/render/model/Model;FFFFFFF)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/model/Model;render(Lnet/minecraft/entity/Entity;FFFFFF)V"),
        require = 1, allow = 1)
    private void gore$armorGlint(Model model, Entity entity, float movement, float distance,
            float age, float yaw, float pitch, float scale) {
        // The glow only shows where it lies exactly on the armour, so it has to be drawn the same way as the armour was.
        boolean previous = LiveModelBatch.setAllowed(LiveModelBatch.allows(entity));
        try {
            gore$drawGlint(model, entity, movement, distance, age, yaw, pitch, scale);
        } finally {
            LiveModelBatch.flush();
            LiveModelBatch.setAllowed(previous);
        }
    }

    @Unique
    private static void gore$drawGlint(Model model, Entity entity, float movement, float distance,
            float age, float yaw, float pitch, float scale) {
        if (!Mod.GLINT_COLOR.enabled || Mod.GLINT_COLOR.get(3) == 0) {
            model.render(entity, movement, distance, age, yaw, pitch, scale);
            return;
        }
        // Scope just this model draw. Vanilla owns the texture matrix, depth,
        // lighting and blend state, and its original current color is restored.
        GL11.glPushAttrib(GL11.GL_CURRENT_BIT);
        try {
            StudioVisuals.armorColor();
            model.render(entity, movement, distance, age, yaw, pitch, scale);
        } finally {
            GL11.glPopAttrib();
        }
    }
}
