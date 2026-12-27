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
// Modified for Gore Client, 2026-12-23: joins their sneak and sword-block model mixins.
// Source: https://github.com/Polyfrost/OverflowAnimationsV2 (commit 936997c1)

package gg.gore.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import gg.gore.client.overflow.LegacyEyeHeight;
import gg.gore.client.overflow.OverflowSettings;
import net.minecraft.client.render.model.entity.HumanoidModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(HumanoidModel.class)
abstract class OverflowModelMixin {
    @ModifyExpressionValue(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/Entity;isSneaking()Z"))
    private boolean gore$removeSneakTranslation(final boolean original) {
        return original && !LegacyEyeHeight.isOldSneakModel();
    }

    @ModifyExpressionValue(method = "setupAnimation", at = @At(value = "CONSTANT", args = "floatValue=-0.5235988F"))
    private float gore$oldBlockingArm(final float original) {
        return OverflowSettings.on(OverflowSettings.THIRD_PERSON) ? 0.0F : original;
    }
}
