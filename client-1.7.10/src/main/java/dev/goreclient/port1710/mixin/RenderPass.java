package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.*;
import dev.goreclient.port1710.studio.StudioConfig.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.item.BowItem;
import net.minecraft.item.ItemStack;
import net.minecraft.client.options.GameOptions;
import net.minecraft.client.render.GameRenderer;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import java.nio.FloatBuffer;

@Mixin(GameRenderer.class)
abstract class RenderPass {
    @Shadow private Minecraft minecraft;

    @Inject(method="render(F)V",at=@At("HEAD"),require=1,allow=1)
    private void gore1710$expireBlurWithoutWorld(float delta,CallbackInfo ci) {
        StudioInput.zoomFrame(minecraft);
        MotionTrail.onRenderBegin(minecraft);
    }

    /** The world is on the screen, the hand is not yet. */
    @Inject(method="renderWorld(FJ)V",at=@At(value="INVOKE",target="Lnet/minecraft/client/render/GameRenderer;renderItemInHand(FI)V"),require=1,allow=1)
    private void gore$turnBlur(float delta,long deadline,CallbackInfo ci){MotionTrail.turn(minecraft);}
    @Unique private final FloatBuffer gore1710$model=BufferUtils.createFloatBuffer(16);
    @Unique private final FloatBuffer gore1710$projection=BufferUtils.createFloatBuffer(16);

    // The first clear starts the scene. The second discards the depth buffer for
    // the hand; the world transform and scene depth are both still valid here.
    @Inject(method="renderWorld(FJ)V",at=@At(value="INVOKE",target="Lorg/lwjgl/opengl/GL11;glClear(I)V",
        ordinal=1,remap=false),require=1,allow=1)
    private void gore1710$markers(float delta,long deadline,CallbackInfo ci){
        dev.goreclient.port1710.studio.TntTimer.frame(minecraft);
        if(minecraft.world==null || minecraft.screen!=null || minecraft.options.hideGui || minecraft.options.debugEnabled
            || !(Mod.WAYPOINTS.enabled && Waypoints.current(minecraft).length!=0 || dev.goreclient.port1710.party.PartyMarkers.wanted()))return;
        gore1710$model.clear();gore1710$projection.clear();
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX,gore1710$model);
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX,gore1710$projection);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT|GL11.GL_DEPTH_BUFFER_BIT|GL11.GL_COLOR_BUFFER_BIT|GL11.GL_TEXTURE_BIT
            |GL11.GL_CURRENT_BIT|GL11.GL_TRANSFORM_BIT|GL11.GL_POLYGON_BIT);
        try{
            GL11.glDisable(GL11.GL_LIGHTING);
            WaypointRenderer.capture(gore1710$model,gore1710$projection);
            WaypointRenderer.render(minecraft,delta);
            dev.goreclient.port1710.party.PartyMarkers.render(minecraft,delta);
        } finally { GL11.glPopAttrib(); }
    }

    @Shadow private float lastFov;
    @Shadow private float movementFovMultiplier;

    @Redirect(method="getFov(FZ)F",at=@At(value="FIELD",
        target="Lnet/minecraft/client/options/GameOptions;fov:F"),require=1,allow=1)
    private float gore1710$base(GameOptions options) {
        return Mod.FOV.enabled?Mod.FOV.get(0):options.fov;
    }
    @Redirect(method="getFov(FZ)F",at=@At(value="FIELD",
        target="Lnet/minecraft/client/render/GameRenderer;lastFov:F"),require=2,allow=2)
    private float gore1710$previous(GameRenderer self) {
        return gore1710$factor(lastFov);
    }
    @Redirect(method="getFov(FZ)F",at=@At(value="FIELD",
        target="Lnet/minecraft/client/render/GameRenderer;movementFovMultiplier:F"),require=1,allow=1)
    private float gore1710$current(GameRenderer self) {
        return gore1710$factor(movementFovMultiplier);
    }
    @Unique private float gore1710$factor(float factor) {
        if(!Mod.FOV.enabled)return factor;
        float amount=Mod.FOV.get(1)/100f;
        if(minecraft.player!=null) {
            if(minecraft.player.isSprinting())amount*=Mod.FOV.get(2)/100f;
            if(minecraft.player.hasStatusEffect(1))amount*=Mod.FOV.get(3)/100f;
            if(minecraft.player.hasStatusEffect(2))amount*=Mod.FOV.get(4)/100f;
            ItemStack item=minecraft.player.getItemInUse();
            if(item!=null && item.getItem() instanceof BowItem)amount*=Mod.FOV.get(5)/100f;
        }
        return Math.max(.15f,1+(factor-1f)*amount);
    }

    // Only gate the world camera. The separate hand pass uses vanilla bob.
    @Redirect(method="setupCamera(FI)V", at=@At(value="FIELD",
        target="Lnet/minecraft/client/options/GameOptions;viewBobbing:Z"), require=1, allow=1)
    private boolean gore$worldCameraBob(GameOptions options) {
        return options.viewBobbing && (options.perspective != 0 || !gore$minimalBob(options));
    }

    @Unique
    private static boolean gore$minimalBob(GameOptions options) {
        return options.viewBobbing && StudioConfig.minimalBob;
    }

    // Preserve the existing Minimal response in third person only.
    @Redirect(method="applyViewBobbing(F)V",at=@At(value="INVOKE",
        target="Lorg/lwjgl/opengl/GL11;glTranslatef(FFF)V",remap=false),require=1,allow=1)
    private void gore1710$bobShift(float x,float y,float z) {
        boolean small=gore$thirdPersonMinimalBob();
        GL11.glTranslatef(MinimalViewBobbing.amplitude(x,small),MinimalViewBobbing.amplitude(y,small),
            MinimalViewBobbing.amplitude(z,small));
    }
    @ModifyArg(method="applyViewBobbing(F)V",at=@At(value="INVOKE",
        target="Lorg/lwjgl/opengl/GL11;glRotatef(FFFF)V",remap=false),index=0,require=3,allow=3)
    private float gore1710$bobAngle(float amount){return MinimalViewBobbing.amplitude(amount,gore$thirdPersonMinimalBob());}

    @Unique
    private boolean gore$thirdPersonMinimalBob() {
        GameOptions options = minecraft.options;
        return options.perspective != 0 && gore$minimalBob(options);
    }

    @ModifyArg(method="applyHurtCam(F)V",at=@At(value="INVOKE",
        target="Lorg/lwjgl/opengl/GL11;glRotatef(FFFF)V",ordinal=2,remap=false),index=0,require=1,allow=1)
    private float gore1710$tilt(float angle){return Mod.HURT.enabled ? angle*Mod.HURT.get(0)/100f:angle;}

    // Do not send 1..16 straight through the gamma multiplier: it clips most
    // of the lightmap early. Keep the two original engine endpoints exact.
    @Redirect(method="updateLightMap(F)V", at=@At(value="FIELD",
        target="Lnet/minecraft/client/options/GameOptions;gamma:F"), require=1, allow=1)
    private float gore1710$gamma(GameOptions options) {
        if (!Mod.BRIGHT.enabled) return options.gamma;
        int level = Mod.BRIGHT.get(0);
        // In between, RGB already contains the requested blend. Gamma zero
        // keeps the engine's final 0.96 scale, 0.03 bias, clamp and packing.
        return level > 1 && level < 16 && options.gamma < 16.0f ? 0.0f : Math.max(options.gamma, level);
    }

    // The three pre-gamma channels at the sole options read, after weather,
    // boss tint, night vision and vanilla's upper clamp. Never touch options.
    @ModifyVariable(method="updateLightMap(F)V", at=@At(value="FIELD",
        target="Lnet/minecraft/client/Minecraft;options:Lnet/minecraft/client/options/GameOptions;"),
        index=13, require=1, allow=1)
    private float gore$brightRed(float value) { return gore$brightChannel(value); }
    @ModifyVariable(method="updateLightMap(F)V", at=@At(value="FIELD",
        target="Lnet/minecraft/client/Minecraft;options:Lnet/minecraft/client/options/GameOptions;"),
        index=14, require=1, allow=1)
    private float gore$brightGreen(float value) { return gore$brightChannel(value); }
    @ModifyVariable(method="updateLightMap(F)V", at=@At(value="FIELD",
        target="Lnet/minecraft/client/Minecraft;options:Lnet/minecraft/client/options/GameOptions;"),
        index=15, require=1, allow=1)
    private float gore$brightBlue(float value) { return gore$brightChannel(value); }

    @Unique
    private float gore$brightChannel(float value) {
        if (!Mod.BRIGHT.enabled) return value;
        int level = Mod.BRIGHT.get(0);
        if (level <= 1 || level >= 16 || !(minecraft.options.gamma < 16.0f)) return value;
        float inverse = 1.0f - value;
        float bright = 1.0f - inverse * inverse * inverse * inverse;
        // Interpolate the *visible* endpoints, not the unbounded gamma.
        // Headroom is slightly above 1 because vanilla scales before clipping.
        float ceiling = (1.0f - 0.03f) / 0.96f;
        float floor = Math.max(1.0f, minecraft.options.gamma);
        float low = Math.min(ceiling, value * (1.0f - floor) + bright * floor);
        float high = Math.min(ceiling, value * (1.0f - 16.0f) + bright * 16.0f);
        return low + (high - low) * ((level - 1) / 15.0f);
    }

    @Inject(method="getFov(FZ)F",at=@At("RETURN"),cancellable=true)
    private void gore1710$zoom(float delta,boolean world,CallbackInfoReturnable<Float> cir) {
        if (!world || (!Mod.FOV.enabled && !StudioInput.zoom)) return;
        float result=cir.getReturnValue();
        if (Mod.ZOOM.enabled && StudioInput.zoom) result/=StudioInput.magnification();
        cir.setReturnValue(Math.max(1f,Math.min(165f,result)));
    }
    @Redirect(method="render(F)V",at=@At(value="FIELD",
        target="Lnet/minecraft/client/options/GameOptions;mouseSensitivity:F"),require=1,allow=1)
    private float gore1710$steady(GameOptions options) {
        if (!Mod.ZOOM.enabled || !StudioInput.zoom) return options.mouseSensitivity;
        // Vanilla cubes (0.6*sensitivity+0.2); adjust that multiplier, not saved settings.
        float gain=StudioInput.aimScale();
        if(gain==1f)return options.mouseSensitivity;
        return (float)(((options.mouseSensitivity*.6+.2)*Math.cbrt(gain)-.2)/.6);
    }
}
