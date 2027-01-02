package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.clips.Light;
import dev.goreclient.port1710.clips.Project;
import dev.goreclient.port1710.clips.Replay;
import net.minecraft.client.render.GameRenderer;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The camera of a clip: field of view, tilt, and the hand that can be left out. */
@Mixin(value = GameRenderer.class, priority = 1500)
abstract class ClipViewMixin implements Light {
    @Shadow private boolean lightMapDirty;
    @Shadow private float fogBrightness;
    @Shadow private float lastFogBrightness;
    @Override public void gore$light() {
        net.minecraft.client.Minecraft game = net.minecraft.client.Minecraft.getInstance();
        net.minecraft.world.World world = game.world;
        net.minecraft.entity.Entity eye = game.camera;
        if (world == null || eye == null) return;
        world.initAmbientDarkness();
        lightMapDirty = true;
        float far = game.options.viewDistance / 16F;
        fogBrightness = lastFogBrightness = world.getBrightness(net.minecraft.util.math.MathHelper.floor(eye.x), net.minecraft.util.math.MathHelper.floor(eye.y), net.minecraft.util.math.MathHelper.floor(eye.z)) * (1 - far) + far;
    }
    @Inject(method = "getFov(FZ)F", at = @At("RETURN"), cancellable = true, require = 1)
    private void gore$clipFov(float delta, boolean world, CallbackInfoReturnable<Float> ci) {
        if (Replay.active()) ci.setReturnValue(Replay.fov(ci.getReturnValue(), world));
    }
    @Inject(method = "transformCamera(F)V", at = @At("HEAD"), require = 1)
    private void gore$clipTilt(float delta, CallbackInfo ci) {
        float roll = Replay.roll();
        if (roll != 0) GL11.glRotatef(roll, 0, 0, 1);
    }
    @Inject(method = "renderItemInHand(FI)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void gore$clipHand(float delta, int pass, CallbackInfo ci) {
        Replay.lines();
        if (Replay.hides(Project.HAND)) ci.cancel();
    }
}
