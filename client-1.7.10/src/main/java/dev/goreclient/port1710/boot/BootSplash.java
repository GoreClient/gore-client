package dev.goreclient.port1710.boot;

import dev.goreclient.port1710.studio.StudioConfig;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Properties;
import org.lwjgl.opengl.ContextCapabilities;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GLContext;

/** No textures, worker, timers, framebuffer writes outside the real window back buffer, or frame-loop hook. */
public final class BootSplash {
    private static final long MIN_SPACING = 38_000_000L;
    private final long epoch = System.nanoTime();
    private final boolean reduced;
    /** The color of a calm look, 0 for the Gore look. */
    private final int accent;
    private long last;
    private boolean failed;
    private boolean skipReported;
    private int stage;
    private static final int[] UNLIT = {GL11.GL_FOG, GL11.GL_LIGHTING, GL11.GL_DEPTH_TEST,
        GL11.GL_CULL_FACE, GL11.GL_SCISSOR_TEST, GL11.GL_ALPHA_TEST, GL11.GL_STENCIL_TEST,
        GL11.GL_BLEND, GL11.GL_COLOR_LOGIC_OP, GL11.GL_POLYGON_STIPPLE, GL11.GL_POLYGON_SMOOTH};

    public BootSplash(Path settings) { reduced = reducedMotion(settings); accent = accent(settings); }
    /** Reads the look the way {@link #reducedMotion} does. Anything odd means the Gore look. */
    static int accent(Path settings) {
        try {
            if (settings == null || !Files.isRegularFile(settings,LinkOption.NOFOLLOW_LINKS) || Files.size(settings)>65536) return 0;
            Properties props = new Properties();
            props.load(new java.io.ByteArrayInputStream(Files.readAllBytes(settings)));
            String theme = props.getProperty("menuTheme");
            boolean sun = "1".equals(theme);
            if (!sun && !"2".equals(theme)) return 0;
            int color = Integer.parseInt(props.getProperty(sun?"sunColor":"hannahColor","0"));
            return color>>>24==255 ? color : sun ? StudioConfig.SUN_COLOR : StudioConfig.HANNAH_COLOR;
        } catch (IOException | RuntimeException badSettings) {
            return 0;
        }
    }
    static boolean reducedMotion(Path settings) {
        try {
            if (Boolean.getBoolean("gore.startupSplash.static")) return true;
            if (settings == null) return true;
            if (!Files.exists(settings,LinkOption.NOFOLLOW_LINKS)) return false;
            if (!Files.isRegularFile(settings,LinkOption.NOFOLLOW_LINKS) || Files.size(settings)>65536) return true;
            byte[] data = new byte[4096];
            try (InputStream in=Files.newInputStream(settings, LinkOption.NOFOLLOW_LINKS)) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                int n;
                while ((n = in.read(data)) != -1) {
                    if (out.size()+n>65536) return true;
                    out.write(data,0,n);
                }
                Properties props = new Properties();
                props.load(new java.io.ByteArrayInputStream(out.toByteArray()));
                String value = props.getProperty("reduceMotion");
                return value!=null && !"false".equalsIgnoreCase(value.trim());
            }
        } catch (IOException | RuntimeException badSettings) {
            return true;
        }
    }

    /** Adds an opportunistic back-buffer present at a real, synchronous initialization checkpoint. */
    public void checkpoint() {
        stage=Math.min(4,stage+1);
        if (render(false)) {
            try { Display.swapBuffers(); Display.processMessages(); }
            catch (Exception | LinkageError brokenBootDraw) { failed=true; }
        }
    }

    /** Reports the first skipped draw once, never per frame: a fixed token, no paths or identities. */
    private boolean skip(String reason) {
        if (!skipReported) {
            skipReported=true;
            System.out.println("event=gore_splash_skipped reason="+reason);
        }
        return false;
    }

    /** Runs after vanilla's FBO blit and immediately before its normal present. */
    public boolean render(boolean vanillaPresent) {
        if (failed) return false;
        long now=System.nanoTime();
        if (!vanillaPresent && stage<4 && last!=0 && now-last<MIN_SPACING) return false;
        try {
            String notCurrent=CurrentContext.check();
            if (notCurrent!=null) return skip(notCurrent);
            final int w=Display.getWidth(),h=Display.getHeight();
            if(w<128 || h<128 || w>16384 || h>16384) return skip("window_size");
            ContextCapabilities caps = GLContext.getCapabilities();
            if (caps==null) return skip("no_capabilities");
            if (caps.OpenGL31 && !caps.OpenGL32 && !caps.GL_ARB_compatibility) return skip("core_profile");
            // Legacy (non-ARB) contexts report a zero profile mask but are compatibility contexts.
            if (caps.OpenGL32 && !caps.GL_ARB_compatibility && (GL11.glGetInteger(0x9126) & 1) != 0) return skip("core_profile");
            // Initialization can leave the main target bound. Present to the window,
            // then restore the exact draw target and shader before loading continues.
            int drawTarget=caps.OpenGL30 ? GL11.glGetInteger(0x8ca6) : 0;
            int program=caps.OpenGL20 ? GL11.glGetInteger(0x8b8d) : 0;
            if (!caps.OpenGL30 && (caps.GL_ARB_framebuffer_object || caps.GL_EXT_framebuffer_object)
                    && GL11.glGetInteger(0x8ca6)!=0) return skip("extension_framebuffer_bound");
            try {
                if(drawTarget!=0) org.lwjgl.opengl.GL30.glBindFramebuffer(0x8ca9,0);
                if(program!=0) org.lwjgl.opengl.GL20.glUseProgram(0);
                paint(caps,w,h,now);
            } finally {
                if(program!=0) org.lwjgl.opengl.GL20.glUseProgram(program);
                if(drawTarget!=0) org.lwjgl.opengl.GL30.glBindFramebuffer(0x8ca9,drawTarget);
            }
            if(last==0) System.out.println("event=gore_splash_drawn");
            last=now;
            return true;
        } catch (Exception | LinkageError unsupportedDrawing) {
            System.err.println("event=gore_splash_failed type="+unsupportedDrawing.getClass().getSimpleName());
            failed=true;
            return false;
        }
    }

    private void paint(ContextCapabilities caps,int w,int h,long now){
            int texUnits = caps.OpenGL13 ? GL11.glGetInteger(GL13.GL_MAX_TEXTURE_UNITS) : 1;
            int active = caps.OpenGL13 ? GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE) : GL13.GL_TEXTURE0;
            texUnits = Math.max(1,Math.min(32,texUnits));
            if(GL11.glGetInteger(GL11.GL_ATTRIB_STACK_DEPTH)>=GL11.glGetInteger(GL11.GL_MAX_ATTRIB_STACK_DEPTH)
                || GL11.glGetInteger(GL11.GL_PROJECTION_STACK_DEPTH)>=GL11.glGetInteger(GL11.GL_MAX_PROJECTION_STACK_DEPTH)
                || GL11.glGetInteger(GL11.GL_MODELVIEW_STACK_DEPTH)>=GL11.glGetInteger(GL11.GL_MAX_MODELVIEW_STACK_DEPTH)) throw new IllegalStateException();

            GL11.glPushAttrib(GL11.GL_CURRENT_BIT | GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT |
                GL11.GL_VIEWPORT_BIT | GL11.GL_TRANSFORM_BIT | GL11.GL_POLYGON_BIT | GL11.GL_LIGHTING_BIT |
                GL11.GL_TEXTURE_BIT);
            boolean projection=false,model=false;
            try {
                GL11.glMatrixMode(GL11.GL_PROJECTION);
                GL11.glPushMatrix(); projection=true;
                GL11.glLoadIdentity();
                GL11.glOrtho(0,w,h,0,-1,1);
                GL11.glMatrixMode(GL11.GL_MODELVIEW);
                GL11.glPushMatrix(); model=true;
                GL11.glLoadIdentity();
                for(int mode:UNLIT) GL11.glDisable(mode);
                for(int n=0;n<6;n++) GL11.glDisable(GL11.GL_CLIP_PLANE0+n);
                for(int unit=0;unit<texUnits;unit++) {
                    if (caps.OpenGL13) GL13.glActiveTexture(GL13.GL_TEXTURE0+unit);
                    GL11.glDisable(GL11.GL_TEXTURE_1D);
                    GL11.glDisable(GL11.GL_TEXTURE_2D);
                    if(caps.OpenGL12) GL11.glDisable(0x806f); // GL_TEXTURE_3D
                    if(caps.OpenGL13) GL11.glDisable(GL13.GL_TEXTURE_CUBE_MAP);
                    if(caps.GL_ARB_texture_rectangle || caps.OpenGL31) GL11.glDisable(0x84f5);
                }
                GL11.glDrawBuffer(GL11.GL_BACK);
                GL11.glViewport(0,0,w,h);
                GL11.glColorMask(true,true,true,true);
                GL11.glShadeModel(GL11.GL_SMOOTH);
                GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_FILL);
                if(accent!=0)GL11.glClearColor(.012f,.014f,.017f,1);
                else GL11.glClearColor(0.007843138f,0.003921569f,0.007843138f,1);
                GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
                if(accent!=0)BootInk.calm(w,h,accent,stage);
                else BootInk.draw(w,h,reduced?-1.0:(now-epoch)*1.0e-9,stage);
            } finally {
                if (model) { GL11.glMatrixMode(GL11.GL_MODELVIEW); GL11.glPopMatrix(); }
                if (projection) { GL11.glMatrixMode(GL11.GL_PROJECTION); GL11.glPopMatrix(); }
                GL11.glPopAttrib();
                if (caps.OpenGL13) GL13.glActiveTexture(active);
            }
    }
}
