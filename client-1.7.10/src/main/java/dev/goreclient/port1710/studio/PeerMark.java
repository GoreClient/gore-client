package dev.goreclient.port1710.studio;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resource.Identifier;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;

/** Draw only in the caller's already-established name/Tab space. */
public final class PeerMark {
    private PeerMark(){}

    // Set only during the render-thread name call, never the separate scoreboard row.
    public static String ownLine;
    public static net.minecraft.entity.Entity scope;
    public static boolean styled(net.minecraft.entity.Entity actor) {
        return StudioConfig.Mod.NAMETAGS.enabled && scope!=null && scope==actor;
    }
    public static boolean showBadge() {
        return !StudioConfig.Mod.NAMETAGS.enabled || StudioConfig.Mod.NAMETAGS.get(11)!=0;
    }
    /** In the tab list. */
    public static void draw(Minecraft game,int x,int y,int size){draw(game,x,y,size,false);}
    /** In the world the mark is as solid as the letters: what is drawn later (glass, water) must neither cover it from behind
     *  nor be cut out around its clear corners. */
    public static void draw(Minecraft game,int x,int y,int size,boolean world){
        if(game==null)return;
        Identifier art=PortArt.LOGO.resolve();
        if(art==null)return;
        // A layer before us can leave the lightmap selected.
        int active=GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        if(active!=GL13.GL_TEXTURE0)GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glPushAttrib(GL11.GL_TEXTURE_BIT|GL11.GL_ENABLE_BIT|GL11.GL_COLOR_BUFFER_BIT|GL11.GL_CURRENT_BIT|GL11.GL_DEPTH_BUFFER_BIT);
        try{
            if(world){   // always fully lit: the light of the place would turn the mark black at night
                GL13.glActiveTexture(GL13.GL_TEXTURE1);GL11.glDisable(GL11.GL_TEXTURE_2D);GL13.glActiveTexture(GL13.GL_TEXTURE0);
            }
            game.getTextureManager().bind(art);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV,GL11.GL_TEXTURE_ENV_MODE,GL11.GL_MODULATE);
            GL11.glEnable(GL11.GL_BLEND);
            if(world){GL11.glEnable(GL11.GL_ALPHA_TEST);GL11.glAlphaFunc(GL11.GL_GREATER,.1f);GL11.glDepthMask(true);}
            else GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA,GL11.GL_ONE_MINUS_SRC_ALPHA,GL11.GL_ONE,GL11.GL_ZERO);
            GL11.glColor4f(1,1,1,1);
            dev.goreclient.port1710.performance.WorldShade.sync();
            GL11.glBegin(GL11.GL_QUADS);
            GL11.glTexCoord2f(0,0); GL11.glVertex3f(x,y,0);
            GL11.glTexCoord2f(0,1); GL11.glVertex3f(x,y+size,0);
            GL11.glTexCoord2f(1,1); GL11.glVertex3f(x+size,y+size,0);
            GL11.glTexCoord2f(1,0); GL11.glVertex3f(x+size,y,0);
            GL11.glEnd();
        }finally{
            GL11.glPopAttrib();
            dev.goreclient.port1710.performance.WorldShade.sync();
            if(active!=GL13.GL_TEXTURE0)GL13.glActiveTexture(active);
        }
    }
}
