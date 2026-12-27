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
// Modified for Gore Client, 2026-12-23: replaces their OneConfig settings with Gore's own.
// Source: https://github.com/Polyfrost/OverflowAnimationsV2 (commit 936997c1)

package gg.gore.client.overflow;

import gg.gore.client.studio.StudioConfig.Mod;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.UseAction;

/** Maps Gore's "1.7 Animations" module to the OverflowAnimations options it uses. */
public final class OverflowSettings {
    public static final int BLOCK_HIT = 0, USE_SWING = 1, BOW = 2, SNEAK = 3, CONSUME = 4, ROD = 5,
            SNEAK_EASING = 8, MISS_SWING = 9, ITEM_POSITIONS = 10, THIRD_PERSON = 11, RED_ARMOR = 12,
            ITEM_SWITCH = 13, AIR_SWING = 14, USE_WHILE_MINING = 15;

    private OverflowSettings() {
    }

    public static boolean on(final int field) {
        return Mod.ANIMATIONS.enabled && Mod.ANIMATIONS.get(field) != 0;
    }

    /** Their punchingDuringUsage, split into Gore's separate block-hit and other-item switches. */
    public static boolean swingsDuring(final UseAction action) {
        return on(action == UseAction.BLOCK ? BLOCK_HIT : USE_SWING);
    }

    /** Which switch owns an item's first-person pose. */
    public static int positionField(final ItemStack stack) {
        final Item item = stack.getItem();
        if (item.shouldRotate()) {
            return ROD;
        }
        return positionField(stack.getUseAction());
    }

    static int positionField(final UseAction action) {
        if (action == UseAction.BOW) {
            return BOW;
        }
        return action == UseAction.EAT || action == UseAction.DRINK ? CONSUME : ITEM_POSITIONS;
    }

    /** Share of the remaining distance the camera rises each tick; their fixed 0.6 at Gore's default easing of 40. */
    static float unsneakSpeed() {
        return 1.0F - Mod.ANIMATIONS.get(SNEAK_EASING) * 0.01F;
    }
}
