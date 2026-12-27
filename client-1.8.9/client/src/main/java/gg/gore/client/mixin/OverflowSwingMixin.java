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
// Modified for Gore Client, last on 2026-12-27: uses Gore's settings, Gore's Hit Delay Fix wins, using items while mining is opt-in, and blocking while mining lets go of the block first.
// Source: https://github.com/Polyfrost/OverflowAnimationsV2 (commit 936997c1)

package gg.gore.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import gg.gore.client.overflow.LegacyFirstPerson;
import gg.gore.client.overflow.OverflowSettings;
import gg.gore.client.studio.StudioConfig.Mod;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.ClientPlayerInteractionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleManager;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.client.options.GameOptions;
import net.minecraft.client.options.KeyBinding;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.item.ItemStack;
import net.minecraft.item.UseAction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class OverflowSwingMixin {
    @Shadow
    public LocalClientPlayerEntity player;

    @Shadow
    public ClientWorld world;

    @Shadow
    public HitResult crosshairTarget;

    @Shadow
    public ParticleManager particleManager;

    @Shadow
    public ClientPlayerInteractionManager interactionManager;

    @Shadow
    private int attackCooldown;

    @Shadow
    public GameOptions options;

    /** A right click with a sword came while a block is being mined. */
    @Unique
    private boolean gore$letGo;

    @Unique
    private boolean gore$startAgain;

    @Unique
    private Block gore$targetedBlock() {
        if (this.crosshairTarget == null || this.crosshairTarget.type != HitResult.Type.BLOCK) {
            return null;
        }
        final Block block = this.world.getBlockState(this.crosshairTarget.getPos()).getBlock();
        return block.getMaterial() == Material.AIR ? null : block;
    }

    @Inject(method = "handleMouseDown(Z)V", at = @At("HEAD"))
    private void gore$usageSwinging(final boolean holdingAttack, final CallbackInfo ci) {
        if (!Mod.ANIMATIONS.enabled || !holdingAttack || this.attackCooldown > 0 || !this.player.hasItemInUse()
                || !OverflowSettings.swingsDuring(this.player.getItemInUse().getUseAction())) {
            return;
        }
        if (this.gore$targetedBlock() != null) {
            this.particleManager.addBlockMiningParticles(this.crosshairTarget.getPos(), this.crosshairTarget.face);
        } else if (!OverflowSettings.on(OverflowSettings.AIR_SWING)) {
            return;
        }
        LegacyFirstPerson.fakeSwing(this.player);
    }

    @Inject(method = "doAttack()V", at = @At("HEAD"))
    private void gore$fakeMissPenaltySwing(final CallbackInfo ci) {
        if (!OverflowSettings.on(OverflowSettings.MISS_SWING) || Mod.HIT_DELAY_FIX.enabled || this.attackCooldown <= 0 || this.attackCooldown > 10
                || this.crosshairTarget == null || !this.interactionManager.hasAttackCooldown()) {
            return;
        }
        if (this.crosshairTarget.type == HitResult.Type.BLOCK && this.gore$targetedBlock() == null) {
            return;
        }
        LegacyFirstPerson.fakeSwing(this.player);
    }

    @ModifyExpressionValue(method = "doUse()V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/ClientPlayerInteractionManager;isMiningBlock()Z"))
    private boolean gore$blockHitWhileMining(final boolean original) {
        if (!original || OverflowSettings.on(OverflowSettings.USE_WHILE_MINING)) {
            return false;
        }
        final ItemStack held = this.player.inventory.getSelectedItem();
        this.gore$letGo = held != null && held.getUseAction() == UseAction.BLOCK && OverflowSettings.on(OverflowSettings.BLOCK_HIT);
        return true;
    }

    /**
     * 1.7 starts to block while the left button is still held on a block; 1.8 ignores the right click. So the block is let go
     * for one tick and the click comes again on the next one: the server sees the same as from a player who lifts the left button and then blocks.
     */
    @ModifyVariable(method = "handleMouseDown(Z)V", at = @At("HEAD"), argsOnly = true)
    private boolean gore$letGoToBlock(final boolean holdingAttack) {
        if (!this.gore$letGo) {
            return holdingAttack;
        }
        this.gore$letGo = false;
        this.gore$startAgain = true;
        KeyBinding.click(this.options.useKey.getKeyCode());
        return false;
    }

    /** The game remembers the block it let go of and would go on with it without telling the server, which then keeps the block. So it is started anew. */
    @WrapOperation(method = "handleMouseDown(Z)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/ClientPlayerInteractionManager;tickBlockMining(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/util/math/Direction;)Z"))
    private boolean gore$mineAgain(final ClientPlayerInteractionManager manager, final BlockPos pos, final Direction face, final Operation<Boolean> mine) {
        final boolean again = this.gore$startAgain && !manager.isMiningBlock();
        this.gore$startAgain = false;
        return again ? manager.startMiningBlock(pos, face) : mine.call(manager, pos, face);
    }
}
