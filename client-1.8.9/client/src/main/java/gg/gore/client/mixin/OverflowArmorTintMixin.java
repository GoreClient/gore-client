/**
 * OverflowAnimations
 * The all-you-could-want legacy animations mod for modern minecraft versions.
 * Brings back animations from the 1.7/1.8 era and more.
 * <p>
 * Copyright (C) 2024-2027 lowercasebtw
 * Copyright (C) 2024-2027 mixces
 * Copyright (C) 2024-2027 Contributors to the project retain their copyright
 * <p>
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * <p>
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * <p>
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 * <p>
 * "MINECRAFT" LINKING EXCEPTION TO THE GPL
 */
// Modified for Gore Client, 2026-12-23: keeps only the red armor option; the tint itself stays vanilla or Gore's Damage tint.
// Source: https://github.com/Polyfrost/OverflowAnimationsV2 (commit 936997c1)

package gg.gore.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import gg.gore.client.overflow.OverflowSettings;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.layer.AbstractArmorLayer;
import net.minecraft.client.render.model.Model;
import net.minecraft.entity.living.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AbstractArmorLayer.class)
abstract class OverflowArmorTintMixin {
    @Shadow
    @Final
    private LivingEntityRenderer<?> parent;

    @ModifyReturnValue(method = "colorsWhenDamaged", at = @At("RETURN"))
    private boolean gore$tintArmor(final boolean original) {
        return original || OverflowSettings.on(OverflowSettings.RED_ARMOR);
    }

    @WrapOperation(method = "renderArmor", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/entity/layer/AbstractArmorLayer;renderEnchantmentGlint(Lnet/minecraft/entity/living/LivingEntity;Lnet/minecraft/client/render/model/Model;FFFFFFF)V"))
    private void gore$glintTint(final AbstractArmorLayer<?> instance, final LivingEntity entity, final Model model, final float walkAnimationProgress, final float walkAnimationSpeed, final float tickDelta, final float bob, final float yaw, final float pitch, final float scale, final Operation<Void> original) {
        final boolean suspendCombiners = OverflowSettings.on(OverflowSettings.RED_ARMOR) && (entity.damagedTimer > 0 || entity.deathTicks > 0);
        if (suspendCombiners) {
            ((OverflowTintInvoker) this.parent).gore$tearDownOverlayColor();
        }

        original.call(instance, entity, model, walkAnimationProgress, walkAnimationSpeed, tickDelta, bob, yaw, pitch, scale);
        if (suspendCombiners) {
            ((OverflowTintInvoker) this.parent).gore$setupOverlayColor(entity, tickDelta, true);
        }
    }
}
