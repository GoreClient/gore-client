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
// Modified for Gore Client, 2026-12-23: joins their swing, bow and equip mixins and uses Gore's settings.
// Modified for Gore Client, 2026-12-29: a new text on the held item does not lower the hand.
// Source: https://github.com/Polyfrost/OverflowAnimationsV2 (commit 936997c1)

package gg.gore.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import gg.gore.client.overflow.ItemTransformOverrides;
import gg.gore.client.overflow.OverflowSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.ItemInHandRenderer;
import net.minecraft.client.render.entity.ItemRenderer;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.entity.living.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(ItemInHandRenderer.class)
abstract class OverflowHandMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    @Final
    private ItemRenderer renderer;

    @Shadow
    private ItemStack itemInHand;

    @Shadow
    private int selectedSlot;

    // Vanilla 1.8 passes no swing while an item is in use.
    @ModifyArg(method = "renderInFirstPerson(F)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/ItemInHandRenderer;applyFirstPersonTransform(FF)V"), index = 1)
    private float gore$itemUsageSwinging(final float swingProgress, @Local(argsOnly = true) final float tickDelta) {
        return this.itemInHand != null && OverflowSettings.swingsDuring(this.itemInHand.getUseAction()) ? this.minecraft.player.getAttackAnimationProgress(tickDelta) : swingProgress;
    }

    @WrapOperation(method = "applyBowNocking", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/platform/GlStateManager;scalef(FFF)V"))
    private void gore$legacyBowPull(final float x, final float y, final float z, final Operation<Void> original) {
        final boolean legacy = ItemTransformOverrides.usesLegacyFirstPerson(this.itemInHand, ItemTransformOverrides.drawnModel(this.minecraft.player, this.itemInHand));
        if (legacy) {
            GlStateManager.rotatef(-335.0F, 0.0F, 0.0F, 1.0F);
            GlStateManager.rotatef(-50.0F, 0.0F, 1.0F, 0.0F);
        }
        original.call(x, y, z);
        if (legacy) {
            GlStateManager.rotatef(50.0F, 0.0F, 1.0F, 0.0F);
            GlStateManager.rotatef(335.0F, 0.0F, 0.0F, 1.0F);
        }
    }

    /** Hypixel sends the item in your hand again and again with another text on it. The hand must not dip each time. */
    @Unique
    private boolean gore$onlyTextChanged() {
        final PlayerInventory inventory = this.minecraft.player.inventory;
        final ItemStack stack = inventory.getSelectedItem();
        if (this.selectedSlot != inventory.selectedSlot || stack == null || this.itemInHand == null
                || stack.getItem() != this.itemInHand.getItem() || stack.getMetadata() != this.itemInHand.getMetadata() || stack.size != this.itemInHand.size) {
            return false;
        }
        this.itemInHand = stack;
        return true;
    }

    @ModifyVariable(method = "tick()V", at = @At("LOAD"))
    private boolean gore$equipLogic(final boolean reequip) {
        if (!OverflowSettings.on(OverflowSettings.ITEM_SWITCH)) {
            return reequip && !gore$onlyTextChanged();
        }
        final PlayerInventory inventory = this.minecraft.player.inventory;
        final ItemStack stack = inventory.getSelectedItem();
        boolean keep = this.selectedSlot == inventory.selectedSlot && stack == this.itemInHand;
        if (this.itemInHand == null && stack == null) {
            keep = true;
        }
        if (stack != null && this.itemInHand != null && stack != this.itemInHand
                && stack.getItem() == this.itemInHand.getItem() && stack.getMetadata() == this.itemInHand.getMetadata()) {
            this.itemInHand = stack;
            keep = true;
        }
        return !keep;
    }
}
