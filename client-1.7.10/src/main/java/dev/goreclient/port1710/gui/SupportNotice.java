package dev.goreclient.port1710.gui;

import dev.goreclient.port1710.party.SupportInfo;
import gg.gore.menu.GoreTitle;
import gg.gore.menu.Iron;
import net.minecraft.client.gui.screen.Screen;

/** Shown once on the main menu, before anything about this PC is sent. Escape means: ask me next time. */
public final class SupportNotice extends IronScreen {
    private static final String[] SENT={
        "Your Minecraft name and ID",
        "Your game version, mods and video settings",
        "Your PC: graphics card, processor, memory, Windows and screen",
        "Your last crash report, if there is one"};
    private static boolean shown;
    private final Screen parent;

    private SupportNotice(Screen parent){this.parent=parent;ww=820;}
    /** @return the notice when it is due, otherwise null */
    public static Screen due(Screen title){
        if(shown||!SupportInfo.asks())return null;
        shown=true;
        return new SupportNotice(title);
    }
    @Override float wh(){return 570;}
    @Override void back(){minecraft.openScreen(parent);}
    @Override void before(){if(minecraft.world==null)GoreTitle.backdrop(minecraft);}
    private void choose(boolean on){SupportInfo.choose(on);back();}
    @Override void paint(){
        dim(.38f);
        shell("Support info",0,0,0,0,false);
        float x=wx+36,y=wy+122,w=ww-72;
        Iron.lines("When you start the game, Gore Client now sends this to the Gore staff so they can help when something breaks:",x,y,w,22,30,Iron.BOLD,Iron.INK,2);
        y+=74;
        for(String line:SENT){
            Iron.fill(x+4,y-4,8,8,Iron.LIT);
            Iron.text(line,x+28,y,21,Iron.THIN,Iron.LABEL);
            y+=34;
        }
        y+=14;
        Iron.lines("Only staff can see it. Your IP address, chat and files are not saved. It is deleted 30 days after you last played.",x,y,w,20,27,Iron.THIN,Iron.SOFT,2);
        y+=62;
        Iron.lines("You can turn it off any time: Right Shift, then Controls. That also deletes it.",x,y,w,20,27,Iron.THIN,Iron.SOFT,2);
        float by=wy+wh-30-56;
        button("ok","OK",x,by,180,56,21,true,()->choose(true));
        button("off","Turn it off",x+194,by,200,56,21,false,()->choose(false));
    }
}
