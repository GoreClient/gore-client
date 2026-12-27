package gg.gore.client.performance;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.entity.Entity;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.GL11;

/** Readback for the local diagnostic runs. Keep screenshot captures out of timing results. */
public final class TrialFrames {
    private static final String DIRECTORY = System.getProperty("gore.trial.shots");
    private static final int[] MODES = {0, 16, 0, 8, 0, 32, 0, 27, 0, 4};
    private static final int FIRST = 10100;
    private static final int INTERVAL = Math.max(24, Integer.getInteger("gore.trial.shotInterval", 96));
    private static final boolean TURN = Boolean.getBoolean("gore.trial.turn") &&
        "bench".equals(System.getProperty("gore.benchmark.world"));
    private static final boolean REBUILD = Boolean.getBoolean("gore.trial.rebuild") &&
        "bench".equals(System.getProperty("gore.benchmark.world"));
    private static final float[] YAW = {0, 45, 90, 135, 210, 270, 315, 0};
    private static final float[] PITCH = {-60, -15, 5, 40, 70, 15, -25, 25};
    private static final int CHECK_PERIOD = INTERVAL * MODES.length;
    private static int previousMode;
    private static ByteBuffer pixels;

    private TrialFrames() {}

    public static void render(Minecraft game, GameRenderer renderer, float delta, long time) {
        Entity camera = TURN ? game.getCamera() : null;
        if (camera == null || game.world == null || game.screen != null || PipelineTrial.frame < FIRST) {
            renderer.render(delta, time);
            return;
        }
        if (REBUILD && (PipelineTrial.frame - FIRST) % CHECK_PERIOD == 36) {
            game.worldRenderer.notifyBlockChanged(new net.minecraft.util.math.BlockPos(camera.x, camera.y - 1, camera.z));
        }
        int view = (PipelineTrial.frame - FIRST) / CHECK_PERIOD % YAW.length;
        float yaw = camera.yaw, previousYaw = camera.lastYaw;
        float pitch = camera.pitch, previousPitch = camera.lastPitch;
        camera.yaw = camera.lastYaw = YAW[view];
        camera.pitch = camera.lastPitch = PITCH[view];
        try {
            renderer.render(delta, time);
        } finally {
            camera.yaw = yaw; camera.lastYaw = previousYaw;
            camera.pitch = pitch; camera.lastPitch = previousPitch;
        }
    }

    static void frameStart() {
        if (DIRECTORY == null) return;
        int elapsed = PipelineTrial.frame - FIRST;
        int duration = CHECK_PERIOD * (TURN ? YAW.length : 1);
        if (elapsed >= 0 && elapsed < duration) {
            if (elapsed == 0) previousMode = PipelineTrial.mode;
            PipelineTrial.mode = MODES[elapsed % CHECK_PERIOD / INTERVAL];
        } else if (elapsed == duration) {
            PipelineTrial.mode = previousMode;
        }
    }

    static void beforePresent() {
        if (DIRECTORY == null) return;
        int offset = PipelineTrial.frame - FIRST;
        if (offset < 0 || offset >= CHECK_PERIOD * (TURN ? YAW.length : 1) || offset % INTERVAL != INTERVAL - 1) return;
        int width = Display.getWidth(), height = Display.getHeight();
        if (pixels == null || pixels.capacity() != width * height * 4) {
            pixels = BufferUtils.createByteBuffer(width * height * 4);
        }
        GL11.glReadPixels(0, 0, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int p = ((height - y - 1) * width + x) * 4;
                row[x] = (pixels.get(p) & 255) << 16 | (pixels.get(p + 1) & 255) << 8 | pixels.get(p + 2) & 255;
            }
            image.setRGB(0, y, width, 1, row, 0, width);
        }
        File path = new File(DIRECTORY, "screen-" + offset / INTERVAL + "-mode-" + PipelineTrial.mode + ".png");
        try {
            if (!ImageIO.write(image, "png", path)) throw new IOException("No PNG writer");
        } catch (IOException e) {
            throw new IllegalStateException("Couldn't save diagnostic screenshot", e);
        }
    }
}
