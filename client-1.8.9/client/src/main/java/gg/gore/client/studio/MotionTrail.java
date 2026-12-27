package gg.gore.client.studio;

import java.nio.ByteBuffer;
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
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;

/** OpenGL screen-space motion blur. History never includes the HUD. */
public final class MotionTrail {
    private static final int CLASSIC = 0, CAMERA_AWARE = 1, FRAME_PAIR = 2;
    private static final MotionHistory HISTORY = new MotionHistory();
    private static final IntConsumer DELETE = GL11::glDeleteTextures;
    private static final Supplier<Object> CONTEXT_TOKEN = contextToken();
    private static final WorldColor COLOR = new WorldColor();
    private static int mode, perspective;
    private static long previous;
    private static boolean zoom, freelook;
    private static double x, y, z;
    private static float yaw, pitch;

    // Called at the actual GameRenderer entry, including the title/menu path
    // when the world-only callback below never runs.
    public static void onRenderBegin(Minecraft game) {
        if (game.world == null) suspend();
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
        if (!HISTORY.onOwner() || previous == 0 && !HISTORY.hasTextures() && !COLOR.active()) return;
        previous = 0;
        Object current = null;
        if (Display.isCreated()) {
            try { if (gg.gore.client.boot.CurrentContext.check() == null) current = CONTEXT_TOKEN.get(); }
            catch (RuntimeException notCurrent) { /* Never delete without a proven context. */ }
        }
        HISTORY.idle(current, DELETE);
        COLOR.release(current);
    }

    /** Whether motion blur or world colour will read this frame before the HUD. */
    public static boolean readsWorld() { return StudioConfig.Mod.BLUR.enabled || WorldColor.enabled(); }

    public static void apply(Minecraft game) {
        // Colours stay with an inventory, the chat or a menu open, or they would jump. Blur has nothing to do there.
        boolean blur = StudioConfig.Mod.BLUR.enabled && game.screen == null;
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
        int type = blur ? StudioConfig.Mod.BLUR.get(1) : -1;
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
            if (HISTORY.resetSize(game.width, game.height, generation, DELETE)) {
                HISTORY.front = newTexture();
                previous = 0;
                if (HISTORY.front == 0) return;
                valid = false;
            }
            if (type == FRAME_PAIR) {
                if (HISTORY.back == 0) {
                    HISTORY.back = newTexture();
                    previous = 0;
                    if (HISTORY.back == 0) return;
                    valid = false;
                }
                // Capture raw color, before drawing any previous frame. Never feed a blend back.
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, HISTORY.back);
                copyFrame();
                if (valid) drawHistory(weight(type, dt, distance, yawChange + pitchChange));
                int next = HISTORY.front;
                HISTORY.front = HISTORY.back;
                HISTORY.back = next;
            } else {
                HISTORY.dropBack(generation, DELETE);
                if (blur && valid) {
                    float alpha = weight(type, dt, distance, yawChange + pitchChange);
                    if (alpha > 0) drawHistory(alpha);
                }
                // Classic and Camera-aware intentionally carry forward the blended output.
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, HISTORY.front);
                copyFrame();
            }
            if (color) {
                // Keep ungraded history for the next frame. In frame-pair mode the
                // retired back texture can hold the current composited result.
                int source = type == FRAME_PAIR ? HISTORY.back : HISTORY.front;
                if (type == FRAME_PAIR) {
                    GL11.glBindTexture(GL11.GL_TEXTURE_2D, source);
                    copyFrame();
                }
                if (COLOR.begin(generation, StudioConfig.Mod.WORLD_COLOR.get(0) / 100f)) {
                    try { drawTexture(source, 1f); }
                    finally { GL20.glUseProgram(0); }
                }
            } else COLOR.release(generation);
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

    private static float weight(int type, double dt, double distance, double turn) {
        double decay = Math.min(.995, Math.exp(-dt / StudioConfig.Mod.BLUR.get(0)));
        if (type == CLASSIC) return (float) decay;
        if (type == FRAME_PAIR) return (float) (.5 * decay);
        // Rate-based so camera gating does not get weaker merely because FPS increased.
        double motion = Math.min(1.0, Math.max(distance * 1000 / (dt * 9), turn * 1000 / (dt * 160)));
        return (float) (decay * motion * motion * (3 - 2 * motion));
    }

    private static int newTexture() {
        int id = GL11.glGenTextures();
        if (id == 0) return 0;
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, id);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, HISTORY.width, HISTORY.height, 0,
            GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        return id;
    }

    private static void copyFrame() {
        GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, HISTORY.width, HISTORY.height);
    }

    private static void drawHistory(float alpha) {
        drawTexture(HISTORY.front, alpha);
    }

    private static void drawTexture(int texture, float alpha) {
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glDisable(GL11.GL_ALPHA_TEST); GL11.glDisable(GL11.GL_DEPTH_TEST); GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_FOG); GL11.glDisable(GL11.GL_CULL_FACE); GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND); GL11.glDepthMask(false);
        GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ZERO, GL11.GL_ONE);
        GL11.glMatrixMode(GL11.GL_PROJECTION); GL11.glPushMatrix(); GL11.glLoadIdentity();
        GL11.glMatrixMode(GL11.GL_MODELVIEW); GL11.glPushMatrix(); GL11.glLoadIdentity();
        GL11.glColor4f(1, 1, 1, alpha);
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
