package dev.goreclient.port1710.studio;

import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/** One full-screen program with a copy of the screen to read from. Belongs to one GL context. */
final class BlurPass {
    /** Moves the last picture towards this one. The smallest step is one that half floats can hold, so nothing is left behind. */
    static final String TRAIL =
        "#version 120\nuniform sampler2D now; uniform sampler2D old; uniform float keep;\n" +
        "void main(){ vec3 p=texture2D(old,gl_TexCoord[0].st).rgb; vec3 d=texture2D(now,gl_TexCoord[0].st).rgb-p;" +
        "vec3 a=abs(d); gl_FragColor=vec4(p+sign(d)*max(a*(1.0-keep),min(a,vec3(0.0007))),1.0);}";
    /**
     * Blurs along the way the camera turns. The weights, the noise and the 16 steps are those of OneClient's PolyBlur
     * (https://github.com/Polyfrost/PolyBlur, commit ad742e05, GPL-3.0). Modified for Gore Client, 2026-12-29: the way is worked out
     * for every pixel from the turn and the lens.
     */
    static final String CAMERA =
        "#version 120\nuniform sampler2D now; uniform vec2 lens; uniform vec3 turn;\n" +
        "void main(){ vec2 at=gl_TexCoord[0].st; vec2 d=(at*2.0-1.0)*lens; vec3 v=cross(turn,vec3(d,-1.0));" +
        "vec2 way=(v.xy+d*v.z)/lens*0.5;" +
        "float j=fract(52.9829189*fract(dot(gl_FragCoord.xy,vec2(0.06711056,0.00583715))))-0.5;" +
        "vec3 sum=vec3(0.0); float all=0.0;" +
        "for(int i=0;i<16;i++){ float t=(float(i)+0.5+j)/16.0-0.5; float w=1.0-abs(t)*2.0;" +
        "sum+=texture2D(now,at+way*t).rgb*w; all+=w; }" +
        "gl_FragColor=vec4(sum/all,1.0);}";

    private final String source;
    private final String[] names;
    private WeakReference<Object> owner = new WeakReference<>(null);
    private int program, buffer, width, height;
    final int[] at;
    int now;

    BlurPass(String source, String... names) { this.source = source; this.names = names; at = new int[names.length]; }

    boolean active() { return program > 0; }

    void release(Object generation) {
        if (generation == null || program == 0) return;
        if (owner.get() == generation) {
            if (program > 0) GL20.glDeleteProgram(program);
            if (now != 0) GL11.glDeleteTextures(now);
            if (buffer != 0) GL30.glDeleteFramebuffers(buffer);
        }
        owner.clear();
        program = now = buffer = width = height = 0;
    }

    /** Copies this part of the screen and turns the program on. */
    boolean begin(Object generation, int x, int y, int w, int h) {
        if (owner.get() != generation) { owner = new WeakReference<>(generation); program = now = buffer = width = height = 0; }
        if (program == 0) program = link();
        if (program < 0) return false;
        if (now == 0 || w != width || h != height) {
            if (now == 0) now = GL11.glGenTextures();
            if (now == 0) return false;
            picture(now, GL11.GL_RGBA8, GL11.GL_UNSIGNED_BYTE, GL11.GL_LINEAR, w, h);
            width = w; height = h;
        }
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, now);
        GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, x, y, w, h);
        GL20.glUseProgram(program);
        return true;
    }

    /** Draws into this texture until {@link #screen}. The number is what was drawn to before, below zero if it cannot be done. */
    int into(int texture) {
        int before = GL11.glGetInteger(0x8CA6);
        if (buffer == 0) buffer = GL30.glGenFramebuffers();
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, buffer);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, texture, 0);
        if (GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) == GL30.GL_FRAMEBUFFER_COMPLETE) return before;
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, before);
        System.err.println("[Gore Client] Motion blur: this graphics driver cannot draw into a float texture.");
        GL20.glUseProgram(0);
        GL20.glDeleteProgram(program);
        program = -1;
        return -1;
    }
    static void screen(int before) { GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, before); }

    static void picture(int texture, int inside, int type, int filter, int w, int h) {
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, inside, w, h, 0, GL11.GL_RGBA, type, (ByteBuffer) null);
    }

    static void second(int texture) {
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
    }

    private int link() {
        int fragment = GL20.glCreateShader(GL20.GL_FRAGMENT_SHADER);
        if (fragment == 0) return -1;
        try {
            GL20.glShaderSource(fragment, source);
            GL20.glCompileShader(fragment);
            int p = GL20.glGetShaderi(fragment, GL20.GL_COMPILE_STATUS) == 0 ? 0 : GL20.glCreateProgram();
            if (p != 0) {
                GL20.glAttachShader(p, fragment);
                GL20.glLinkProgram(p);
                if (GL20.glGetProgrami(p, GL20.GL_LINK_STATUS) == 0) { GL20.glDeleteProgram(p); p = 0; }
            }
            if (p == 0) { System.err.println("[Gore Client] Motion blur: the shader was refused."); return -1; }
            for (int i = 0; i < names.length; i++) at[i] = GL20.glGetUniformLocation(p, names[i]);
            return p;
        } finally { GL20.glDeleteShader(fragment); }
    }
}
