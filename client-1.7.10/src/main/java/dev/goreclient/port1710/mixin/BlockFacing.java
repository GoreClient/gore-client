package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioInput;
import net.minecraft.client.render.block.entity.BlockEntityRenderDispatcher;
import net.minecraft.entity.living.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

/** Replace only the view angles read for rendering. No writes to the actor's pose. */
@Mixin(BlockEntityRenderDispatcher.class)
abstract class BlockFacing {

    @Redirect(method="prepare(Lnet/minecraft/world/World;Lnet/minecraft/client/render/texture/TextureManager;Lnet/minecraft/client/render/TextRenderer;Lnet/minecraft/entity/living/LivingEntity;F)V",
        at=@At(value="FIELD",target="Lnet/minecraft/entity/living/LivingEntity;yaw:F"),
        require=1,allow=1)
    private float gore1710$BlockFacingyaw(LivingEntity view) {
        return StudioInput.cameraYaw(view,view.yaw);
    }

    @Redirect(method="prepare(Lnet/minecraft/world/World;Lnet/minecraft/client/render/texture/TextureManager;Lnet/minecraft/client/render/TextRenderer;Lnet/minecraft/entity/living/LivingEntity;F)V",
        at=@At(value="FIELD",target="Lnet/minecraft/entity/living/LivingEntity;lastYaw:F"),
        require=2,allow=2)
    private float gore1710$BlockFacinglastYaw(LivingEntity view) {
        return StudioInput.cameraYaw(view,view.lastYaw);
    }

    @Redirect(method="prepare(Lnet/minecraft/world/World;Lnet/minecraft/client/render/texture/TextureManager;Lnet/minecraft/client/render/TextRenderer;Lnet/minecraft/entity/living/LivingEntity;F)V",
        at=@At(value="FIELD",target="Lnet/minecraft/entity/living/LivingEntity;pitch:F"),
        require=1,allow=1)
    private float gore1710$BlockFacingpitch(LivingEntity view) {
        return StudioInput.cameraPitch(view,view.pitch);
    }

    @Redirect(method="prepare(Lnet/minecraft/world/World;Lnet/minecraft/client/render/texture/TextureManager;Lnet/minecraft/client/render/TextRenderer;Lnet/minecraft/entity/living/LivingEntity;F)V",
        at=@At(value="FIELD",target="Lnet/minecraft/entity/living/LivingEntity;lastPitch:F"),
        require=2,allow=2)
    private float gore1710$BlockFacinglastPitch(LivingEntity view) {
        return StudioInput.cameraPitch(view,view.lastPitch);
    }
}
