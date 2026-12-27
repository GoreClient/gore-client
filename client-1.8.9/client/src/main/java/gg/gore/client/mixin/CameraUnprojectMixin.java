package gg.gore.client.mixin;

import gg.gore.client.performance.p05.CameraUnprojectCache;
import gg.gore.client.studio.StudioInput;
import gg.gore.client.studio.WaypointRenderer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.living.player.PlayerEntity;
import org.objectweb.asm.Opcodes;
import org.lwjgl.util.glu.GLU;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(Camera.class)
abstract class CameraUnprojectMixin {
    @Unique private static final boolean gore$p05CameraEnabled = Boolean.getBoolean("gore.performance.p05CameraUnproject")
            && !Boolean.getBoolean("gore.performance.p05CameraUnproject.forceOff");
    @Unique private static final CameraUnprojectCache gore$p05CameraCache = gore$p05CameraEnabled
            ? new CameraUnprojectCache() : null;

    // Camera.setup derives the particle billboard basis from the view angles.
    @Redirect(method = "setup(Lnet/minecraft/entity/living/player/PlayerEntity;Z)V", at = @At(value = "FIELD",
            target = "Lnet/minecraft/entity/living/player/PlayerEntity;yaw:F", opcode = Opcodes.GETFIELD))
    private static float gore$freelookYaw(PlayerEntity view) {
        return StudioInput.cameraYaw(view, view.yaw);
    }

    @Redirect(method = "setup(Lnet/minecraft/entity/living/player/PlayerEntity;Z)V", at = @At(value = "FIELD",
            target = "Lnet/minecraft/entity/living/player/PlayerEntity;pitch:F", opcode = Opcodes.GETFIELD))
    private static float gore$freelookPitch(PlayerEntity view) {
        return StudioInput.cameraPitch(view, view.pitch);
    }

    @Redirect(method = "setup", at = @At(value = "INVOKE", target =
            "Lorg/lwjgl/util/glu/GLU;gluUnProject(FFFLjava/nio/FloatBuffer;Ljava/nio/FloatBuffer;Ljava/nio/IntBuffer;Ljava/nio/FloatBuffer;)Z",
            remap = false))
    private static boolean gore$p05Unproject(float x, float y, float z, FloatBuffer model,
            FloatBuffer projection, IntBuffer viewport, FloatBuffer output) {
        WaypointRenderer.capture(model, projection);
        return gore$p05CameraCache == null ? GLU.gluUnProject(x, y, z, model, projection, viewport, output)
                : gore$p05CameraCache.unproject(x, y, z, model, projection, viewport, output);
    }
}
