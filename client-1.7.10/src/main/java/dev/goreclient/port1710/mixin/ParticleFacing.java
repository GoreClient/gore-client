package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioInput;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.living.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

/** Replace only the view angles read for rendering. No writes to the actor's pose. */
@Mixin(Camera.class)
abstract class ParticleFacing {

    @Redirect(method="setup(Lnet/minecraft/entity/living/player/PlayerEntity;Z)V",
        at=@At(value="FIELD",target="Lnet/minecraft/entity/living/player/PlayerEntity;yaw:F"),
        require=1,allow=1)
    private static float gore1710$ParticleFacingyaw(PlayerEntity view) {
        return StudioInput.cameraYaw(view,view.yaw);
    }

    @Redirect(method="setup(Lnet/minecraft/entity/living/player/PlayerEntity;Z)V",
        at=@At(value="FIELD",target="Lnet/minecraft/entity/living/player/PlayerEntity;pitch:F"),
        require=1,allow=1)
    private static float gore1710$ParticleFacingpitch(PlayerEntity view) {
        return StudioInput.cameraPitch(view,view.pitch);
    }
}
