package dev.goreclient.port1710.performance;

import dev.goreclient.port1710.studio.NameplateStyle;
import dev.goreclient.port1710.studio.StudioColors;
import dev.goreclient.port1710.studio.StudioConfig;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.platform.GLX;
import org.lwjgl.opengl.GL11;

/**
 * Name tags for the Vulkan engine: the plate, the faint letters seen through walls and the letters themselves are ready
 * corners (see TextLines), and the tag's place and turn towards the camera go along as numbers instead of matrix calls.
 */
public final class NameTags {
    public static final boolean ON = TextLines.ON && !Boolean.getBoolean("gore.performance.nativeTags.forceOff");
    private static final float SIZE = 0.016666668f * 1.6f;
    private static float yaw = Float.NaN, pitch, sy, cy, sx, cx, px, py, pz, size, drop;

    private NameTags() {}

    /** Draws the tag, styled as the Nametags module says or as the game does it, and leaves blending on and lighting off, for a badge; end() goes back. False: nothing was drawn. */
    public static boolean begin(TextRenderer font, String name, int up, float x, float y, float z, float cameraYaw, float cameraPitch, boolean styled) {
        TextLines.Tag tag = styled ? styled(font, name) : TextLines.tag(font, name);
        if (tag == null) return false;
        if (cameraYaw != yaw || cameraPitch != pitch) {
            yaw = cameraYaw;
            pitch = cameraPitch;
            double a = Math.toRadians(-yaw), b = Math.toRadians(pitch);
            sy = (float) Math.sin(a);
            cy = (float) Math.cos(a);
            sx = (float) Math.sin(b);
            cx = (float) Math.cos(b);
        }
        size = styled ? NameplateStyle.scale() : 1f;
        drop = styled ? NameplateStyle.height() : 0f;
        px = x;
        py = y;
        pz = z;
        GL11.glNormal3f(0f, 1f, 0f);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDepthMask(false);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glEnable(GL11.GL_BLEND);
        GLX.blendFuncSeparate(770, 771, 1, 0);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        if (!lines(font, tag.ghost, -tag.half, up)) {
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(true);
            GL11.glEnable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glColor4f(1f, 1f, 1f, 1f);
            return false;
        }
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(true);
        if (tag.panel != null) {
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDepthMask(false);
            lines(font, tag.panel, -tag.half, up);
            GL11.glEnable(GL11.GL_ALPHA_TEST);
            GL11.glDepthMask(true);
        }
        if (tag.shade != null) lines(font, tag.shade, 1f - tag.half, up + 1f);
        lines(font, tag.solid, -tag.half, up);
        return true;
    }

    private static TextLines.Tag styled(TextRenderer font, String name) {
        int ink = StudioColors.tintText(-1, StudioConfig.Mod.NAMETAGS.get(0)), back = StudioColors.argb(StudioConfig.Mod.NAMETAGS.get(6)), opacity = StudioConfig.Mod.NAMETAGS.get(7);
        if ((ink & 0xfc000000) == 0) ink |= 0xff000000;
        return TextLines.styled(font, name, turned(ink), opacity == 0 ? 0 : turned(back) & 0xffffff | Math.round(opacity * 2.55f) << 24,
                (NameplateStyle.shadow() ? 1 : 0) | StudioConfig.Mod.NAMETAGS.get(8) << 8 | StudioConfig.Mod.NAMETAGS.get(9) << 16 | StudioConfig.Mod.NAMETAGS.get(10) << 24);
    }

    /** Red and blue swapped, as the corners have them. */
    private static int turned(int argb) { return argb & 0xff00ff00 | argb >> 16 & 255 | (argb & 255) << 16; }

    /** The matrix the game would have, for what else belongs to the tag; to be popped after. */
    public static void pose() {
        GL11.glPushMatrix();
        GL11.glTranslatef(px, py, pz);
        GL11.glRotatef(-yaw, 0f, 1f, 0f);
        GL11.glRotatef(pitch, 1f, 0f, 0f);
        GL11.glScalef(-SIZE, -SIZE, SIZE);
        if (size != 1f || drop != 0f) {
            GL11.glTranslatef(0f, -drop, 0f);
            GL11.glScalef(size, size, 1f);
        }
    }

    public static void end() {
        GL11.glEnable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glColor4f(1f, 1f, 1f, 1f);
    }

    private static boolean lines(TextRenderer font, TextLines.Line line, float left, float top) {
        // Turned by -yaw about y, then by pitch about x, then mirrored and made small.
        float s = SIZE * size;
        float a = -s * cy, b = -s * sy * sx, c = s * sy * cx, e = -s * cx, f = -s * sx, g = s * sy, h = -s * cy * sx, i = s * cy * cx;
        top -= drop / size;
        float x = px + a * left + b * top, y = py + e * top, z = pz + g * left + h * top;
        for (int r = 0; r < line.runs; r++) {
            ((TextLines.Font) font).gore$textures().bind(line.pictures[r]);
            if (!TextLines.send(line.first[r], line.quads[r], a, b, c, x, 0f, e, f, y, g, h, i, z)) return false;
        }
        return true;
    }
}
