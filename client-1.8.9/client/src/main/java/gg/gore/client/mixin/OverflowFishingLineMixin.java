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
// Modified for Gore Client, 2026-12-23: keeps only the 1.7 line and follows Gore's FOV setting.
// Source: https://github.com/Polyfrost/OverflowAnimationsV2 (commit 936997c1)

package gg.gore.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import gg.gore.client.overflow.OverflowSettings;
import gg.gore.client.studio.StudioConfig.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.entity.FishingBobberRenderer;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(FishingBobberRenderer.class)
abstract class OverflowFishingLineMixin {
    @WrapOperation(method = "render(Lnet/minecraft/entity/FishingBobberEntity;DDDFF)V", at = @At(value = "NEW", target = "(DDD)Lnet/minecraft/util/math/Vec3d;"))
    private Vec3d gore$fishingLinePosition(final double x, final double y, final double z, final Operation<Vec3d> original) {
        if (!OverflowSettings.on(OverflowSettings.ROD)) {
            return original.call(x, y, z);
        }
        final double fov = (Mod.FOV.enabled ? Mod.FOV.get(0) : Minecraft.getInstance().options.fov) / 110.0;
        return original.call(-fov + fov / 2.5 - fov / 8.0 + 0.16, 0.0, 0.4);
    }
}
