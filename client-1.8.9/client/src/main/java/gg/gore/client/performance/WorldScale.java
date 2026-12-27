package gg.gore.client.performance;

import java.io.IOException;
import java.nio.ByteBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.platform.GLX;
import net.minecraft.client.render.platform.GlStateManager;
import org.lwjgl.opengl.GL11;

/**
 * For slow graphics cards, off unless the player picks it: the world and the hand are drawn into a smaller picture, which
 * is then stretched over the window. The HUD, chat and menus come after it and stay sharp.
 */
public final class WorldScale {
    public static final String[] NAMES = {"Off", "75%", "50%", "35%"};
    private static final int[] PERCENT = {100, 75, 50, 35};
    private static int buffer, texture, depth, width, height, windowWidth, windowHeight;
    private static boolean on, broken;

    private WorldScale() {}

    public static int picked() {
        int percent = RenderOptions.worldScale();
        for (int i = 0; i < PERCENT.length; i++) if (PERCENT[i] == percent) return i;
        return 0;
    }

    public static void pick(int index) throws IOException { RenderOptions.worldScale(PERCENT[index]); }

    /** Whether the next world goes through the smaller picture. */
    public static boolean wanted(Minecraft game) {
        if (broken || picked() == 0 || !GLX.useFramebufferObjects || game.options.anaglyph || game.width <= 0 || game.height <= 0) return false;
        // Spectator outlines go through the main picture in the middle of the world.
        if (game.player != null && game.player.isSpectator() && game.options.spectatorOutlinesKey.isPressed()) return false;
        return true;
    }

    /** Before the world. */
    public static void begin(Minecraft game) {
        if (!wanted(game)) {
            if (buffer != 0) release();
            return;
        }
        windowWidth = game.width;
        windowHeight = game.height;
        int percent = PERCENT[picked()], w = Math.max(1, windowWidth * percent / 100), h = Math.max(1, windowHeight * percent / 100);
        if (buffer == 0 || w != width || h != height) {
            release();
            if (!create(w, h)) {
                broken = true;
                release();
                window(game);
                System.err.println("[Gore] lower resolution: this graphics card cannot draw into a picture of " + w + " x " + h);
                return;
            }
        }
        GLX.bindFramebuffer(GLX.GL_FRAMEBUFFER, buffer);
        GlStateManager.viewport(0, 0, width, height);
        on = true;
    }

    /** The world asks for the whole window: the smaller picture's size while it is being drawn into. */
    public static int width(int whole) { return on && whole == windowWidth ? width : whole; }
    public static int height(int whole) { return on && whole == windowHeight ? height : whole; }

    /** After the world, also when drawing it failed. */
    public static void end(Minecraft game) {
        if (!on) return;
        on = false;
        window(game);
        GlStateManager.activeTexture(GLX.GL_TEXTURE0);
        GlStateManager.enableTexture();
        GlStateManager.bindTexture(texture);
        GlStateManager.disableBlend();
        GlStateManager.disableAlphaTest();
        GlStateManager.disableDepthTest();
        GlStateManager.disableLighting();
        GlStateManager.disableFog();
        GlStateManager.disableCull();
        GlStateManager.depthMask(false);
        GlStateManager.colorMask(true, true, true, true);
        GlStateManager.color4f(1f, 1f, 1f, 1f);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glTexCoord2f(0f, 0f);
        GL11.glVertex2f(-1f, -1f);
        GL11.glTexCoord2f(1f, 0f);
        GL11.glVertex2f(1f, -1f);
        GL11.glTexCoord2f(1f, 1f);
        GL11.glVertex2f(1f, 1f);
        GL11.glTexCoord2f(0f, 1f);
        GL11.glVertex2f(-1f, 1f);
        GL11.glEnd();
        GL11.glPopMatrix();
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPopMatrix();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GlStateManager.bindTexture(0);
        GlStateManager.depthMask(true);
        GlStateManager.enableDepthTest();
        GlStateManager.enableAlphaTest();
        GlStateManager.enableCull();
    }

    private static void window(Minecraft game) {
        if (GLX.useFbo()) game.getRenderTarget().bindWrite(true);
        else GLX.bindFramebuffer(GLX.GL_FRAMEBUFFER, 0);
        GlStateManager.viewport(0, 0, game.width, game.height);
    }

    private static boolean create(int w, int h) {
        width = w;
        height = h;
        buffer = GLX.genFramebuffers();
        texture = GL11.glGenTextures();
        depth = GLX.genRenderbuffers();
        if (buffer <= 0 || texture == 0) return false;
        GlStateManager.bindTexture(texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, 0x812F); // to the edge
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, 0x812F);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        GlStateManager.bindTexture(0);
        GLX.bindFramebuffer(GLX.GL_FRAMEBUFFER, buffer);
        GLX.framebufferTexture2D(GLX.GL_FRAMEBUFFER, GLX.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, texture, 0);
        GLX.bindRenderbuffer(GLX.GL_RENDERBUFFER, depth);
        GLX.renderbufferStorage(GLX.GL_RENDERBUFFER, 0x81A6, w, h); // 24 bit
        GLX.framebufferRenderbuffer(GLX.GL_FRAMEBUFFER, GLX.GL_DEPTH_ATTACHMENT, GLX.GL_RENDERBUFFER, depth);
        GLX.bindRenderbuffer(GLX.GL_RENDERBUFFER, 0);
        return GLX.checkFramebufferStatus(GLX.GL_FRAMEBUFFER) == GLX.GL_FRAMEBUFFER_COMPLETE;
    }

    private static void release() {
        if (texture != 0) GlStateManager.deleteTextures(texture);
        if (depth > 0) GLX.deleteRenderbuffers(depth);
        if (buffer > 0) GLX.deleteFramebuffers(buffer);
        buffer = texture = depth = 0;
    }
}
