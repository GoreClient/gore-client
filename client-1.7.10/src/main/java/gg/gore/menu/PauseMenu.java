package gg.gore.menu;

import dev.goreclient.port1710.studio.StudioConfig;
import gg.gore.menu.mixin.ButtonSize;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.render.Window;
import org.lwjgl.input.Mouse;

/**
 * The Esc menu: the game's own buttons, moved into one column and drawn in iron. The game still handles every click, so
 * what the buttons do, and what other mods do with them, stays as it was.
 */
public final class PauseMenu {
    private static final int BACK=4,LEAVE=1,OPTIONS=0,LAN=7,AWARDS=5,STATS=6;
    /** In design pixels. */
    static final float WIDE=460,ROW=56,GAP=10,MARK=120,UNDER=26;

    private final Minecraft game;
    private final Screen parent;
    private final List<ButtonWidget[]> rows=new ArrayList<>();
    /** Buttons of other mods with their own look. They stay where they are. */
    private final List<ButtonWidget> foreign=new ArrayList<>();
    private final Forge forge=new Forge();
    private final long opened=System.nanoTime();
    private boolean held;

    /** Null when the game's own menu has to stay. */
    public static PauseMenu create(Minecraft game,Screen parent,List<?> vanilla){
        if(Boolean.getBoolean("gore.menu.vanilla"))return null;
        ButtonWidget[] known=new ButtonWidget[8];
        List<ButtonWidget> extra=new ArrayList<>(),foreign=new ArrayList<>();
        for(Object item:vanilla){
            if(!(item instanceof ButtonWidget))continue;
            ButtonWidget b=(ButtonWidget)item;
            boolean plain=b.getClass()==ButtonWidget.class;
            if(plain&&b.id>=0&&b.id<known.length&&b.id!=2&&b.id!=3&&known[b.id]==null)known[b.id]=b;
            else if(plain&&b.getWidth()>=60)extra.add(b);
            else foreign.add(b);
        }
        return known[BACK]==null||known[LEAVE]==null?null:new PauseMenu(game,parent,known,extra,foreign);
    }
    private PauseMenu(Minecraft game,Screen parent,ButtonWidget[] known,List<ButtonWidget> extra,List<ButtonWidget> foreign){
        this.game=game;this.parent=parent;this.foreign.addAll(foreign);
        row(known[BACK],null);
        row(known[AWARDS],known[STATS]);
        row(known[OPTIONS],known[LAN]);
        for(int i=0;i<extra.size();i+=2)row(extra.get(i),i+1<extra.size()?extra.get(i+1):null);
        row(known[LEAVE],null);
    }
    private void row(ButtonWidget a,ButtonWidget b){
        if(a==null){a=b;b=null;}
        if(a!=null)rows.add(b==null?new ButtonWidget[]{a}:new ButtonWidget[]{a,b});
    }

    /** Top of the mark, top of the first row, and the step from row to row, for a window this high in design pixels. The buttons
     * stand in the middle of the window, with the mark above them; a low window moves them down as far as the mark needs. */
    static float[] column(int rows,float high){
        float step=Math.min(ROW+GAP,(high-MARK-UNDER-40)/rows),first=Math.max(16+MARK+UNDER,(high-rows*step+GAP)/2);
        return new float[]{first-MARK-UNDER,first,step};
    }

    /** x, y: the mouse in the game's own units. */
    public void render(int x,int y){
        int pw=Math.max(1,game.width),ph=Math.max(1,game.height);
        float u=Iron.unit(pw,ph),W=pw/u,H=ph/u,g=scale()/u;
        boolean calm=StudioConfig.reducedMotion;
        long now=System.nanoTime();
        float t=calm?1:Math.min(1,(now-opened)/130e6f),z=1-(1-t)*(1-t)*(1-t);
        float mx=(x+.5f)*g,my=(y+.5f)*g;
        boolean down=Mouse.isCreated()&&Mouse.isButtonDown(0);
        if(down&&!held)forge.tap(mx,my);
        held=down;
        float[] at=column(rows.size(),H);
        float left=(W-WIDE)/2,half=(WIDE-GAP)/2;
        for(int i=0;i<rows.size();i++){
            ButtonWidget[] row=rows.get(i);
            float top=at[1]+i*at[2];
            for(int k=0;k<row.length;k++){
                float from=left+k*(half+GAP);
                put(row[k],from,top,from+(row.length==1?WIDE:half),top+at[2]-GAP,g);
            }
        }
        forge.frame(now,mx,my,down,calm);
        Iron.begin(pw,ph,u,u,0,0,z);
        try{
            Iron.shade(Iron.tint(Iron.NIGHT,.55f));
            forge.mark((W-MARK*229/360)/2,at[0],MARK,true);
            for(int i=0;i<rows.size();i++)for(ButtonWidget b:rows.get(i))if(b.visible)draw(b,i==0,x,y,g);
            forge.done();
        }finally{Iron.end();}
        for(ButtonWidget b:foreign)b.render(game,x,y);
    }
    /** Real pixels in one of the game's units. */
    private float scale(){return new Window(game,game.width,game.height).getScale();}
    /** Moves the real button to where it is drawn, on the game's coarser grid. */
    private static void put(ButtonWidget b,float x0,float y0,float x1,float y1,float g){
        b.x=Math.round(x0/g);b.y=Math.round(y0/g);
        ((ButtonSize)b).gore$width(Math.round(x1/g)-b.x);
        ((ButtonSize)b).gore$height(Math.round(y1/g)-b.y);
    }
    private void draw(ButtonWidget b,boolean first,int mx,int my,float g){
        int high=((ButtonSize)b).gore$height();
        float x=b.x*g,y=b.y*g,w=b.getWidth()*g,h=high*g;
        boolean hot=b.active&&mx>=b.x&&my>=b.y&&mx<b.x+b.getWidth()&&my<b.y+high;
        String word=WoodLayout.label(b.message,"","");
        float size=Math.min(24,24*(w-36)/Math.max(1,Iron.width(word,24,Iron.BOLD)));
        if(size<16){size=16;word=Iron.fit(word,w-28,size,Iron.BOLD);}
        if(b.active)forge.key("b"+b.id+word,word,x,y,w,h,size,first,hot);
        else{
            forge.slot("b"+b.id+word,x,y,w,h,14,true,false);
            Iron.center(word,x+6,w-12,y+h/2,size,Iron.BOLD,Iron.DIM);
        }
    }
}
