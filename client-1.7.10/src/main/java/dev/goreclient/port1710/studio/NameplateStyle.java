package dev.goreclient.port1710.studio;

import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.vertex.Tesselator;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import static dev.goreclient.port1710.studio.StudioConfig.Mod.NAMETAGS;

/** Dimensions of the visible, depth-tested 1.7.10 player label. */
public final class NameplateStyle {
    private NameplateStyle(){}
    public static float scale(){return NAMETAGS.get(4)*.01f;}
    public static int height(){return NAMETAGS.get(5);}
    public static int ink(){return StudioColors.argb(NAMETAGS.get(0));}
    public static boolean shadow(){return NAMETAGS.get(12)!=0;}

    public static void panel(int x,int y,int width){
        int opacity=NAMETAGS.get(7);
        if(opacity==0)return;
        int px=NAMETAGS.get(8),py=NAMETAGS.get(9);
        int left=x-px,right=x+width+px,top=y-py,bottom=y+8+py;
        int r=Math.min(NAMETAGS.get(10),Math.min(bottom-top,right-left)/2);
        int color=StudioColors.argb(NAMETAGS.get(6));
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT|GL11.GL_COLOR_BUFFER_BIT|GL11.GL_DEPTH_BUFFER_BIT|GL11.GL_CURRENT_BIT);
        try{
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_BLEND);
            GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA,GL11.GL_ONE_MINUS_SRC_ALPHA,GL11.GL_ONE,GL11.GL_ZERO);
            GL11.glDepthMask(false);
            GL11.glColor4f((color>>16&255)/255f,(color>>8&255)/255f,(color&255)/255f,opacity*.01f);
            GL11.glBegin(GL11.GL_QUADS);
            if(bottom-top>2*r)strip(left,top+r,right,bottom-r);
            for(int row=0;row<r;row++){
                double distance=r-row-.5;
                float inset=r-(float)Math.sqrt(r*r-distance*distance);
                strip(left+inset,top+row,right-inset,top+row+1);
                strip(left+inset,bottom-row-1,right-inset,bottom-row);
            }
            GL11.glEnd();
        }finally{GL11.glPopAttrib();}
    }

    /** The panel behind a name in the world. The name's own drawing left texture, blending and depth writing on; they are on again after. */
    public static void plate(int x,int y,int width){
        int opacity=NAMETAGS.get(7);
        if(opacity==0)return;
        int px=NAMETAGS.get(8),py=NAMETAGS.get(9);
        int left=x-px,right=x+width+px,top=y-py,bottom=y+8+py;
        int r=Math.min(NAMETAGS.get(10),Math.min(bottom-top,right-left)/2);
        int color=StudioColors.argb(NAMETAGS.get(6))&0xffffff|Math.round(opacity*2.55f)<<24;
        boolean faint=opacity<=10; // The game's alpha test drops anything fainter.
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        if(faint)GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glDepthMask(false);
        Tesselator out=Tesselator.INSTANCE;
        out.begin();
        out.color(color>>16&255,color>>8&255,color&255,color>>>24);
        if(bottom-top>2*r)quad(out,left,top+r,right,bottom-r);
        for(int row=0;row<r;row++){
            double distance=r-row-.5;
            float inset=r-(float)Math.sqrt(r*r-distance*distance);
            quad(out,left+inset,top+row,right-inset,top+row+1);
            quad(out,left+inset,bottom-row-1,right-inset,bottom-row);
        }
        out.end();
        GL11.glDepthMask(true);
        if(faint)GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
    }

    private static void quad(Tesselator out,float x,int y,float right,int bottom){
        out.vertex(x,y,0);out.vertex(x,bottom,0);out.vertex(right,bottom,0);out.vertex(right,y,0);
    }

    private static void strip(float x,int y,float right,int bottom){
        GL11.glVertex2f(x,y);GL11.glVertex2f(x,bottom);
        GL11.glVertex2f(right,bottom);GL11.glVertex2f(right,y);
    }

    public static void sample(TextRenderer text,String name,int x,int y){
        panel(x,y,text.getWidth(name));
        if(shadow())text.drawWithShadow(name,x,y,ink());else text.draw(name,x,y,ink());
    }
}
