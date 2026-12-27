package gg.gore.client.mixin;

import gg.gore.client.performance.ArmorMerge;
import net.minecraft.client.render.entity.layer.AbstractArmorLayer;
import net.minecraft.client.render.model.Model;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.resource.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells ArmorMerge which picture and colour a piece has, and hands it the enchantment glow. */
@Mixin(AbstractArmorLayer.class)
abstract class ArmorMergeLayerMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void gore$wearer(CallbackInfo callback) { ArmorMerge.wearer(); }

    @ModifyArg(method = "renderArmor", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/entity/LivingEntityRenderer;bindTexture(Lnet/minecraft/resource/Identifier;)V"), require = 2, allow = 2)
    private Identifier gore$picture(Identifier id) {
        ArmorMerge.picture(id);
        return id;
    }

    @Redirect(method = "renderArmor", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/platform/GlStateManager;color4f(FFFF)V"), require = 2)
    private void gore$color(float r, float g, float b, float a) {
        ArmorMerge.color(r, g, b, a);
        GlStateManager.color4f(r, g, b, a);
    }

    @Inject(method = "renderEnchantmentGlint", at = @At("HEAD"), cancellable = true)
    private void gore$glow(LivingEntity wearer, Model model, float movement, float distance, float tickDelta, float bob, float yaw,
            float pitch, float scale, CallbackInfo callback) {
        if (!ArmorMerge.glint(model, wearer.ticks + tickDelta)) return;
        // Vanilla ends the glow with these.
        GlStateManager.enableLighting();
        GlStateManager.depthMask(true);
        GlStateManager.depthFunc(515);
        GlStateManager.disableBlend();
        callback.cancel();
    }
}
