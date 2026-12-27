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
// Modified for Gore Client, 2026-12-24: ported to 1.7.10 with Gore's settings. Gore's Hit Delay Fix wins.
// Source: https://github.com/Polyfrost/OverflowAnimationsV2 (commit 936997c1)

package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
import net.minecraft.block.material.Material;
import net.minecraft.client.ClientPlayerInteractionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.world.HitResult;
import net.minecraft.world.HitResult__Type;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class AttackMotionMixin {
    @Shadow public LocalClientPlayerEntity player;
    @Shadow public ClientWorld world;
    @Shadow public HitResult crosshairTarget;
    @Shadow public ClientPlayerInteractionManager interactionManager;
    @Shadow private int attackCooldown;

    @Unique private boolean gore$onBlock(){
        return crosshairTarget!=null&&crosshairTarget.type==HitResult__Type.BLOCK
            &&world.getBlock(crosshairTarget.x,crosshairTarget.y,crosshairTarget.z).getMaterial()!=Material.AIR;
    }

    /** Visual only: no swing packet. */
    @Unique private void gore$fakeSwing(){
        int duration=((SwingDuration)player).gore$armSwingDuration();
        if(!player.armSwinging||player.armSwingingTicks>=duration/2||player.armSwingingTicks<0){
            player.armSwingingTicks=-1;
            player.armSwinging=true;
        }
    }

    // This game already swings at blocks while an item is in use.
    @Inject(method="handleMouseDown(Z)V",at=@At("HEAD"),require=1,allow=1)
    private void gore$swingAtAir(boolean attacking,CallbackInfo ci){
        if(Mod.ANIMATIONS.enabled&&Mod.ANIMATIONS.get(14)!=0&&attacking&&attackCooldown<=0
                &&player.hasItemInUse()&&!gore$onBlock())gore$fakeSwing();
    }

    @Inject(method="doAttack()V",at=@At("HEAD"),require=1,allow=1)
    private void gore$attack(CallbackInfo ci){
        if(Mod.HIT_DELAY_FIX.enabled){
            // Every click counts, whatever set the counter: a miss, a closed menu or the window getting focus.
            // From https://github.com/ghast/HitDelayFixMod (MIT License, Copyright (c) 2020-2024 AuraSide, Inc.).
            attackCooldown=0;
            return;
        }
        if(!Mod.ANIMATIONS.enabled||Mod.ANIMATIONS.get(9)==0||attackCooldown<=0||attackCooldown>10
                ||crosshairTarget==null||!interactionManager.hasAttackCooldown())return;
        if(crosshairTarget.type==HitResult__Type.BLOCK&&!gore$onBlock())return;
        gore$fakeSwing();
    }
}
