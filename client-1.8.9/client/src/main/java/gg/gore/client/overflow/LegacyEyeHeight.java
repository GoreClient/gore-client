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
// Modified for Gore Client, 2026-12-23: keeps only the 1.7 sneak animation and uses Gore's settings.
// Source: https://github.com/Polyfrost/OverflowAnimationsV2 (commit 936997c1)

package gg.gore.client.overflow;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.util.math.MathHelper;

/** Eye height of the drawn camera only; gameplay keeps the real one. */
public final class LegacyEyeHeight {
    private static final float STANDING_EYE_HEIGHT = 1.62F;
    private static final float OLD_SNEAK_OFFSET = 0.08F;

    private static float lastEyeHeight = Float.NaN;
    private static float eyeHeight;
    private static Entity lastCamera;
    private static boolean lastSleeping;

    private LegacyEyeHeight() {
    }

    public static void tick(final Entity camera) {
        if (camera == null) {
            lastCamera = null;
            return;
        }
        tick(camera, camera.getEyeHeight(), camera instanceof PlayerEntity && ((PlayerEntity) camera).isSleeping());
    }

    private static void tick(final Entity camera, final float target, final boolean sleeping) {
        if (Float.isNaN(lastEyeHeight) || camera != lastCamera || sleeping != lastSleeping) {
            eyeHeight = target;
        }
        lastCamera = camera;
        lastSleeping = sleeping;

        lastEyeHeight = eyeHeight;
        eyeHeight = next(eyeHeight, target, isOldSneakModel(), OverflowSettings.unsneakSpeed());
    }

    static float next(final float current, final float target, final boolean smooth, final float speed) {
        return smooth && target > current ? current + (target - current) * speed : target;
    }

    public static float get(final Entity camera, final float vanillaEyeHeight, final float tickDelta) {
        if (isOldSneakModel() && camera == lastCamera) {
            return lastEyeHeight + (eyeHeight - lastEyeHeight) * tickDelta;
        }
        return vanillaEyeHeight;
    }

    public static boolean isOldSneakModel() {
        return OverflowSettings.on(OverflowSettings.SNEAK);
    }

    public static float modelOffset(final Entity entity, final float tickDelta) {
        final Minecraft minecraft = Minecraft.getInstance();
        if (!isOldSneakModel() || entity != minecraft.player || minecraft.getCamera() != entity || minecraft.player.isSleeping()) {
            return 0.0F;
        }

        return MathHelper.clamp(STANDING_EYE_HEIGHT - get(entity, STANDING_EYE_HEIGHT, tickDelta), 0.0F, OLD_SNEAK_OFFSET);
    }
}
