package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioInput;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Velox searches for visible chunks again only when this camera state changes. It read the player's
 * rotation, which freelook holds still, so chunks behind the player never appeared.
 */
@Pseudo
@Mixin(targets = "org.taumc.celeritas.impl.render.terrain.CeleritasWorldRenderer", remap = false)
abstract class FreelookTerrainSearchMixin {
    @Redirect(method = "captureCameraState", remap = false, at = @At(value = "FIELD", remap = true,
            target = "Lnet/minecraft/entity/Entity;yaw:F", opcode = Opcodes.GETFIELD))
    private static float gore1710$freelookYaw(Entity view) {
        if (!StudioInput.isFreelookView(view)) return view.yaw;
        // Whole turns: the same direction, but opening, closing or flipping freelook always counts as a change.
        return StudioInput.cameraYaw(view, view.yaw) + 360 * Minecraft.getInstance().options.perspective;
    }

    @Redirect(method = "captureCameraState", remap = false, at = @At(value = "FIELD", remap = true,
            target = "Lnet/minecraft/entity/Entity;pitch:F", opcode = Opcodes.GETFIELD))
    private static float gore1710$freelookPitch(Entity view) {
        return StudioInput.cameraPitch(view, view.pitch);
    }
}
