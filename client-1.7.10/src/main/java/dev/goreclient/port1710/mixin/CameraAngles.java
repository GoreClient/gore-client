package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioInput;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Mouse;
import dev.goreclient.port1710.studio.PortRawMouse;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

/** Replace only the view angles read for rendering. No writes to the actor's pose. */
@Mixin(GameRenderer.class)
abstract class CameraAngles {
    @Inject(method="render(F)V",at=@At("HEAD"),require=1,allow=1)
    private void gore1710$focus(float tickDelta,CallbackInfo ci) {
        PortRawMouse.observe(Minecraft.getInstance());
    }

    @Redirect(method="render(F)V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/Mouse;tick()V"),require=1,allow=1)
    private void gore1710$relative(Mouse mouse) {
        mouse.tick();
        PortRawMouse.afterVanilla(mouse,Minecraft.getInstance());
    }

    @Redirect(method="render(F)V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/entity/living/player/LocalClientPlayerEntity;updateLocalPlayerCamera(FF)V"),
        require=2,allow=2)
    private void gore1710$input(LocalClientPlayerEntity actor,float dx,float dy) {
        if (!StudioInput.look(Minecraft.getInstance(),actor,dx,dy)) actor.updateLocalPlayerCamera(dx,dy);
    }

    @Redirect(method="render(F)V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/render/GameRenderer;renderWorld(FJ)V"),require=2,allow=2)
    private void gore1710$view(GameRenderer renderer,float delta,long deadline) {
        StudioInput.renderWorld(renderer,Minecraft.getInstance(),delta,deadline);
    }

    // Lowers the drawn view only. The hand, the player and what the server sees keep their height.
    @ModifyVariable(method="transformCamera(F)V",at=@At(value="STORE",ordinal=0),index=3,require=1,allow=1)
    private float gore$sneakEase(float offset,float delta) {
        return offset+dev.goreclient.port1710.studio.SneakEase.extra(Minecraft.getInstance().camera,delta);
    }

    @Redirect(method="transformCamera(F)V",
        at=@At(value="FIELD",target="Lnet/minecraft/entity/living/LivingEntity;yaw:F"),
        require=5,allow=5)
    private float gore1710$CameraAnglesyaw(LivingEntity view) {
        return StudioInput.cameraYaw(view,view.yaw);
    }

    @Redirect(method="transformCamera(F)V",
        at=@At(value="FIELD",target="Lnet/minecraft/entity/living/LivingEntity;lastYaw:F"),
        require=4,allow=4)
    private float gore1710$CameraAngleslastYaw(LivingEntity view) {
        return StudioInput.cameraYaw(view,view.lastYaw);
    }

    @Redirect(method="transformCamera(F)V",
        at=@At(value="FIELD",target="Lnet/minecraft/entity/living/LivingEntity;pitch:F"),
        require=5,allow=5)
    private float gore1710$CameraAnglespitch(LivingEntity view) {
        return StudioInput.cameraPitch(view,view.pitch);
    }

    @Redirect(method="transformCamera(F)V",
        at=@At(value="FIELD",target="Lnet/minecraft/entity/living/LivingEntity;lastPitch:F"),
        require=4,allow=4)
    private float gore1710$CameraAngleslastPitch(LivingEntity view) {
        return StudioInput.cameraPitch(view,view.lastPitch);
    }
}
