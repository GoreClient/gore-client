package dev.goreclient.port1710.clips;

import java.nio.ByteBuffer;
import net.minecraft.client.render.platform.GLX;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/** Adds the pictures of one blurred frame together on the graphics card, 16 bits for each color. */
final class Sum {
    private final int width, height, frame;
    final int color;

    /** Exact sums need numbers with a point: dozens of pictures with a fraction each would lose their colors in whole ones. */
    static Sum exact(int width, int height) {
        int was = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        for (int format : new int[]{GL30.GL_RGBA32F, GL30.GL_RGBA16F}) try { return new Sum(width, height, format); }
        catch (IllegalStateException no) { GLX.bindFramebuffer(GLX.GL_FRAMEBUFFER, was); }
        return new Sum(width, height, GL11.GL_RGBA16);
    }
    Sum(int width, int height, int format) {
        this.width = width; this.height = height;
        int was = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        color = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, color);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, format, width, height, 0, GL11.GL_RGBA, format == GL11.GL_RGBA8 || format == GL11.GL_RGBA16 ? GL11.GL_UNSIGNED_BYTE : GL11.GL_FLOAT, (ByteBuffer) null);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, was);
        frame = GLX.genFramebuffers();
        bind();
        GLX.framebufferTexture2D(GLX.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, color, 0);
        int state = GLX.checkFramebufferStatus(GLX.GL_FRAMEBUFFER);
        if (state != GLX.GL_FRAMEBUFFER_COMPLETE) { close(); throw new IllegalStateException("this graphics card cannot blur (" + state + ")"); }
    }
    private int packer;
    /** Puts ten bits of each color into the four bytes of a pixel: red lowest, then green, then blue. */
    static Sum packed(int width, int height, boolean deep) {
        Sum s = new Sum(width, height, GL11.GL_RGBA8);
        if (!deep) return s;
        int v = part(GL20.GL_VERTEX_SHADER, "void main(){gl_Position=gl_Vertex;gl_TexCoord[0]=gl_MultiTexCoord0;}");
        int f = part(GL20.GL_FRAGMENT_SHADER, "uniform sampler2D picture;void main(){vec3 c=floor(texture2D(picture,gl_TexCoord[0].xy).rgb*1023.0+.5);"
            + "gl_FragColor=vec4(mod(c.r,256.0),floor(c.r/256.0)+mod(c.g,64.0)*4.0,floor(c.g/64.0)+mod(c.b,16.0)*16.0,floor(c.b/16.0))/255.0;}");
        s.packer = GL20.glCreateProgram();
        GL20.glAttachShader(s.packer, v); GL20.glAttachShader(s.packer, f);
        GL20.glLinkProgram(s.packer);
        boolean fine = GL20.glGetProgrami(s.packer, GL20.GL_LINK_STATUS) != 0;
        GL20.glDeleteShader(v); GL20.glDeleteShader(f);
        if (!fine) { s.close(); throw new IllegalStateException("this graphics card cannot make 10 bit pictures"); }
        return s;
    }
    private static int part(int kind, String text) { int s = GL20.glCreateShader(kind); GL20.glShaderSource(s, text); GL20.glCompileShader(s); return s; }

    /** What is read next comes from the sum. */
    void bind() { GLX.bindFramebuffer(GLX.GL_FRAMEBUFFER, frame); }

    void add(int picture, boolean first, int count, boolean soft) {
        bind();
        int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM), unit = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE), mode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
        GL20.glUseProgram(packer);
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        boolean light = GL11.glIsEnabled(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_TEXTURE_BIT | GL11.GL_VIEWPORT_BIT | GL11.GL_CURRENT_BIT);
        GL11.glMatrixMode(GL11.GL_TEXTURE); GL11.glPushMatrix(); GL11.glLoadIdentity();
        GL11.glMatrixMode(GL11.GL_PROJECTION); GL11.glPushMatrix(); GL11.glLoadIdentity();
        GL11.glMatrixMode(GL11.GL_MODELVIEW); GL11.glPushMatrix(); GL11.glLoadIdentity();
        try {
            GL11.glViewport(0, 0, width, height);
            GL11.glDisable(GL11.GL_DEPTH_TEST); GL11.glDisable(GL11.GL_ALPHA_TEST); GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_CULL_FACE); GL11.glDisable(GL11.GL_FOG); GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GL11.glDisable(GL11.GL_TEXTURE_GEN_S); GL11.glDisable(GL11.GL_TEXTURE_GEN_T);
            GL11.glColorMask(true, true, true, true);
            if (first) GL11.glDisable(GL11.GL_BLEND); else { GL11.glEnable(GL11.GL_BLEND); GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ONE); }
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, picture);
            // A larger picture is made smaller here: each new pixel lies between four old ones.
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, soft ? GL11.GL_LINEAR : GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, soft ? GL11.GL_LINEAR : GL11.GL_NEAREST);
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_MODE, GL11.GL_MODULATE);
            float part = 1f / count;
            GL11.glColor4f(part, part, part, part);
            GL11.glBegin(GL11.GL_QUADS);
            GL11.glTexCoord2f(0, 0); GL11.glVertex2f(-1, -1);
            GL11.glTexCoord2f(1, 0); GL11.glVertex2f(1, -1);
            GL11.glTexCoord2f(1, 1); GL11.glVertex2f(1, 1);
            GL11.glTexCoord2f(0, 1); GL11.glVertex2f(-1, 1);
            GL11.glEnd();
        } finally {
            GL11.glMatrixMode(GL11.GL_TEXTURE); GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_PROJECTION); GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_MODELVIEW); GL11.glPopMatrix();
            GL11.glPopAttrib();
            if (light) { GL13.glActiveTexture(GL13.GL_TEXTURE1); GL11.glEnable(GL11.GL_TEXTURE_2D); }
            GL13.glActiveTexture(unit);
            GL11.glMatrixMode(mode);
            GL20.glUseProgram(program);
        }
    }
    void close() {
        if (packer != 0) GL20.glDeleteProgram(packer);
        GLX.deleteFramebuffers(frame);
        GL11.glDeleteTextures(color);
    }
}
