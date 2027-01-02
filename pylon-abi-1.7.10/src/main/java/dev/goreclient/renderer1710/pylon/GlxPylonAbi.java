package dev.goreclient.renderer1710.pylon;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import net.minecraft.client.render.platform.GLX;
import org.lwjgl.opengl.ARBShaderObjects;
import org.lwjgl.opengl.GL20;
import org.lwjgl.system.MemoryStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(GLX.class)
public abstract class GlxPylonAbi {
    @Redirect(method = "shaderSource(ILjava/nio/ByteBuffer;)V", require = 1, allow = 1,
        at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/ARBShaderObjects;glShaderSourceARB(ILjava/nio/ByteBuffer;)V", remap = false))
    private static void gore1710_ARBShaderObjects_glShaderSourceARB_ByteBuffer(int id, ByteBuffer values) {
        // Explicit byte count, not Java text: preserve position/limit and
        // embedded NULs, just as the old direct ByteBuffer call did.
        if (!values.isDirect()) throw new IllegalArgumentException("Expected direct shader source");
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ARBShaderObjects.glShaderSourceARB(id, stack.pointers(values), stack.ints(values.remaining()));
        }
    }

    @Redirect(method = "uniform1(ILjava/nio/FloatBuffer;)V", require = 1, allow = 1,
        at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/ARBShaderObjects;glUniform1ARB(ILjava/nio/FloatBuffer;)V", remap = false))
    private static void gore1710_ARBShaderObjects_glUniform1ARB_FloatBuffer(int id, FloatBuffer values) {
        ARBShaderObjects.glUniform1fvARB(id, values);
    }

    @Redirect(method = "uniform2(ILjava/nio/FloatBuffer;)V", require = 1, allow = 1,
        at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/ARBShaderObjects;glUniform2ARB(ILjava/nio/FloatBuffer;)V", remap = false))
    private static void gore1710_ARBShaderObjects_glUniform2ARB_FloatBuffer(int id, FloatBuffer values) {
        ARBShaderObjects.glUniform2fvARB(id, values);
    }

    @Redirect(method = "uniform2(ILjava/nio/IntBuffer;)V", require = 1, allow = 1,
        at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/ARBShaderObjects;glUniform2ARB(ILjava/nio/IntBuffer;)V", remap = false))
    private static void gore1710_ARBShaderObjects_glUniform2ARB_IntBuffer(int id, IntBuffer values) {
        ARBShaderObjects.glUniform2ivARB(id, values);
    }

    @Redirect(method = "uniform3(ILjava/nio/FloatBuffer;)V", require = 1, allow = 1,
        at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/ARBShaderObjects;glUniform3ARB(ILjava/nio/FloatBuffer;)V", remap = false))
    private static void gore1710_ARBShaderObjects_glUniform3ARB_FloatBuffer(int id, FloatBuffer values) {
        ARBShaderObjects.glUniform3fvARB(id, values);
    }

    @Redirect(method = "uniform3(ILjava/nio/IntBuffer;)V", require = 1, allow = 1,
        at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/ARBShaderObjects;glUniform3ARB(ILjava/nio/IntBuffer;)V", remap = false))
    private static void gore1710_ARBShaderObjects_glUniform3ARB_IntBuffer(int id, IntBuffer values) {
        ARBShaderObjects.glUniform3ivARB(id, values);
    }

    @Redirect(method = "uniform4(ILjava/nio/FloatBuffer;)V", require = 1, allow = 1,
        at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/ARBShaderObjects;glUniform4ARB(ILjava/nio/FloatBuffer;)V", remap = false))
    private static void gore1710_ARBShaderObjects_glUniform4ARB_FloatBuffer(int id, FloatBuffer values) {
        ARBShaderObjects.glUniform4fvARB(id, values);
    }

    @Redirect(method = "uniform4(ILjava/nio/IntBuffer;)V", require = 1, allow = 1,
        at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/ARBShaderObjects;glUniform4ARB(ILjava/nio/IntBuffer;)V", remap = false))
    private static void gore1710_ARBShaderObjects_glUniform4ARB_IntBuffer(int id, IntBuffer values) {
        ARBShaderObjects.glUniform4ivARB(id, values);
    }

    @Redirect(method = "uniformMatrix2(IZLjava/nio/FloatBuffer;)V", require = 1, allow = 1,
        at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/ARBShaderObjects;glUniformMatrix2ARB(IZLjava/nio/FloatBuffer;)V", remap = false))
    private static void gore1710_ARBShaderObjects_glUniformMatrix2ARB_FloatBuffer(int id, boolean transpose, FloatBuffer values) {
        ARBShaderObjects.glUniformMatrix2fvARB(id, transpose, values);
    }

    @Redirect(method = "uniformMatrix3(IZLjava/nio/FloatBuffer;)V", require = 1, allow = 1,
        at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/ARBShaderObjects;glUniformMatrix3ARB(IZLjava/nio/FloatBuffer;)V", remap = false))
    private static void gore1710_ARBShaderObjects_glUniformMatrix3ARB_FloatBuffer(int id, boolean transpose, FloatBuffer values) {
        ARBShaderObjects.glUniformMatrix3fvARB(id, transpose, values);
    }

    @Redirect(method = "uniform2(ILjava/nio/IntBuffer;)V", require = 1, allow = 1,
        at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL20;glUniform2(ILjava/nio/IntBuffer;)V", remap = false))
    private static void gore1710_GL20_glUniform2_IntBuffer(int id, IntBuffer values) {
        GL20.glUniform2iv(id, values);
    }

}
