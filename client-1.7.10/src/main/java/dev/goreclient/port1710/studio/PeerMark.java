package dev.goreclient.port1710.studio;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resource.Identifier;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;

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
    public static void draw(Minecraft game,int x,int y,int size){
        if(game==null||GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE)!=GL13.GL_TEXTURE0)return;
        Identifier art=PortArt.LOGO.resolve();
        if(art==null)return;
        GL11.glPushAttrib(GL11.GL_TEXTURE_BIT|GL11.GL_ENABLE_BIT|GL11.GL_COLOR_BUFFER_BIT|GL11.GL_CURRENT_BIT);
        try{
            game.getTextureManager().bind(art);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA,GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glColor4f(1,1,1,1);
            GL11.glBegin(GL11.GL_QUADS);
            GL11.glTexCoord2f(0,0); GL11.glVertex3f(x,y,0);
            GL11.glTexCoord2f(0,1); GL11.glVertex3f(x,y+size,0);
            GL11.glTexCoord2f(1,1); GL11.glVertex3f(x+size,y+size,0);
            GL11.glTexCoord2f(1,0); GL11.glVertex3f(x+size,y,0);
            GL11.glEnd();
        }finally{GL11.glPopAttrib();}
    }
}
