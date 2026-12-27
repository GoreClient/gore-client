package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioColors;
import dev.goreclient.port1710.studio.StudioInput;
import dev.goreclient.port1710.studio.StudioConfig.Mod;
import net.minecraft.client.gui.GameGui;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.scoreboard.ScoreboardObjective;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(GameGui.class)
abstract class Sidebar {
    @Shadow private void renderSidebarObjective(ScoreboardObjective objective,int width,int height,TextRenderer font) {
        throw new AssertionError();
    }

    @Redirect(method="render(FZII)V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/GameGui;renderSidebarObjective(Lnet/minecraft/scoreboard/ScoreboardObjective;IILnet/minecraft/client/render/TextRenderer;)V"), require=1,allow=1)
    private void gore1710$board(GameGui instance,ScoreboardObjective objective,int width,int height,TextRenderer font) {
        if(!StudioInput.showScoreboardHud())return;
        if(!Mod.BOARD.enabled) {renderSidebarObjective(objective,width,height,font);return;}
        float ratio=Mod.BOARD.get(0)*.01f;
        GL11.glPushMatrix();
        try {
            GL11.glTranslatef(Mod.BOARD.get(1),Mod.BOARD.get(2),0);
            GL11.glScalef(ratio,ratio,1f);
            renderSidebarObjective(objective,Math.round(width/ratio),Math.round(height/ratio),font);
        }finally{GL11.glPopMatrix();}
    }

    @ModifyArg(method="renderSidebarObjective(Lnet/minecraft/scoreboard/ScoreboardObjective;IILnet/minecraft/client/render/TextRenderer;)V",
        at=@At(value="INVOKE",target="Lnet/minecraft/client/gui/GameGui;fill(IIIII)V"),index=4,require=3,allow=3)
    private int gore1710$back(int original){
        if(!Mod.BOARD.enabled)return original;
        int alpha=Math.min(255,(original>>>24)*Mod.BOARD.get(3)/32);
        return alpha<<24 | StudioColors.argb(Mod.BOARD.get(5))&0xffffff;
    }

    @Unique private int gore1710$line(TextRenderer text,String value,int x,int y,int color,int part) {
        if(!Mod.BOARD.enabled)return text.draw(value,x,y,color);
        if((part==1 && Mod.BOARD.get(4)!=0)||(part==2 && Mod.BOARD.get(6)==0))return x;
        int shade=StudioColors.tintText(color,Mod.BOARD.get(8));
        return Mod.BOARD.get(7)!=0?text.drawWithShadow(value,x,y,shade):text.draw(value,x,y,shade);
    }

    @Redirect(method="renderSidebarObjective(Lnet/minecraft/scoreboard/ScoreboardObjective;IILnet/minecraft/client/render/TextRenderer;)V",
        at=@At(value="INVOKE",target="Lnet/minecraft/client/render/TextRenderer;draw(Ljava/lang/String;III)I",ordinal=0),
        require=1,allow=1)
    private int gore1710$boardName(TextRenderer font,String value,int x,int y,int color) {
        return gore1710$line(font,value,x,y,color,0);
    }

    @Redirect(method="renderSidebarObjective(Lnet/minecraft/scoreboard/ScoreboardObjective;IILnet/minecraft/client/render/TextRenderer;)V",
        at=@At(value="INVOKE",target="Lnet/minecraft/client/render/TextRenderer;draw(Ljava/lang/String;III)I",ordinal=1),
        require=1,allow=1)
    private int gore1710$boardScore(TextRenderer font,String value,int x,int y,int color) {
        return gore1710$line(font,value,x,y,color,1);
    }

    @Redirect(method="renderSidebarObjective(Lnet/minecraft/scoreboard/ScoreboardObjective;IILnet/minecraft/client/render/TextRenderer;)V",
        at=@At(value="INVOKE",target="Lnet/minecraft/client/render/TextRenderer;draw(Ljava/lang/String;III)I",ordinal=2),
        require=1,allow=1)
    private int gore1710$boardTitle(TextRenderer font,String value,int x,int y,int color) {
        return gore1710$line(font,value,x,y,color,2);
    }
}
