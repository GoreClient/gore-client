package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioColors;
import dev.goreclient.port1710.studio.GoreCloudCosmetics;
import dev.goreclient.port1710.studio.PeerMark;
import dev.goreclient.port1710.studio.StudioConfig.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GameGui;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.client.render.TextRenderer;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

/** 1.7.10 draws the tab list inline, not in 1.8's PlayerTabOverlay. Scope every
 * transform to one quad or string and leave the other HUD calls untouched. */
@Mixin(GameGui.class)
abstract class TabPanel {
    @Unique private float gore1710$origin;
    @Unique private int gore1710$lastPing;
    @Unique private int gore1710$rowRight;
    @Unique private String gore1710$rawName;
    @Unique private void gore1710$push() {
        float scale=Mod.TAB.get(0)/100f;
        GL11.glPushMatrix();
        GL11.glTranslatef(gore1710$origin*(1-scale),10f*(1-scale),0);
        GL11.glScalef(scale,scale,1f);
    }
    @Unique private void gore1710$panel(int left,int top,int right,int bottom,int original) {
        if(!Mod.TAB.enabled){GuiElement.fill(left,top,right,bottom,original);return;}
        int alpha=Math.min(255,(original>>>24)*Mod.TAB.get(1)/45);
        int color=alpha<<24|StudioColors.argb(Mod.TAB.get(2))&0xffffff;
        gore1710$push();
        try{GuiElement.fill(left,top,right,bottom,color);}
        finally{GL11.glPopMatrix();}
    }
    @Redirect(method="render(FZII)V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/GameGui;fill(IIIII)V",ordinal=1),require=1,allow=1)
    private void gore1710$canvas(int left,int top,int right,int bottom,int color) {
        gore1710$origin=(left+right)*.5f;
        gore1710$panel(left,top,right,bottom,color);
    }
    @Redirect(method="render(FZII)V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/GameGui;fill(IIIII)V",ordinal=2),require=1,allow=1)
    private void gore1710$row(int left,int top,int right,int bottom,int color) {
        gore1710$rowRight=right;
        gore1710$rawName=null;
        gore1710$panel(left,top,right,bottom,color);
    }

    @Redirect(method="render(FZII)V",at=@At(value="FIELD",
        target="Lnet/minecraft/client/network/PlayerInfo;name:Ljava/lang/String;",ordinal=0),require=1,allow=1)
    private String gore1710$recordRawName(PlayerInfo row){return gore1710$rawName=row.name;}

    @Unique private int gore1710$listText(TextRenderer font,String text,int x,int y,int color) {
        if(!Mod.TAB.enabled)return font.drawWithShadow(text,x,y,color);
        int shade=StudioColors.tintText(color,Mod.TAB.get(9));
        gore1710$push();
        try{return Mod.TAB.get(8)==0?font.draw(text,x,y,shade):font.drawWithShadow(text,x,y,shade);}
        finally{GL11.glPopMatrix();}
    }
    @Redirect(method="render(FZII)V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/render/TextRenderer;drawWithShadow(Ljava/lang/String;III)I",ordinal=7),require=1,allow=1)
    private int gore1710$name(TextRenderer font,String text,int x,int y,int color) {
        String name=gore1710$rawName;gore1710$rawName=null;
        Minecraft game=Minecraft.getInstance();
        if(PeerMark.showBadge()&&text!=null&&GoreCloudCosmetics.tabBadge(game,name,text)){
            if(Mod.TAB.enabled){
                gore1710$push();
                try{PeerMark.draw(game,x,y,8);}finally{GL11.glPopMatrix();}
            }else PeerMark.draw(game,x,y,8);
            x+=10;
            // Full servers have narrow columns. The name is made narrower there, so it stays clear of the ping and the score.
            int width=font.getWidth(text),room=gore1710$rowRight-(game.world.getScoreboard().getDisplayObjective(0)==null?13:26)-x;
            if(width>room&&room>0){
                float narrow=room/(float)width;
                GL11.glPushMatrix();
                try{
                    if(Mod.TAB.enabled)gore1710$push();
                    try{
                        GL11.glTranslatef(x,0,0);GL11.glScalef(narrow,1f,1f);
                        if(!Mod.TAB.enabled)return font.drawWithShadow(text,0,y,color);
                        int shade=StudioColors.tintText(color,Mod.TAB.get(9));
                        return Mod.TAB.get(8)==0?font.draw(text,0,y,shade):font.drawWithShadow(text,0,y,shade);
                    }finally{if(Mod.TAB.enabled)GL11.glPopMatrix();}
                }finally{GL11.glPopMatrix();}
            }
        }
        return gore1710$listText(font,text,x,y,color);
    }
    @Redirect(method="render(FZII)V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/render/TextRenderer;drawWithShadow(Ljava/lang/String;III)I",ordinal=8),require=1,allow=1)
    private int gore1710$score(TextRenderer font,String text,int x,int y,int color) {
        return gore1710$listText(font,text,x,y,color);
    }
    @Redirect(method="render(FZII)V",at=@At(value="FIELD",
        target="Lnet/minecraft/client/network/PlayerInfo;ping:I",ordinal=0),require=1,allow=1)
    private int gore1710$record(PlayerInfo info) {return gore1710$lastPing=info.ping;}

    @Redirect(method="render(FZII)V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/GameGui;drawTexture(IIIIII)V",ordinal=7),require=1,allow=1)
    private void gore1710$ping(GameGui gui,int x,int y,int u,int v,int w,int h) {
        if(!Mod.TAB.enabled){gui.drawTexture(x,y,u,v,w,h);return;}
        if(Mod.TAB.get(4)==0)return;
        gore1710$push();
        try {
            if(Mod.TAB.get(3)==0){gui.drawTexture(x,y,u,v,w,h);return;}
            int latency=gore1710$lastPing;
            String text=latency<0?"-":Integer.toString(Math.min(9999,latency));
            TextRenderer font=Minecraft.getInstance().textRenderer;
            float size=Math.min(.8f,w/(float)Math.max(1,font.getWidth(text)));
            GL11.glTranslatef(x,y,0);
            GL11.glScalef(size,size,1f);
            GL11.glPushAttrib(GL11.GL_TEXTURE_BIT|GL11.GL_ENABLE_BIT|GL11.GL_CURRENT_BIT|GL11.GL_COLOR_BUFFER_BIT);
            try{
                int shade=StudioColors.argb(Mod.TAB.get(9));
                if(Mod.TAB.get(8)!=0)font.drawWithShadow(text,0,0,shade);
                else font.draw(text,0,0,shade);
            }finally{GL11.glPopAttrib();}
        }finally{GL11.glPopMatrix();}
    }
}
