package dev.goreclient.port1710.adapter;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

/** 1.7.10's vanilla LWJGL 2 compatibility context has no GlStateManager.
 * This is the Studio UI adapter only, not a terrain renderer. */
public final class LegacyGuiGl {
    private LegacyGuiGl() {}
    public static void enableTexture(){GL11.glEnable(GL11.GL_TEXTURE_2D);}
    public static void disableTexture(){GL11.glDisable(GL11.GL_TEXTURE_2D);}
    public static void enableBlend(){GL11.glEnable(GL11.GL_BLEND);}
    public static void disableBlend(){GL11.glDisable(GL11.GL_BLEND);}
    public static void enableCull(){GL11.glEnable(GL11.GL_CULL_FACE);}
    public static void disableCull(){GL11.glDisable(GL11.GL_CULL_FACE);}
    public static void enableDepthTest(){GL11.glEnable(GL11.GL_DEPTH_TEST);}
    public static void disableDepthTest(){GL11.glDisable(GL11.GL_DEPTH_TEST);}
    public static void enableRescaleNormal(){GL11.glEnable(0x803A);}
    public static void disableRescaleNormal(){GL11.glDisable(0x803A);}
    public static void enableLighting(){GL11.glEnable(GL11.GL_LIGHTING);}
    public static void disableLighting(){GL11.glDisable(GL11.GL_LIGHTING);}
    public static void bindTexture(int id){GL11.glBindTexture(GL11.GL_TEXTURE_2D,id);}
    public static void blendFunc(int source,int target){GL11.glBlendFunc(source,target);}
    public static void rotatef(float angle,float x,float y,float z){GL11.glRotatef(angle,x,y,z);}
    public static void depthMask(boolean enabled){GL11.glDepthMask(enabled);}
    public static void enableAlphaTest(){GL11.glEnable(GL11.GL_ALPHA_TEST);}
    public static void disableAlphaTest(){GL11.glDisable(GL11.GL_ALPHA_TEST);}
    public static void blendFuncSeparate(int sr,int dr,int sa,int da){GL14.glBlendFuncSeparate(sr,dr,sa,da);}
    public static void color4f(float r,float g,float b,float a){GL11.glColor4f(r,g,b,a);}
    public static void matrixMode(int mode){GL11.glMatrixMode(mode);}
    public static void loadIdentity(){GL11.glLoadIdentity();}
    public static void pushMatrix(){GL11.glPushMatrix();}
    public static void popMatrix(){GL11.glPopMatrix();}
    public static void scalef(float x,float y,float z){GL11.glScalef(x,y,z);}
    public static void translatef(float x,float y,float z){GL11.glTranslatef(x,y,z);}
    public static void translated(double x,double y,double z){GL11.glTranslated(x,y,z);}
    public static void scaled(double x,double y,double z){GL11.glScaled(x,y,z);}
    public static void ortho(double l,double r,double b,double t,double z0,double z1){GL11.glOrtho(l,r,b,t,z0,z1);}
}
