package dev.goreclient.port1710.gui;

import dev.goreclient.port1710.studio.StudioConfig;
import dev.goreclient.port1710.studio.StudioConfig.Mod;
import dev.goreclient.port1710.studio.VanillaHudLayout;
import gg.gore.menu.Iron;
import net.minecraft.client.gui.screen.Screen;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.Display;

final class VanillaPlacementScreen extends Screen {
    private final Screen parent;
    private final String title;
    private final int group;
    private final Mod mod=Mod.VANILLA_HUD;
    private final int index;
    private int dx,dy,startX,startY;
    private boolean dragging;
    private int snap=1;
    private String notice="";
    VanillaPlacementScreen(Screen parent,int group,String title){
        this.parent=parent;this.group=group;this.title=title;
        index=group*VanillaHudLayout.STRIDE;
        dx=mod.get(index+1);dy=mod.get(index+2);
    }
    @Override public boolean shouldPauseGame(){return false;}
    private int clamp(int i,int n){
        StudioConfig.Field field=mod.fields[index+i];
        return Math.max(field.low,Math.min(field.high,n));
    }
    private boolean child(){return group>=4&&group<=VanillaHudLayout.MOUNT;}
    private float parentScale(){return child()?mod.get(7)/100f:1;}
    private int centerX(){
        float p=parentScale();
        return width/2+(child()?mod.get(5):0)+Math.round(p*(dx+(!child()?0:group<=5?-91:91)));
    }
    private int centerY(){
        if(group==VanillaHudLayout.BOSS)return 12+dy;
        if(group==VanillaHudLayout.TITLE)return height/2+dy;
        if(group==VanillaHudLayout.ACTION)return height-68+dy;
        int baseline=group==0?0:group==2?29:group==3?59:30;
        return height-baseline+(group<4?0:mod.get(6))+Math.round(parentScale()*(dy-(group==5||group==7?10:0)));
    }
    @Override public void render(int mx,int my,float delta){
        int pixelsX=Math.max(1,Display.getWidth()),pixelsY=Math.max(1,Display.getHeight());
        float u=Iron.unit(pixelsX,pixelsY),W=pixelsX/u,H=pixelsY/u,g=W/Math.max(1,width),v=H/Math.max(1,height);
        int x=centerX(),y=centerY();
        float scale=mod.get(index+3)/100f*parentScale();
        int w=Math.round((child()?81:group==3?106:182)*scale);
        int h=Math.round((group==0?22:group==1?19:10)*scale);
        int left=x-(!child()?w/2:group<=5?0:w);
        Iron.begin(pixelsX,pixelsY,u,u,0,0,1);
        try{
            Iron.shade(Iron.tint(Iron.NIGHT,.27f));
            float line=Math.max(1,Math.round(2*u))/u;
            Iron.fill(W/2-line/2,0,line,H,dragging&&dx==0?Iron.WIRE:Iron.INK&0xffffff|0x40000000);
            Iron.fill(0,H/2-line/2,W,line,Iron.INK&0xffffff|0x26000000);
            if(dragging&&dy==0)Iron.fill(0,y*v-line/2,W,line,Iron.WIRE);
            float bx=left*g,by=(y-h)*v,bw=w*g,bh=h*v;
            Iron.fill(bx,by,bw,bh,Iron.WASH&0xffffff|0x66000000);
            Iron.frame(bx-4,by-4,bw+8,bh+8,3,Iron.WIRE);
            Iron.flush();
            String name=title+"   "+dx+", "+dy;
            float nw=Iron.width(name,21,Iron.BOLD)+38,nx=Math.max(8,Math.min(W-8-nw,bx+(bw-nw)/2)),ny=by-62<150?by+bh+14:by-62;
            Iron.iron(Iron.PLATE,nx,ny,nw,46,14,true,0,.4f);
            Iron.center(name,nx,nw,ny+23,21,Iron.BOLD,Iron.LIT);
            String help=notice.isEmpty()?"Drag it, or use the arrow keys. Shift moves in steps of 10.":notice,keys="Enter saves    Home puts it back    Esc cancels";
            float ww=Math.max(Iron.width(help,21,Iron.BOLD),Iron.width(keys,19,Iron.THIN))+72,wx=(W-ww)/2;
            Iron.flush();
            Iron.iron(Iron.PLATE,wx,24,ww,92,18,false,0,.7f);
            Iron.center(help,wx,ww,54,21,Iron.BOLD,notice.isEmpty()?Iron.INK:Iron.WARN);
            Iron.center(keys,wx,ww,86,19,Iron.THIN,Iron.SOFT);
        }finally{Iron.end();}
        super.render(mx,my,delta);
    }
    @Override protected void mouseClicked(int x,int y,int b){
        if(b!=0)return;
        dragging=true;startX=x-Math.round(dx*parentScale());startY=y-Math.round(dy*parentScale());
    }
    @Override protected void mouseDragged(int x,int y,int b,long time){
        if(dragging&&b==0){
            dx=clamp(1,snapOffset(Math.round((x-startX)/parentScale()),snap));
            dy=clamp(2,snapOffset(Math.round((y-startY)/parentScale()),snap));
            notice="";
        }
    }
    @Override public void handleMouse(){
        snap=precisionAltHeld()?1:isShiftDown()?10:1;
        super.handleMouse();
    }
    static int snapOffset(int offset,int step){
        return step<=1?offset:Integer.signum(offset)*Math.round(Math.abs(offset)/(float)step)*step;
    }
    private static boolean precisionAltHeld(){
        return Keyboard.isKeyDown(Keyboard.KEY_LMENU)||Keyboard.isKeyDown(Keyboard.KEY_RMENU);
    }
    @Override protected void mouseReleased(int x,int y,int b){if(b==0)dragging=false;}
    @Override protected void keyPressed(char c,int key){
        int step=isShiftDown()?10:1;
        switch(key){
            case Keyboard.KEY_LEFT:dx=clamp(1,dx-step);break;
            case Keyboard.KEY_RIGHT:dx=clamp(1,dx+step);break;
            case Keyboard.KEY_UP:dy=clamp(2,dy-step);break;
            case Keyboard.KEY_DOWN:dy=clamp(2,dy+step);break;
            case Keyboard.KEY_HOME:dx=0;dy=0;notice="";break;
            case Keyboard.KEY_RETURN: case Keyboard.KEY_NUMPADENTER:
                int oldX=mod.get(index+1),oldY=mod.get(index+2);
                mod.fields[index+1].value=dx;mod.fields[index+2].value=dy;
                if(StudioConfig.save())minecraft.openScreen(parent);
                else{
                    mod.fields[index+1].value=oldX;mod.fields[index+2].value=oldY;
                    notice="Could not save this placement. No position changed.";
                }
                break;
            case Keyboard.KEY_ESCAPE:minecraft.openScreen(parent);break;
        }
    }
}
