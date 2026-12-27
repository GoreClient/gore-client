package gg.gore.client.studio;

import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import static gg.gore.client.studio.StudioConfig.Mod.NAMETAGS;

/** Shared dimensions for the Studio sample and the depth-tested player label. */
public final class NameplateStyle {
    private NameplateStyle(){}
    public static float scale(){return NAMETAGS.get(2)*.01f;}
    public static int height(){return NAMETAGS.get(3);}
    public static int ink(){return StudioColors.argb(NAMETAGS.get(0));}
    public static boolean shadow(){return NAMETAGS.get(11)!=0;}

    public static void panel(int x,int y,int width){
        int opacity=NAMETAGS.get(5);
        if(opacity==0)return;
        int px=NAMETAGS.get(6),py=NAMETAGS.get(7);
        int left=x-px,right=x+width+px,top=y-py,bottom=y+8+py;
        int r=Math.min(NAMETAGS.get(8),Math.min(bottom-top,right-left)/2);
        int color=StudioColors.argb(NAMETAGS.get(4));
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT|GL11.GL_COLOR_BUFFER_BIT|GL11.GL_DEPTH_BUFFER_BIT|GL11.GL_CURRENT_BIT);
        try{
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_BLEND);
            GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA,GL11.GL_ONE_MINUS_SRC_ALPHA,GL11.GL_ONE,GL11.GL_ZERO);
            GL11.glDepthMask(false);
            gg.gore.client.performance.WorldShade.sync();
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
        }finally{GL11.glPopAttrib();gg.gore.client.performance.WorldShade.sync();}
    }

    /** The panel behind a name in the world. The name's own drawing left texture, blending and depth writing on; they are on again after. */
    public static void plate(int x,int y,int width){
        int opacity=NAMETAGS.get(5);
        if(opacity==0)return;
        int px=NAMETAGS.get(6),py=NAMETAGS.get(7);
        int left=x-px,right=x+width+px,top=y-py,bottom=y+8+py;
        int r=Math.min(NAMETAGS.get(8),Math.min(bottom-top,right-left)/2);
        int color=StudioColors.argb(NAMETAGS.get(4))&0xffffff|Math.round(opacity*2.55f)<<24;
        boolean faint=opacity<=10; // The game's alpha test drops anything fainter.
        GlStateManager.disableTexture();
        if(faint)GlStateManager.disableAlphaTest();
        GlStateManager.depthMask(false);
        Tesselator batch=Tesselator.getInstance();
        BufferBuilder out=batch.getBuffer();
        out.begin(GL11.GL_QUADS,DefaultVertexFormat.POSITION_COLOR);
        if(bottom-top>2*r)quad(out,left,top+r,right,bottom-r,color);
        for(int row=0;row<r;row++){
            double distance=r-row-.5;
            float inset=r-(float)Math.sqrt(r*r-distance*distance);
            quad(out,left+inset,top+row,right-inset,top+row+1,color);
            quad(out,left+inset,bottom-row-1,right-inset,bottom-row,color);
        }
        batch.end();
        GlStateManager.depthMask(true);
        if(faint)GlStateManager.enableAlphaTest();
        GlStateManager.enableTexture();
    }

    private static void quad(BufferBuilder out,float x,int y,float right,int bottom,int color){
        int r=color>>16&255,g=color>>8&255,b=color&255,a=color>>>24;
        out.vertex(x,y,0).color(r,g,b,a).nextVertex();out.vertex(x,bottom,0).color(r,g,b,a).nextVertex();
        out.vertex(right,bottom,0).color(r,g,b,a).nextVertex();out.vertex(right,y,0).color(r,g,b,a).nextVertex();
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
