package dev.goreclient.port1710.clips;

import java.nio.ByteBuffer;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;

/** Flat pictures over the finished one. Everything the game set comes back as it was. */
final class Layer {
    private static int program, unit, mode;
    private static boolean light;
    private Layer() {}

    /** 0,0 is the upper left corner. */
    static void begin(int width, int height) {
        program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM); unit = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE); mode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
        GL20.glUseProgram(0);
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        light = GL11.glIsEnabled(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_TEXTURE_BIT | GL11.GL_VIEWPORT_BIT | GL11.GL_CURRENT_BIT | GL11.GL_LINE_BIT);
        GL11.glMatrixMode(GL11.GL_TEXTURE); GL11.glPushMatrix(); GL11.glLoadIdentity();
        GL11.glMatrixMode(GL11.GL_PROJECTION); GL11.glPushMatrix(); GL11.glLoadIdentity(); GL11.glOrtho(0, width, height, 0, -1, 1);
        GL11.glMatrixMode(GL11.GL_MODELVIEW); GL11.glPushMatrix(); GL11.glLoadIdentity();
        GL11.glViewport(0, 0, width, height);
        GL11.glDisable(GL11.GL_DEPTH_TEST); GL11.glDisable(GL11.GL_ALPHA_TEST); GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_CULL_FACE); GL11.glDisable(GL11.GL_FOG); GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL11.glDisable(GL11.GL_TEXTURE_GEN_S); GL11.glDisable(GL11.GL_TEXTURE_GEN_T);
        GL11.glDepthMask(false);
        GL11.glColorMask(true, true, true, true);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_MODE, GL11.GL_MODULATE);
    }
    static void end() {
        GL11.glMatrixMode(GL11.GL_TEXTURE); GL11.glPopMatrix();
        GL11.glMatrixMode(GL11.GL_PROJECTION); GL11.glPopMatrix();
        GL11.glMatrixMode(GL11.GL_MODELVIEW); GL11.glPopMatrix();
        GL11.glPopAttrib();
        if (light) { GL13.glActiveTexture(GL13.GL_TEXTURE1); GL11.glEnable(GL11.GL_TEXTURE_2D); }
        GL13.glActiveTexture(unit);
        GL11.glMatrixMode(mode);
        GL20.glUseProgram(program);
    }
    /** Where nothing covers the sky the game leaves its picture see-through. In a window nobody notices, but here it is laid over other things. */
    static void solid(int width, int height) {
        begin(width, height);
        try {
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glColorMask(false, false, false, true);
            fill(0, 0, width, height, 0, 0, 0, 1);
        } finally { end(); }
    }
    static void fill(float x, float y, float w, float h, float r, float g, float b, float a) {
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glColor4f(r, g, b, a);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glVertex2f(x, y); GL11.glVertex2f(x + w, y); GL11.glVertex2f(x + w, y + h); GL11.glVertex2f(x, y + h);
        GL11.glEnd();
    }
    /** up: the picture came from the screen, with its lowest row first. */
    static void picture(int texture, float x, float y, float w, float h, float a, boolean up) {
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glColor4f(1, 1, 1, a);
        float top = up ? 1 : 0, low = 1 - top;
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glTexCoord2f(0, top); GL11.glVertex2f(x, y);
        GL11.glTexCoord2f(1, top); GL11.glVertex2f(x + w, y);
        GL11.glTexCoord2f(1, low); GL11.glVertex2f(x + w, y + h);
        GL11.glTexCoord2f(0, low); GL11.glVertex2f(x, y + h);
        GL11.glEnd();
    }
    /** A part of a picture from the screen, 0 to 1 from the left and from the top. */
    static void piece(int texture, float x, float y, float w, float h, float left, float top, float right, float low) {
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glColor4f(1, 1, 1, 1);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glTexCoord2f(left, 1 - top); GL11.glVertex2f(x, y);
        GL11.glTexCoord2f(right, 1 - top); GL11.glVertex2f(x + w, y);
        GL11.glTexCoord2f(right, 1 - low); GL11.glVertex2f(x + w, y + h);
        GL11.glTexCoord2f(left, 1 - low); GL11.glVertex2f(x, y + h);
        GL11.glEnd();
    }
    /** An empty or filled texture. argb may be null. */
    static int texture(int width, int height, int[] argb) {
        int was = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D), id = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, id);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        ByteBuffer data = null;
        if (argb != null) {
            data = BufferUtils.createByteBuffer(argb.length * 4);
            for (int c : argb) data.put((byte) (c >> 16)).put((byte) (c >> 8)).put((byte) c).put((byte) (c >>> 24));
            data.flip();
        }
        GL11.glPushClientAttrib(GL11.GL_CLIENT_PIXEL_STORE_BIT);
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1); GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
        GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0); GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, height, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, data);
        GL11.glPopClientAttrib();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, was);
        return id;
    }
}
