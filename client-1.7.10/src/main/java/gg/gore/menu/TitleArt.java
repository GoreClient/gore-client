package gg.gore.menu;

import static org.lwjgl.opengl.GL11.*;

/** The state the wood is drawn in. */
final class TitleArt {
    private static final int GUI_STATE=GL_ENABLE_BIT|GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT|
            GL_TEXTURE_BIT|GL_CURRENT_BIT|GL_TRANSFORM_BIT|GL_LIGHTING_BIT;

    /** No managed texture binds or text renderer calls within this scope. */
    static void begin(){
        glPushAttrib(GUI_STATE);
        glDisable(GL_DEPTH_TEST);
        glDepthMask(false);
        glDisable(GL_ALPHA_TEST);
        glDisable(GL_CULL_FACE);
        glDisable(GL_FOG);
        glDisable(GL_LIGHTING);
        glEnable(GL_TEXTURE_2D);
        glTexEnvi(GL_TEXTURE_ENV,GL_TEXTURE_ENV_MODE,GL_MODULATE);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
        glColor4f(1,1,1,1);
    }
    static void end(){glPopAttrib();}
}
