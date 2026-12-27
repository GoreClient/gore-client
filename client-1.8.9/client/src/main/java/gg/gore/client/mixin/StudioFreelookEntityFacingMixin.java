package gg.gore.client.mixin;

import gg.gore.client.studio.StudioInput;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.entity.Entity;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Billboard preparation only; actor and held-item transforms remain vanilla. */
@Mixin(EntityRenderDispatcher.class)
abstract class StudioFreelookEntityFacingMixin {
    @Redirect(method = "prepare(Lnet/minecraft/world/World;Lnet/minecraft/client/render/TextRenderer;Lnet/minecraft/entity/Entity;Lnet/minecraft/entity/Entity;Lnet/minecraft/client/options/GameOptions;F)V", at = @At(value = "FIELD",
            target = "Lnet/minecraft/entity/Entity;yaw:F", opcode = Opcodes.GETFIELD))
    private float gore$freelookYaw(Entity view) {
        return StudioInput.cameraYaw(view, view.yaw);
    }

    @Redirect(method = "prepare(Lnet/minecraft/world/World;Lnet/minecraft/client/render/TextRenderer;Lnet/minecraft/entity/Entity;Lnet/minecraft/entity/Entity;Lnet/minecraft/client/options/GameOptions;F)V", at = @At(value = "FIELD",
            target = "Lnet/minecraft/entity/Entity;lastYaw:F", opcode = Opcodes.GETFIELD))
    private float gore$freelookLastYaw(Entity view) {
        return StudioInput.cameraYaw(view, view.lastYaw);
    }

    @Redirect(method = "prepare(Lnet/minecraft/world/World;Lnet/minecraft/client/render/TextRenderer;Lnet/minecraft/entity/Entity;Lnet/minecraft/entity/Entity;Lnet/minecraft/client/options/GameOptions;F)V", at = @At(value = "FIELD",
            target = "Lnet/minecraft/entity/Entity;pitch:F", opcode = Opcodes.GETFIELD))
    private float gore$freelookPitch(Entity view) {
        return StudioInput.cameraPitch(view, view.pitch);
    }

    @Redirect(method = "prepare(Lnet/minecraft/world/World;Lnet/minecraft/client/render/TextRenderer;Lnet/minecraft/entity/Entity;Lnet/minecraft/entity/Entity;Lnet/minecraft/client/options/GameOptions;F)V", at = @At(value = "FIELD",
            target = "Lnet/minecraft/entity/Entity;lastPitch:F", opcode = Opcodes.GETFIELD))
    private float gore$freelookLastPitch(Entity view) {
        return StudioInput.cameraPitch(view, view.lastPitch);
    }
}
