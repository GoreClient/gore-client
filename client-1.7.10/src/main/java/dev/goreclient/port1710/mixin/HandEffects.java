package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

import dev.goreclient.port1710.studio.StudioConfig;
import net.minecraft.client.render.ItemInHandRenderer;
import net.minecraft.item.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.item.UseAction;
import org.lwjgl.opengl.GL11;

@Mixin(ItemInHandRenderer.class)
abstract class HandEffects {
    @Shadow private ItemStack itemInHand;
    // Both fire quads use one translation and one base alpha in vanilla.
    @org.spongepowered.asm.mixin.injection.ModifyConstant(method="renderOnFireEffect(F)V",
        constant=@org.spongepowered.asm.mixin.injection.Constant(floatValue=-0.3F),require=1,allow=1)
    private float gore$fireHeight(float vanilla) {
        return Mod.OVERLAYS.enabled ? vanilla - (100 - Mod.OVERLAYS.get(9)) * .009F : vanilla;
    }

    @org.spongepowered.asm.mixin.injection.ModifyConstant(method="renderOnFireEffect(F)V",
        constant=@org.spongepowered.asm.mixin.injection.Constant(floatValue=0.9F),require=1,allow=1)
    private float gore$fireAlpha(float vanilla) {
        return Mod.OVERLAYS.enabled ? vanilla * (Mod.OVERLAYS.get(10) / 100F) : vanilla;
    }

    @Inject(method="renderOnFireEffect(F)V",at=@At("HEAD"),cancellable=true,require=1,allow=1)
    private void gore1710$fire(CallbackInfo ci) {
        if(Mod.OVERLAYS.enabled && (Mod.OVERLAYS.get(0)==0 || Mod.OVERLAYS.get(9)==0 || Mod.OVERLAYS.get(10)==0)) ci.cancel();
    }
    @Inject(method="renderInWaterEffect(F)V",at=@At("HEAD"),cancellable=true,require=1,allow=1)
    private void gore1710$water(CallbackInfo ci) {
        if(Mod.OVERLAYS.enabled && Mod.OVERLAYS.get(1)==0) ci.cancel();
    }
    @Inject(method="renderInWallEffect(FLnet/minecraft/client/render/texture/Sprite;)V",
            at=@At("HEAD"),cancellable=true,require=1,allow=1)
    private void gore1710$wall(CallbackInfo ci) {
        if(Mod.OVERLAYS.enabled && Mod.OVERLAYS.get(2)==0) ci.cancel();
    }
    @Inject(method="renderHand(F)V",at=@At("HEAD"),cancellable=true,require=1,allow=1)
    private void gore1710$hand(CallbackInfo ci) {
        if(Mod.OVERLAYS.enabled && Mod.OVERLAYS.get(itemInHand==null?3:4)==0) ci.cancel();
    }

    // Only suppress the eased yaw/pitch deltas after Lighting.turnOn. Do not
    // suppress the two lighting rotations or any equip, item or use animation.

    @ModifyArg(method="renderHand(F)V",index=0,require=1,allow=1,
            at=@At(value="INVOKE",target="Lorg/lwjgl/opengl/GL11;glRotatef(FFFF)V",remap=false,ordinal=2))
    private float gore1710$swayPitch(float original) {
        return Mod.OVERLAYS.enabled && Mod.OVERLAYS.get(5)==0?0f:original;
    }

    @ModifyArg(method="renderHand(F)V",index=0,require=1,allow=1,
            at=@At(value="INVOKE",target="Lorg/lwjgl/opengl/GL11;glRotatef(FFFF)V",remap=false,ordinal=3))
    private float gore1710$swayYaw(float original) {
        return Mod.OVERLAYS.enabled && Mod.OVERLAYS.get(5)==0?0f:original;
    }

    // How far the hand dips when the held item changes.
    @org.spongepowered.asm.mixin.injection.ModifyVariable(method="renderHand(F)V",at=@At(value="STORE",ordinal=0),index=2,require=1,allow=1)
    private float gore$equipMotion(float raised) {
        return Mod.ANIMATIONS.enabled?1f-(1f-raised)*Mod.ANIMATIONS.get(6)/100f:raised;
    }

    // The held item's three swing turns. The resting yaw and the use poses stay as they are.
    @ModifyArg(method="renderHand(F)V",index=0,require=3,allow=3,
            at=@At(value="INVOKE",target="Lorg/lwjgl/opengl/GL11;glRotatef(FFFF)V",remap=false),
            slice=@org.spongepowered.asm.mixin.injection.Slice(
                from=@At(value="INVOKE",target="Lorg/lwjgl/opengl/GL11;glEnable(I)V",remap=false,ordinal=2),
                to=@At(value="INVOKE",target="Lorg/lwjgl/opengl/GL11;glScalef(FFF)V",remap=false,ordinal=3)))
    private float gore$swingRotation(float angle) {
        return Mod.ANIMATIONS.enabled?angle*Mod.ANIMATIONS.get(7)/100f:angle;
    }

    @Unique
    private int gore1710$poseIndex() {
        if(itemInHand==null||!Mod.ITEM_POSE.enabled||itemInHand.getItem()==Items.FILLED_MAP)return -1;
        UseAction action=itemInHand.getUseAction();
        int group=action==UseAction.BLOCK?0:action==UseAction.BOW?1:itemInHand.getItem()==Items.FISHING_ROD?2:
            (action==UseAction.EAT||action==UseAction.DRINK)?3:4;
        return group*StudioConfig.POSE_STRIDE;
    }

    // Only the held-item matrix: after the map branch, before its matching pop.
    @Inject(method="renderHand(F)V",at=@At(value="INVOKE",remap=false,shift=At.Shift.AFTER,ordinal=3,
            target="Lorg/lwjgl/opengl/GL11;glPushMatrix()V"),require=1,allow=1)
    private void gore1710$offset(CallbackInfo ci) {
        int i=gore1710$poseIndex();
        if(i<0)return;
        Mod m=Mod.ITEM_POSE;
        GL11.glTranslatef(m.get(i)*.01f,m.get(i+1)*.01f,m.get(i+2)*.01f);
    }

    @Inject(method="renderHand(F)V",at=@At(value="INVOKE",remap=false,shift=At.Shift.AFTER,ordinal=3,
            target="Lorg/lwjgl/opengl/GL11;glScalef(FFF)V"),require=1,allow=1)
    private void gore1710$scale(CallbackInfo ci) {
        int i=gore1710$poseIndex();
        if(i<0)return;
        float size=Mod.ITEM_POSE.get(i+3)*.01f;
        int angle=Mod.ITEM_POSE.get(i+4);
        if(size!=1f)GL11.glScalef(size,size,size);
        if(angle!=0)GL11.glRotatef(angle,0f,0f,1f);
    }
}
