package dev.goreclient.port1710.studio;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;

/** Smooth, original GUI-only rounded geometry. No texture allocation or gameplay work. */
public final class StudioShapes {
    private static final int ARC_STEPS = 8;
    private static final int POINTS = 4 * (ARC_STEPS + 1);
    private static final float[] COS = new float[POINTS], SIN = new float[POINTS];
    static {
        for (int corner = 0; corner < 4; corner++) {
            for (int step = 0; step <= ARC_STEPS; step++) {
                int i = corner * (ARC_STEPS + 1) + step;
                double angle = (corner - 1 + step / (double) ARC_STEPS) * Math.PI / 2;
                COS[i] = (float) Math.cos(angle);
                SIN[i] = (float) Math.sin(angle);
            }
        }
    }

    private StudioShapes() {}

    public static void roundedRect(int x, int y, int w, int h, int radius, int argb) {
        roundedRect((float) x, y, w, h, radius, argb);
    }

    public static void roundedRect(float x, float y, float w, float h, float radius, int argb) {
        if (w <= 0 || h <= 0 || (argb >>> 24) == 0) return;
        float r = Math.max(0, Math.min(radius, Math.min(w, h) * .5f));
        float red = (argb >>> 16 & 255) / 255f, green = (argb >>> 8 & 255) / 255f;
        float blue = (argb & 255) / 255f, alpha = (argb >>> 24) / 255f;
        // Do not touch GlStateManager's cached state: restore every raw state changed.
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_TEXTURE_BIT
                | GL11.GL_CURRENT_BIT | GL11.GL_LIGHTING_BIT);
        try {
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glShadeModel(GL11.GL_SMOOTH);
            GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
            GL11.glColor4f(red, green, blue, alpha);
            if (r == 0) {
                GL11.glBegin(GL11.GL_QUADS);
                GL11.glVertex2f(x, y); GL11.glVertex2f(x + w, y);
                GL11.glVertex2f(x + w, y + h); GL11.glVertex2f(x, y + h);
                GL11.glEnd();
                return;
            }
            // A single convex interior plus an inward alpha fringe avoids dark seams
            // from overlapping translucent rectangles at the corners.
            float inner = Math.max(0, r - .65f);
            GL11.glBegin(GL11.GL_TRIANGLE_FAN);
            GL11.glVertex2f(x + w * .5f, y + h * .5f);
            for (int i = 0; i <= POINTS; i++) vertex(x, y, w, h, r, inner, i % POINTS);
            GL11.glEnd();
            GL11.glBegin(GL11.GL_TRIANGLE_STRIP);
            for (int i = 0; i <= POINTS; i++) {
                int index = i % POINTS;
                GL11.glColor4f(red, green, blue, alpha);
                vertex(x, y, w, h, r, inner, index);
                GL11.glColor4f(red, green, blue, 0);
                vertex(x, y, w, h, r, r, index);
            }
            GL11.glEnd();
        } finally {
            GL11.glPopAttrib();
        }
    }

    private static void vertex(float x, float y, float w, float h, float centerRadius, float radius, int index) {
        int corner = index / (ARC_STEPS + 1);
        float cx = corner < 2 ? x + w - centerRadius : x + centerRadius;
        float cy = corner == 1 || corner == 2 ? y + h - centerRadius : y + centerRadius;
        GL11.glVertex2f(cx + COS[index] * radius, cy + SIN[index] * radius);
    }
}
