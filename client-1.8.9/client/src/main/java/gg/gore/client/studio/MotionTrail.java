package gg.gore.client.studio;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.GLContext;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/** OpenGL screen-space motion blur. History never includes the HUD. */
public final class MotionTrail {
    private static final int TRAIL = 0, CAMERA = 1; // 2 is both
    private static final MotionHistory HISTORY = new MotionHistory();
    private static final IntConsumer DELETE = GL11::glDeleteTextures;
    private static final Supplier<Object> CONTEXT_TOKEN = contextToken();
    private static final WorldColor COLOR = new WorldColor();
    private static final BlurPass BLEND = new BlurPass(BlurPass.TRAIL, "now", "old", "keep"), TURN = new BlurPass(BlurPass.CAMERA, "now", "lens", "turn");
    private static final CameraTurn CAMERA_TURN = new CameraTurn();
    private static final float[] ANGLES = new float[2];
    private static final java.nio.IntBuffer VIEW = org.lwjgl.BufferUtils.createIntBuffer(16);
    private static final java.nio.FloatBuffer LENS = org.lwjgl.BufferUtils.createFloatBuffer(16);
    private static Object turnWorld, turnCamera;
    private static int mode, perspective;
    private static long previous;
    private static boolean zoom, freelook;
    private static double x, y, z;
    private static float yaw, pitch;

    // Called at the actual GameRenderer entry, including the title/menu path
    // when the world-only callback below never runs.
    public static void onRenderBegin(Minecraft game) {
        if (game.world == null) { suspend(); stopTurn(); }
    }
    /** Borrow the same native generation token used by blur. A menu callback
     * must verify a current Display; the terrain pass already has one. */
    public static Object terrainGeneration(boolean menuOrDetach) {
        if (menuOrDetach) {
            // Display.isCurrent is always false under Pylon, which switched the sign lists off after one world change.
            if (gg.gore.client.boot.CurrentContext.check() != null) return null;
        }
        return CONTEXT_TOKEN.get();
    }

    private static void suspend() {
        if (!HISTORY.onOwner() || previous == 0 && !HISTORY.hasTextures() && !COLOR.active() && !BLEND.active()) return;
        previous = 0;
        Object current = null;
        if (Display.isCreated()) {
            try { if (gg.gore.client.boot.CurrentContext.check() == null) current = CONTEXT_TOKEN.get(); }
            catch (RuntimeException notCurrent) { /* Never delete without a proven context. */ }
        }
        HISTORY.idle(current, DELETE);
        COLOR.release(current);
        BLEND.release(current);
    }

    /** Whether motion blur or world colour will read this frame before the HUD. */
    public static boolean readsWorld() { return StudioConfig.Mod.BLUR.enabled || WorldColor.enabled(); }

    public static void apply(Minecraft game) {
        // Colours stay with an inventory, the chat or a menu open, or they would jump. Blur has nothing to do there.
        boolean blur = StudioConfig.Mod.BLUR.enabled && StudioConfig.Mod.BLUR.get(1) != CAMERA && game.screen == null;
        boolean color = WorldColor.enabled();
        if ((!blur && !color) || game.options.anaglyph || game.world == null) {
            suspend();
            return;
        }
        Entity camera = game.getCamera();
        if (camera == null || game.width <= 0 || game.height <= 0) {
            if (HISTORY.onOwner()) previous = 0;
            return;
        }
        // This path is already inside renderWorld on the current graphics thread.
        // Use the real context token (the Pylon compatibility GLContext wrapper may outlive a context).
        Object generation = CONTEXT_TOKEN.get();
        if (!HISTORY.claim(generation) || GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM) != 0) {
            if (HISTORY.onOwner()) previous = 0;
            return;
        }
        int type = blur ? TRAIL : -1;
        // Through StudioInput's render scope these values follow the rendered freelook camera,
        // never the local player's separately retained movement/interaction direction.
        float cameraYaw = StudioInput.cameraYaw(camera, camera.yaw);
        float cameraPitch = StudioInput.cameraPitch(camera, camera.pitch);
        boolean cameraFreelook = StudioInput.isFreelookView(camera);
        if (!Float.isFinite(cameraYaw) || !Float.isFinite(cameraPitch)) {
            previous = 0;
            return;
        }
        long now = System.nanoTime();
        double dt = (now - previous) / 1e6;
        double distance = Math.abs(x - camera.x) + Math.abs(y - camera.y) + Math.abs(z - camera.z);
        double yawChange = Math.abs(((cameraYaw - yaw) % 360.0 + 540.0) % 360.0 - 180.0);
        double pitchChange = Math.abs(cameraPitch - pitch);
        boolean valid = previous != 0 && HISTORY.matches(game.world, camera)
            && HISTORY.width == game.width && HISTORY.height == game.height && type == mode && perspective == game.options.perspective
            && zoom == StudioInput.zoom && freelook == cameraFreelook && dt > 0 && dt < 120
            && distance < 10 && yawChange < 65 && pitchChange < 60;

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_TEXTURE_BIT
            | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_TRANSFORM_BIT | GL11.GL_CURRENT_BIT);
        try {
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            if (blur) {
                if (HISTORY.back == 0) HISTORY.idleSize();
                if (HISTORY.resetSize(game.width, game.height, generation, DELETE)) {
                    HISTORY.front = GL11.glGenTextures();
                    HISTORY.back = GL11.glGenTextures();
                    if (HISTORY.front == 0 || HISTORY.back == 0) { previous = 0; return; }
                    BlurPass.picture(HISTORY.front, GL30.GL_RGBA16F, GL11.GL_FLOAT, GL11.GL_NEAREST, game.width, game.height);
                    BlurPass.picture(HISTORY.back, GL30.GL_RGBA16F, GL11.GL_FLOAT, GL11.GL_NEAREST, game.width, game.height);
                    valid = false;
                }
                if (!BLEND.begin(generation, 0, 0, game.width, game.height)) { previous = 0; return; }
                int before = BLEND.into(HISTORY.back);
                if (before < 0) { previous = 0; return; }
                try {
                    GL20.glUniform1i(BLEND.at[0], 0);
                    GL20.glUniform1i(BLEND.at[1], 1);
                    GL20.glUniform1f(BLEND.at[2], valid ? (float) Math.exp(-dt / StudioConfig.Mod.BLUR.get(0)) : 0);
                    BlurPass.second(HISTORY.front);
                    GL11.glDisable(GL11.GL_SCISSOR_TEST);
                    GL11.glColorMask(true, true, true, true);
                    quad(false);
                } finally {
                    GL20.glUseProgram(0);
                    BlurPass.screen(before);
                }
                int next = HISTORY.front;
                HISTORY.front = HISTORY.back;
                HISTORY.back = next;
            } else {
                BLEND.release(generation);
                HISTORY.dropBack(generation, DELETE);
                if (HISTORY.resetSize(game.width, game.height, generation, DELETE) || type != mode) {
                    if (HISTORY.front == 0) HISTORY.front = GL11.glGenTextures();
                    if (HISTORY.front == 0) { previous = 0; return; }
                    BlurPass.picture(HISTORY.front, GL11.GL_RGBA8, GL11.GL_UNSIGNED_BYTE, GL11.GL_NEAREST, game.width, game.height);
                }
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, HISTORY.front);
                GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, HISTORY.width, HISTORY.height);
            }
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, HISTORY.front);
            if (color) {
                if (COLOR.begin(generation, StudioConfig.Mod.WORLD_COLOR.get(0) / 100f)) {
                    try { quad(true); }
                    finally { GL20.glUseProgram(0); }
                } else if (blur) quad(true);
            } else {
                COLOR.release(generation);
                quad(true);
            }
        } finally {
            GL11.glPopAttrib();
        }
        previous = now;
        HISTORY.remember(game.world, camera);
        mode = type;
        perspective = game.options.perspective;
        zoom = StudioInput.zoom;
        freelook = cameraFreelook;
        x = camera.x; y = camera.y; z = camera.z;
        yaw = cameraYaw; pitch = cameraPitch;
    }

    private static void stopTurn() {
        CAMERA_TURN.forget();
        turnWorld = turnCamera = null;
        if (TURN.active() && gg.gore.client.boot.CurrentContext.check() == null) TURN.release(CONTEXT_TOKEN.get());
    }

    /** Before the hand is drawn, so that it stays sharp. */
    public static void turn(Minecraft game) {
        Entity camera = game.getCamera();
        if (!StudioConfig.Mod.BLUR.enabled || StudioConfig.Mod.BLUR.get(1) == TRAIL || game.world == null || camera == null || game.options.anaglyph) {
            if (turnWorld != null) stopTurn();
            return;
        }
        if (turnWorld != game.world || turnCamera != camera) { turnWorld = game.world; turnCamera = camera; CAMERA_TURN.forget(); }
        if (game.screen != null) { CAMERA_TURN.forget(); return; }
        float pitch = StudioInput.cameraPitch(camera, camera.pitch);
        if (!CAMERA_TURN.see(StudioInput.cameraYaw(camera, camera.yaw), pitch, System.nanoTime(), StudioConfig.Mod.BLUR.get(0) * .5F, ANGLES)) return;
        if (GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM) != 0) return;
        Object generation = CONTEXT_TOKEN.get();
        if (generation == null) return;
        VIEW.clear(); LENS.clear();
        GL11.glGetInteger(GL11.GL_VIEWPORT, VIEW);
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, LENS);
        int w = VIEW.get(2), h = VIEW.get(3);
        float wide = LENS.get(0), high = LENS.get(5);
        if (w <= 0 || h <= 0 || !(Math.abs(wide) > .01F) || !(Math.abs(high) > .01F)) return;
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_TEXTURE_BIT
            | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_TRANSFORM_BIT | GL11.GL_CURRENT_BIT);
        try {
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            if (!TURN.begin(generation, VIEW.get(0), VIEW.get(1), w, h)) return;
            try {
                double right = Math.toRadians(ANGLES[0]), down = Math.toRadians(ANGLES[1]), tilt = Math.toRadians(pitch);
                if (game.options.perspective == 2) tilt = -tilt;
                GL20.glUniform1i(TURN.at[0], 0);
                GL20.glUniform2f(TURN.at[1], 1 / Math.abs(wide), 1 / Math.abs(high));
                GL20.glUniform3f(TURN.at[2], (float) (game.options.perspective == 2 ? -down : down), (float) (right * Math.cos(tilt)), (float) (right * Math.sin(tilt)));
                quad(true);
            } finally { GL20.glUseProgram(0); }
        } finally { GL11.glPopAttrib(); }
    }

    private static void quad(boolean keepAlpha) {
        GL11.glDisable(GL11.GL_ALPHA_TEST); GL11.glDisable(GL11.GL_DEPTH_TEST); GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_FOG); GL11.glDisable(GL11.GL_CULL_FACE); GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_BLEND); GL11.glDepthMask(false);
        if (keepAlpha) GL11.glColorMask(true, true, true, false);
        GL11.glMatrixMode(GL11.GL_PROJECTION); GL11.glPushMatrix(); GL11.glLoadIdentity();
        GL11.glMatrixMode(GL11.GL_MODELVIEW); GL11.glPushMatrix(); GL11.glLoadIdentity();
        GL11.glColor4f(1, 1, 1, 1);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glTexCoord2f(0, 0); GL11.glVertex2f(-1, -1);
        GL11.glTexCoord2f(1, 0); GL11.glVertex2f(1, -1);
        GL11.glTexCoord2f(1, 1); GL11.glVertex2f(1, 1);
        GL11.glTexCoord2f(0, 1); GL11.glVertex2f(-1, 1);
        GL11.glEnd();
        GL11.glPopMatrix(); GL11.glMatrixMode(GL11.GL_PROJECTION); GL11.glPopMatrix();
    }

    private static Supplier<Object> contextToken() {
        ClassLoader loader = MotionTrail.class.getClassLoader();
        try {
            Class<?> gl = Class.forName("org.lwjgl.opengl.GL", false, loader);
            Class<?> token = Class.forName("org.lwjgl.opengl.GLCapabilities", false, loader);
            MethodHandle get = MethodHandles.publicLookup().findStatic(gl, "getCapabilities", MethodType.methodType(token))
                .asType(MethodType.methodType(Object.class));
            return () -> readNativeToken(get);
        } catch (ClassNotFoundException notLwjgl3) {
            // The legacy provider does not supply GL; its own GLContext is the native context token.
            try {
                Class.forName("org.lwjgl.opengl.GL", false, loader);
                return () -> null; // Partial LWJGL3: never use a compatibility wrapper as the token.
            } catch (ClassNotFoundException legacy) {
                return () -> {
                    try { return GLContext.getCapabilities(); }
                    catch (RuntimeException notCurrent) { return null; }
                };
            } catch (LinkageError incompatible) { return () -> null; }
        } catch (ReflectiveOperationException | LinkageError incompatible) { return () -> null; }
    }

    private static Object readNativeToken(MethodHandle get) {
        try { return (Object) get.invokeExact(); }
        catch (RuntimeException | LinkageError notCurrent) { return null; }
        catch (Throwable unexpected) {
            if (unexpected instanceof Error) throw (Error) unexpected;
            throw new IllegalStateException("Context identity lookup failed", unexpected);
        }
    }

    private MotionTrail() {}
}
