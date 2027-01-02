package dev.goreclient.port1710.studio;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
import net.minecraft.client.render.Window;
import dev.goreclient.port1710.adapter.LegacyGuiGl;

/** Scale about the element's vanilla baseline. Coordinates use scaled GUI pixels. */
public final class VanillaHudLayout {
    public static final int HOTBAR=0, STATUS=1, XP=2, NAME=3, STRIDE=4;
    public static final int HEALTH=4, ARMOR=5, FOOD=6, AIR=7, MOUNT=8, ACTION=9, TITLE=10, BOSS=11, COUNT=12;

    // The vanilla icons sheet uses separate rows for hunger and air. Mount
    // hearts share the armor row and start beyond the three armor sprites.
    public static int statusKind(int u,int v,int width,int height){
        if(width!=9||height!=9)return -1;
        switch(v){
            case 0: case 45: return HEALTH;
            case 9: return u>=52?MOUNT:ARMOR;
            case 18: return AIR;
            case 27: return FOOD;
            default: return -1;
        }
    }

    public static boolean custom(int group){
        if(group<HEALTH)return false;
        int i=group*STRIDE;
        Mod m=Mod.VANILLA_HUD;
        return m.get(i+1)!=0||m.get(i+2)!=0||m.get(i+3)!=100;
    }

    public static int iconX(int group,int x,Window window){
        if(group<HEALTH||Mod.VANILLA_HUD.get(COUNT*STRIDE+group-HEALTH)==0)return x;
        int left=window.getWidth()/2+(group<=ARMOR?-91:10);
        return 2*left+72-x;
    }
    private VanillaHudLayout(){}

    public static boolean visible(int group){
        return (!Mod.VANILLA_HUD.enabled||Mod.VANILLA_HUD.get(group*STRIDE)!=0)&&!dev.goreclient.port1710.clips.Replay.hidesBar(group);
    }

    public static boolean begin(int group,Window window){
        Mod m=Mod.VANILLA_HUD;
        if(!m.enabled)return false;
        int first=group*STRIDE;
        int dx=m.get(first+1),dy=m.get(first+2);
        float scale=m.get(first+3)/100f;
        if(dx==0&&dy==0&&scale==1f)return false;
        int baseline=group==HOTBAR?0:group==XP?29:group==STATUS?30:59;
        float x=window.getWidth()/2,y=window.getHeight()-baseline;
        if(group==ACTION)y=window.getHeight()-68;
        else if(group==TITLE)y=window.getHeight()/2;
        else if(group==BOSS)y=12;
        else if(group>=HEALTH){
            x+=group<=ARMOR?-91:91;
            y=window.getHeight()-(group==ARMOR||group==AIR?40:30);
        }
        LegacyGuiGl.pushMatrix();
        LegacyGuiGl.translatef(dx+x*(1-scale),dy+y*(1-scale),0);
        LegacyGuiGl.scalef(scale,scale,1);
        return true;
    }

    public static void end(boolean pushed){
        if(pushed)LegacyGuiGl.popMatrix();
    }
}
