package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.ArmorMerge;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.model.Model;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.LivingEntity;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hands armour pieces, their glow and player names to ArmorMerge. */
@Mixin(LivingEntityRenderer.class)
abstract class ArmorMergeLivingMixin implements ArmorMerge.LaterName {
    @Shadow protected Model decorationModel;
    @Shadow protected abstract int bindTexture(LivingEntity wearer, int slot, float delta);
    @Shadow protected abstract void renderNameTag(LivingEntity subject, double x, double y, double z);

    @Unique private boolean gore1710$take;
    @Unique private boolean gore1710$glow;
    @Unique private float gore1710$delta;

    @Redirect(method = "render(Lnet/minecraft/entity/living/LivingEntity;DDDFF)V", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/entity/LivingEntityRenderer;bindTexture(Lnet/minecraft/entity/living/LivingEntity;IF)I"), require = 1, allow = 1)
    private int gore1710$piece(LivingEntityRenderer renderer, LivingEntity wearer, int slot, float delta) {
        if (slot == 0) ArmorMerge.wearer();
        ArmorMerge.picture(null);
        int kind = bindTexture(wearer, slot, delta);
        gore1710$take = kind > 0 && ArmorMerge.canTake(decorationModel, wearer);
        gore1710$glow = gore1710$take && (kind & 15) == 15;
        gore1710$delta = delta;
        // The lowest four bits ask for the glow, which waits with the piece.
        return gore1710$glow ? kind - 14 : kind;
    }

    @Redirect(method = "render(Lnet/minecraft/entity/living/LivingEntity;DDDFF)V", at = @At(value = "INVOKE", ordinal = 0, target =
        "Lnet/minecraft/client/render/model/Model;render(Lnet/minecraft/entity/Entity;FFFFFF)V"), require = 1, allow = 1)
    private void gore1710$armor(Model model, Entity wearer, float movement, float distance, float age, float yaw, float pitch, float scale) {
        gore1710$draw(model, wearer, movement, distance, age, yaw, pitch, scale);
        if (gore1710$glow) {
            ArmorMerge.glint(model, wearer.ticks + gore1710$delta);
            gore1710$glow = false;
            GL11.glColor4f(1f, 1f, 1f, 1f);
        }
    }

    @Redirect(method = "render(Lnet/minecraft/entity/living/LivingEntity;DDDFF)V", at = @At(value = "INVOKE", ordinal = 1, target =
        "Lnet/minecraft/client/render/model/Model;render(Lnet/minecraft/entity/Entity;FFFFFF)V"), require = 1, allow = 1)
    private void gore1710$leatherEdge(Model model, Entity wearer, float movement, float distance, float age, float yaw, float pitch, float scale) {
        gore1710$draw(model, wearer, movement, distance, age, yaw, pitch, scale);
    }

    @Unique
    private void gore1710$draw(Model model, Entity wearer, float movement, float distance, float age, float yaw, float pitch, float scale) {
        if (gore1710$take) ArmorMerge.take(model, (LivingEntity) wearer, movement, distance, age, yaw, pitch, scale);
        else model.render(wearer, movement, distance, age, yaw, pitch, scale);
    }

    @Inject(method = "renderNameTag(Lnet/minecraft/entity/living/LivingEntity;DDD)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void gore1710$later(LivingEntity subject, double x, double y, double z, CallbackInfo callback) {
        if (ArmorMerge.name((LivingEntityRenderer) (Object) this, subject, x, y, z)) callback.cancel();
    }

    @Override public void gore1710$name(LivingEntity subject, double x, double y, double z) { renderNameTag(subject, x, y, z); }
}
