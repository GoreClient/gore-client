package gg.gore.client.mixin;

import gg.gore.client.studio.*;
import gg.gore.client.studio.StudioConfig.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.options.GameOptions;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.entity.Entity;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
abstract class StudioGameRendererMixin {
    @Shadow private Minecraft minecraft;
    @Shadow private float fov;
    @Shadow private float lastFov;

    @Inject(method="getNightVisionScale(Lnet/minecraft/entity/living/LivingEntity;F)F",at=@At("RETURN"),cancellable=true)
    private void gore$nightVision(net.minecraft.entity.living.LivingEntity entity,float delta,
                                  CallbackInfoReturnable<Float> ci){
        if(Mod.NIGHT_VISION.enabled){
            float amount=Mod.NIGHT_VISION.get(1)!=0?1f:ci.getReturnValue();
            ci.setReturnValue(amount*Mod.NIGHT_VISION.get(0)/100f);
        }
    }

    @Inject(method="render(FJ)V",at=@At("HEAD"),require=1,allow=1)
    private void gore$expireBlurWithoutWorld(float delta,long start,CallbackInfo ci) {
        gg.gore.client.performance.StableTerrainCommands.onRenderBegin(minecraft);
        gg.gore.client.performance.SignTextLists.onRenderBegin(minecraft);
        gg.gore.client.performance.BlockEntityGroups.onRenderBegin(minecraft);
        MotionTrail.onRenderBegin(minecraft);
    }

    /** The world is on the screen, the hand is not yet. */
    @Inject(method="render(IFJ)V",at=@At(value="INVOKE",target="Lnet/minecraft/client/render/GameRenderer;renderItemInHand(FI)V"),require=1,allow=1)
    private void gore$turnBlur(int pass,float delta,long deadline,CallbackInfo ci){MotionTrail.turn(minecraft);}

    @Redirect(method="getFov(FZ)F",at=@At(value="FIELD",target="Lnet/minecraft/client/options/GameOptions;fov:F"))
    private float gore$baseFov(GameOptions options){return Mod.FOV.enabled?Mod.FOV.get(0):options.fov;}

    @Redirect(method="getFov(FZ)F",at=@At(value="FIELD",target="Lnet/minecraft/client/render/GameRenderer;fov:F"))
    private float gore$currentFov(GameRenderer renderer){return gore$effect(fov);}

    @Redirect(method="getFov(FZ)F",at=@At(value="FIELD",target="Lnet/minecraft/client/render/GameRenderer;lastFov:F"))
    private float gore$lastFov(GameRenderer renderer){return gore$effect(lastFov);}

    private float gore$effect(float factor){
        if(!Mod.FOV.enabled)return factor;
        float scale=Mod.FOV.get(1)/100f;
        if(minecraft.player!=null){
            if(minecraft.player.isSprinting())scale*=Mod.FOV.get(2)/100f;
            if(minecraft.player.hasStatusEffect(1))scale*=Mod.FOV.get(3)/100f;
            if(minecraft.player.hasStatusEffect(2))scale*=Mod.FOV.get(4)/100f;
            net.minecraft.item.ItemStack use=minecraft.player.getItemInUse();
            if(use!=null&&use.getItem() instanceof net.minecraft.item.BowItem)scale*=Mod.FOV.get(5)/100f;
        }
        return Math.max(.15f,1+(factor-1)*scale);
    }

    @Inject(method="getFov(FZ)F",at=@At("RETURN"),cancellable=true)
    private void gore$fov(float delta,boolean user,CallbackInfoReturnable<Float> ci){
        if(StudioInput.zoom || user&&Mod.FOV.enabled)
            ci.setReturnValue(Math.max(1,Math.min(165,ci.getReturnValue()/StudioInput.magnification())));
    }

    @ModifyArg(method="applyHurtCam",at=@At(value="INVOKE",ordinal=2,
        target="Lnet/minecraft/client/render/platform/GlStateManager;rotatef(FFFF)V"),index=0)
    private float gore$hurtAmount(float angle){return Mod.HURT.enabled?angle*Mod.HURT.get(0)/100f:angle;}

    // Only gate the world camera. The separate hand pass uses vanilla bob.
    @Redirect(method="setupCamera(FI)V", at=@At(value="FIELD",
        target="Lnet/minecraft/client/options/GameOptions;viewBobbing:Z"), require=1, allow=1)
    private boolean gore$worldCameraBob(GameOptions options) {
        return options.viewBobbing && (options.perspective != 0 || !gore$minimalBob(options));
    }

    @Unique
    private static boolean gore$minimalBob(GameOptions options) {
        return options instanceof MinimalViewBobbing && ((MinimalViewBobbing) options).gore$minimalViewBobbing();
    }

    // Preserve the existing Minimal response in third person only.
    // The mapped sway and tilt live in slots 5 and 6.
    @ModifyVariable(method = "applyViewBobbing(F)V", at = @At("STORE"),
        index = 5, require = 1, allow = 1)
    private float gore$minimalWalkingBob(float amplitude) {
        return gore$scaleBobbing(amplitude);
    }

    @ModifyVariable(method = "applyViewBobbing(F)V", at = @At("STORE"),
        index = 6, require = 1, allow = 1)
    private float gore$minimalWalkingTilt(float amplitude) {
        return gore$scaleBobbing(amplitude);
    }

    @Unique
    private float gore$scaleBobbing(float amplitude) {
        GameOptions options = minecraft.options;
        return MinimalViewBobbing.amplitude(amplitude, options.perspective != 0 && gore$minimalBob(options));
    }

    // Do not send 1..16 straight through the gamma multiplier: it clips most
    // of the lightmap early. Keep the two original engine endpoints exact.
    @Redirect(method="updateLightMap(F)V", at=@At(value="FIELD",
        target="Lnet/minecraft/client/options/GameOptions;gamma:F"), require=1, allow=1)
    private float gore$fullbright(GameOptions options) {
        if (!Mod.BRIGHT.enabled) return options.gamma;
        int level = Mod.BRIGHT.get(0);
        // In between, RGB already contains the requested blend. Gamma zero
        // keeps the engine's final 0.96 scale, 0.03 bias, clamp and packing.
        return level > 1 && level < 16 ? 0.0f : level;
    }

    // The three pre-gamma channels at the sole options read, after weather,
    // boss tint, night vision and vanilla's upper clamp. Never touch options.
    @ModifyVariable(method="updateLightMap(F)V", at=@At(value="FIELD",
        target="Lnet/minecraft/client/Minecraft;options:Lnet/minecraft/client/options/GameOptions;"),
        index=14, require=1, allow=1)
    private float gore$brightRed(float value) { return gore$brightChannel(value); }
    @ModifyVariable(method="updateLightMap(F)V", at=@At(value="FIELD",
        target="Lnet/minecraft/client/Minecraft;options:Lnet/minecraft/client/options/GameOptions;"),
        index=15, require=1, allow=1)
    private float gore$brightGreen(float value) { return gore$brightChannel(value); }
    @ModifyVariable(method="updateLightMap(F)V", at=@At(value="FIELD",
        target="Lnet/minecraft/client/Minecraft;options:Lnet/minecraft/client/options/GameOptions;"),
        index=16, require=1, allow=1)
    private float gore$brightBlue(float value) { return gore$brightChannel(value); }

    @Unique
    private float gore$brightChannel(float value) {
        if (!Mod.BRIGHT.enabled) return value;
        int level = Mod.BRIGHT.get(0);
        if (level <= 1 || level >= 16) return value;
        float inverse = 1.0f - value;
        float bright = 1.0f - inverse * inverse * inverse * inverse;
        // Interpolate the *visible* endpoints, not the unbounded gamma.
        // Headroom is slightly above 1 because vanilla scales before clipping.
        float ceiling = (1.0f - 0.03f) / 0.96f;
        float low = bright;
        float high = Math.min(ceiling, value * (1.0f - 16.0f) + bright * 16.0f);
        return low + (high - low) * ((level - 1) / 15.0f);
    }

    @Redirect(method="render(FJ)V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/entity/living/player/LocalClientPlayerEntity;updateLocalPlayerCamera(FF)V"))
    private void gore$look(LocalClientPlayerEntity player,float dx,float dy){
        if(!StudioInput.look(minecraft,player,dx,dy)){
            float scale=StudioInput.zoom ? StudioInput.aimScale() : 1.0f;
            player.updateLocalPlayerCamera(dx*scale,dy*scale);
        }
    }

    // Only the view transform sees these angles. Entity model and pick/raycast use the actor.
    @Redirect(method = "transformCamera(F)V", at = @At(value = "FIELD",
            target = "Lnet/minecraft/entity/Entity;yaw:F", opcode = Opcodes.GETFIELD))
    private float gore$freelookYaw(Entity view) {
        return StudioInput.cameraYaw(view, view.yaw);
    }

    @Redirect(method = "transformCamera(F)V", at = @At(value = "FIELD",
            target = "Lnet/minecraft/entity/Entity;lastYaw:F", opcode = Opcodes.GETFIELD))
    private float gore$freelookLastYaw(Entity view) {
        return StudioInput.cameraYaw(view, view.lastYaw);
    }

    @Redirect(method = "transformCamera(F)V", at = @At(value = "FIELD",
            target = "Lnet/minecraft/entity/Entity;pitch:F", opcode = Opcodes.GETFIELD))
    private float gore$freelookPitch(Entity view) {
        return StudioInput.cameraPitch(view, view.pitch);
    }

    @Redirect(method = "transformCamera(F)V", at = @At(value = "FIELD",
            target = "Lnet/minecraft/entity/Entity;lastPitch:F", opcode = Opcodes.GETFIELD))
    private float gore$freelookLastPitch(Entity view) {
        return StudioInput.cameraPitch(view, view.lastPitch);
    }

    @Redirect(method="render(FJ)V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/render/GameRenderer;renderWorld(FJ)V"))
    private void gore$freelook(GameRenderer renderer,float delta,long time){
        StudioInput.renderWorld(renderer,minecraft,delta,time);
    }
}
