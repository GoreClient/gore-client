package dev.goreclient.port1710.gui;

import dev.goreclient.port1710.studio.Crosshairs;
import dev.goreclient.port1710.studio.StudioConfig;
import dev.goreclient.port1710.studio.StudioConfig.Mod;
import gg.gore.menu.Iron;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.Display;

/** Paints a crosshair, one pixel at a time. */
final class CrosshairCanvas extends IronScreen {
    private static final int SIDE=15,CUSTOM=21;
    private final StudioScreen parent;
    private final Scroll options=new Scroll();
    private float gridX,gridY,cell;
    /** The button that paints now, or -1, and the pixel it was over last. */
    private int stroke=-1,last=-1;
    CrosshairCanvas(StudioScreen parent){this.parent=parent;}

    private void set(int index,int value){Mod.CROSSHAIR.fields[index].value=value;}
    private void done(){finish();pickNothing();parent.returnFromCrosshair(this);}
    private void wipe(){last=-1;stroke=-1;Arrays.fill(StudioConfig.pixels,false);set(0,CUSTOM);StudioConfig.save();}
    private void finish(){
        boolean painted=stroke>=0;
        stroke=-1;last=-1;
        if(painted)StudioConfig.save();
    }
    @Override void release(){finish();super.release();}
    @Override void back(){
        if(picking()){pickNothing();return;}
        done();
    }
    @Override boolean typed(char ch,int key){
        if(key==Keyboard.KEY_R){wipe();return true;}
        if(enter(key)&&focus==null){done();return true;}
        return false;
    }
    private int pixel(float x,float y){
        if(cell<=0||x<gridX||y<gridY||x>=gridX+SIDE*cell||y>=gridY+SIDE*cell)return -1;
        return Math.min(SIDE-1,(int)((y-gridY)/cell))*SIDE+Math.min(SIDE-1,(int)((x-gridX)/cell));
    }
    @Override boolean clicked(float x,float y,int button){
        if(button>1||pixel(x,y)<0)return false;
        finish();type(null);focus=null;
        stroke=button;
        set(0,CUSTOM);
        stroke(x,y);
        return true;
    }
    private void stroke(float x,float y){
        int to=pixel(x,y);
        if(to<0){last=-1;return;}
        if(last<0)StudioConfig.pixels[to]=stroke==0;else line(last,to);
        last=to;
    }
    private void line(int from,int to){
        int x=from%SIDE,y=from/SIDE,tx=to%SIDE,ty=to/SIDE;
        int dx=Math.abs(tx-x),dy=-Math.abs(ty-y),sx=x<tx?1:-1,sy=y<ty?1:-1,error=dx+dy;
        while(true){
            StudioConfig.pixels[y*SIDE+x]=stroke==0;
            if(x==tx&&y==ty)break;
            int twice=2*error;
            if(twice>=dy){error+=dy;x+=sx;}
            if(twice<=dx){error+=dx;y+=sy;}
        }
    }
    @Override void paint(){
        if(stroke>=0){
            if(!Display.isActive()||!Mouse.isButtonDown(stroke))finish();else stroke(forge.mx,forge.my);
        }
        dim(.38f);
        boolean world=minecraft.world!=null;
        float x=wx+28,top=wy+118,bottom=wy+wh-26,room=bottom-top;
        cell=(float)Math.floor(Math.min(42,room/SIDE)*u)/u;
        if(cell*u<1)cell=1/u;
        float side=cell*SIDE,left=ww-56-side-28,ph=Math.min(190,room*.32f);
        gridX=wx+ww-28-side;gridY=Math.round((top+(room-side)/2)*u)/u;
        shell("Crosshair",world?x:0,world?top:0,world?left:0,world?ph:0,false);
        close(this::done);

        if(!world)Iron.iron(Iron.SLOT,x,top,left,ph,22,false,0,.2f);
        // At the size it has in the game, also while another shape is chosen.
        live(x+3,top+3,left-6,ph-6,()->Crosshairs.previewCustom(0,0));
        if(world)Iron.iron(Iron.RIM,x,top,left,ph,22,false,0,.2f);

        Mod mod=Mod.CROSSHAIR;
        List<Row> rows=new ArrayList<>();
        color(rows,"tint","Color",mod.get(8)==1?"Not used while Vanilla blending is on":"",mod.get(5),v->set(5,v));
        rows.add(slider("opacity","Opacity","",mod.fields[4].low,mod.fields[4].high,mod.fields[4].step,mod.get(4),mod.get(4)+"%",v->set(4,v)));
        rows.add(toggle("outline","Outline","",mod.get(6)==1,()->{set(6,1-mod.get(6));StudioConfig.save();}));
        rows.add(toggle("dot","Dot","",mod.get(7)==1,()->{set(7,1-mod.get(7));StudioConfig.save();}));
        float ry=top+ph+14,ky=bottom-54,w=left-16;
        float at=open(options,x,ry,w,ky-16-ry,height(rows,w)+4)+2;
        paint(rows,x,at,w);
        shut(x+left-14);
        float kx=x;
        kx+=word("done",StudioConfig.notice().isEmpty()?"Done":"Try to save again",kx,ky,52,true,this::done)+10;
        kx+=word("clear","Clear",kx,ky,52,false,this::wipe)+10;
        if(mod.get(0)!=CUSTOM)word("use","Use this one",kx,ky,52,false,()->{set(0,CUSTOM);StudioConfig.save();});

        Iron.flush();
        Iron.iron(Iron.SLOT,gridX-12,gridY-12,side+24,side+24,18,true,0,.5f);
        int hot=dragging()||pixel(forge.mx,forge.my)<0?-1:pixel(forge.mx,forge.my);
        float gap=Math.max(1,Math.round(2*u))/u;
        for(int i=0;i<SIDE*SIDE;i++){
            int px=i%SIDE,py=i/SIDE;
            boolean on=StudioConfig.pixels[i];
            int color=i==hot?on?Iron.CELL_OFF:Iron.CELL_HOT:on?Iron.INK:px==7&&py==7?Iron.CELL_MIDDLE:px==7||py==7?Iron.CELL_LINE:Iron.CELL;
            Iron.fill(gridX+px*cell,gridY+py*cell,cell-gap,cell-gap,color);
        }
        if(hot>=0&&stroke<0)forge.tip("Left paints, right erases",gridX+side/2,bottom+2,wx+8,wx+ww-8);
    }
}
