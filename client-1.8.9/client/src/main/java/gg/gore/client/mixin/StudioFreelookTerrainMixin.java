package gg.gore.client.mixin;

import gg.gore.client.studio.StudioInput;
import net.minecraft.client.render.world.WorldRenderer;
import net.minecraft.entity.Entity;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Terrain visibility cache and traversal follow the camera, not the avatar. */
@Mixin(WorldRenderer.class)
abstract class StudioFreelookTerrainMixin {
    @Redirect(method = {
            "setupRender(Lnet/minecraft/entity/Entity;DLnet/minecraft/client/render/Culler;IZ)V",
            "getLookVector(Lnet/minecraft/entity/Entity;D)Lorg/lwjgl/util/vector/Vector3f;"}, at = @At(value = "FIELD",
            target = "Lnet/minecraft/entity/Entity;yaw:F", opcode = Opcodes.GETFIELD))
    private float gore$freelookYaw(Entity view) {
        return StudioInput.cameraYaw(view, view.yaw);
    }

    @Redirect(method = {
            "setupRender(Lnet/minecraft/entity/Entity;DLnet/minecraft/client/render/Culler;IZ)V",
            "getLookVector(Lnet/minecraft/entity/Entity;D)Lorg/lwjgl/util/vector/Vector3f;"}, at = @At(value = "FIELD",
            target = "Lnet/minecraft/entity/Entity;pitch:F", opcode = Opcodes.GETFIELD))
    private float gore$freelookPitch(Entity view) {
        return StudioInput.cameraPitch(view, view.pitch);
    }

    @Redirect(method = "getLookVector(Lnet/minecraft/entity/Entity;D)Lorg/lwjgl/util/vector/Vector3f;", at = @At(value = "FIELD",
            target = "Lnet/minecraft/entity/Entity;lastYaw:F", opcode = Opcodes.GETFIELD))
    private float gore$freelookLastYaw(Entity view) {
        return StudioInput.cameraYaw(view, view.lastYaw);
    }

    @Redirect(method = "getLookVector(Lnet/minecraft/entity/Entity;D)Lorg/lwjgl/util/vector/Vector3f;", at = @At(value = "FIELD",
            target = "Lnet/minecraft/entity/Entity;lastPitch:F", opcode = Opcodes.GETFIELD))
    private float gore$freelookLastPitch(Entity view) {
        return StudioInput.cameraPitch(view, view.lastPitch);
    }
}
