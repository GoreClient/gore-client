package gg.gore.client.mixin;

import gg.gore.client.studio.ItemPoses;
import gg.gore.client.studio.StudioConfig.Mod;
import net.minecraft.client.render.ItemInHandRenderer;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandRenderer.class)
abstract class StudioLegacyHandMixin {
    @Shadow private ItemStack itemInHand;

    @org.spongepowered.asm.mixin.injection.ModifyVariable(method="applyFirstPersonTransform(FF)V",
        at=@At("HEAD"),argsOnly=true,ordinal=0)
    private float gore$equipMotion(float amount){
        return Mod.ANIMATIONS.enabled?amount*Mod.ANIMATIONS.get(6)/100f:amount;
    }

    @ModifyArg(method="applyFirstPersonTransform(FF)V",index=0,
        at=@At(value="INVOKE",target="Lnet/minecraft/client/render/platform/GlStateManager;rotatef(FFFF)V"))
    private float gore$swingRotation(float angle){
        // Keep the resting yaw and the model transform intact.
        if(!Mod.ANIMATIONS.enabled||angle==45f)return angle;
        return angle*Mod.ANIMATIONS.get(7)/100f;
    }

    // Place offsets in view space. Rotate and scale around the held item's
    // pivot after the vanilla equip and swing transform, inside its matrix scope.
    @Inject(method="applyFirstPersonTransform(FF)V",at=@At("HEAD"))
    private void gore$offsetItem(CallbackInfo ci){
        int i=ItemPoses.poseIndex(itemInHand);
        if(i<0)return;
        Mod m=Mod.ITEM_POSE;
        GlStateManager.translatef(m.get(i)*.01f,m.get(i+1)*.01f,m.get(i+2)*.01f);
    }

    @Inject(method="applyFirstPersonTransform(FF)V",at=@At("RETURN"))
    private void gore$poseItem(CallbackInfo ci){
        int i=ItemPoses.poseIndex(itemInHand);
        if(i<0)return;
        float size=Mod.ITEM_POSE.get(i+3)*.01f;
        int roll=Mod.ITEM_POSE.get(i+4);
        if(roll!=0)GlStateManager.rotatef(roll,0,0,1);
        if(size!=1f)GlStateManager.scalef(size,size,size);
    }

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

    @Inject(method="renderOnFireEffect",at=@At("HEAD"),cancellable=true)
    private void gore$fire(CallbackInfo ci){
        if(Mod.OVERLAYS.enabled && (Mod.OVERLAYS.get(0)==0 || Mod.OVERLAYS.get(9)==0 || Mod.OVERLAYS.get(10)==0))ci.cancel();
    }

    @Inject(method="renderInWaterEffect",at=@At("HEAD"),cancellable=true)
    private void gore$underwater(CallbackInfo ci){
        if(Mod.OVERLAYS.enabled&&Mod.OVERLAYS.get(1)==0)ci.cancel();
    }

    @Inject(method="renderInWallEffect",at=@At("HEAD"),cancellable=true)
    private void gore$inBlock(CallbackInfo ci){
        if(Mod.OVERLAYS.enabled&&Mod.OVERLAYS.get(2)==0)ci.cancel();
    }

    @Inject(method="applyHandSway",at=@At("HEAD"),cancellable=true)
    private void gore$sway(CallbackInfo ci){
        if(Mod.OVERLAYS.enabled&&Mod.OVERLAYS.get(5)==0)ci.cancel();
    }

    @Inject(method = "renderInFirstPerson(F)V", at = @At("HEAD"), require = 1, allow = 1, cancellable = true)
    private void gore$hideHand(float delta, CallbackInfo ci) {
        if(Mod.OVERLAYS.enabled&&Mod.OVERLAYS.get(itemInHand==null?3:4)==0){
            ci.cancel();
        }
    }
}
