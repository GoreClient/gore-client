package dev.goreclient.port1710.gui;

import dev.goreclient.port1710.studio.StudioColors;
import dev.goreclient.port1710.studio.StudioConfig;
import gg.gore.menu.Forge;
import gg.gore.menu.Iron;
import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.render.Window;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.GL11;

/**
 * What all of Gore's menus share: size, mouse, keyboard, lists that glide, and rows with settings.
 * Everything is in design pixels (1920 x 1080 for the whole window), {@link #u} real pixels each. The screen draws itself new
 * each frame and says with {@link #hit} what can be clicked.
 */
abstract class IronScreen extends Screen {
    /** Something that follows the mouse while the button is down. */
    interface Drag{void to(float x,float y);default void end(){}}
    final class Hit {
        final String key;
        final float x,y,w,h;
        final Runnable run;
        final Scroll area;
        /** Right click or Enter. */
        Runnable alt;
        Drag drag;
        IntConsumer nudge;
        StudioTextInput input;
        float cut=14;
        boolean duo=true,quiet;
        Hit(String key,float x,float y,float w,float h,Runnable run){
            this.key=key;this.x=x;this.y=y;this.w=w;this.h=h;this.run=run;area=IronScreen.this.area;
        }
        Hit alt(Runnable alt){this.alt=alt;return this;}
        Hit drag(Drag drag){this.drag=drag;return this;}
        Hit nudge(IntConsumer nudge){this.nudge=nudge;return this;}
        Hit shape(float cut,boolean duo){this.cut=cut;this.duo=duo;return this;}
        /** Only for the mouse. */
        Hit quiet(){quiet=true;return this;}
        boolean contains(float a,float b){return in(a,b,x,y,w,h)&&(area==null||in(a,b,area.x,area.y,area.w,area.h));}
    }
    static final class Scroll {
        float x,y,w,h,limit,pos,target,step=120;
        private float from;
        private long at;
        void set(float to){pos=target=from=to;}
        void glide(float to,long now){
            to=Math.max(0,Math.min(limit,to));
            if(StudioConfig.reducedMotion){set(to);return;}
            if(to==target)return;
            from=pos;target=to;at=now;
        }
        private void advance(long now){
            if(pos!=target){
                float t=Math.min(1,Math.max(0,(now-at)/170e6f));
                pos=t>=1?target:from+(target-from)*(1-(1-t)*(1-t)*(1-t));
            }
            if(target>limit)set(limit);
        }
    }
    private static boolean in(float a,float b,float x,float y,float w,float h){return a>=x&&a<x+w&&b>=y&&b<y+h;}
    private static long painted;

    final Forge forge=new Forge();
    /** Real pixels in one design pixel, and GUI units in one design pixel. */
    float u=1,gui=1;
    int pixelsX=1,pixelsY=1;
    /** The whole game window, and this menu's window in it. */
    float W=1920,H=1080,wx,wy,ww=1256,wh=800;
    long now;
    /** Where the keyboard is, by the name of the part. */
    String focus;
    Scroll area;
    private final List<Hit> hits=new ArrayList<>();
    private Scroll list,pull;
    private float pullY;
    private boolean valid,down,covered,exact;
    private long opened=Long.MIN_VALUE;
    private int eventX,eventY;
    private Drag drag;
    private String dragKey,pressed;
    private StudioTextInput typing;
    private String said="";
    private long saidAt;

    // ---- for the screens

    /** Everything drawn by the game itself, before the menu. No Iron calls yet. Also the place to look up pictures. */
    void before(){}
    abstract void paint();
    /** Escape. */
    abstract void back();
    /** A mouse button, before anything else sees it. */
    boolean clicked(float x,float y,int button){return false;}
    /** A key, before anything else sees it, but after a line that is being typed in. */
    boolean typed(char ch,int key){return false;}

    @Override public boolean shouldPauseGame(){return false;}
    @Override public void init(){release();valid=false;}
    @Override public void removed(){release();}
    @Override public void tick(){
        if((drag!=null||down)&&(!Display.isActive()||!Mouse.isCreated()||!Mouse.isButtonDown(0)))release();
        if(typing!=null)typing.tick();
    }
    /** Lets go of everything, and keeps what was changed. */
    void release(){
        Drag was=drag;
        drag=null;dragKey=null;pressed=null;pull=null;down=false;
        if(was!=null)was.end();
    }
    /** What is on screen is about to change: nothing can be clicked until it is drawn. */
    void stale(){valid=false;pressed=null;}
    void say(String text){said=text;saidAt=System.nanoTime();}
    static boolean calm(){return StudioConfig.reducedMotion;}
    boolean held(String key){return key.equals(dragKey);}
    boolean dragging(){return drag!=null;}
    /** What is drawn now lies under something else. */
    void cover(boolean on){covered=on;if(!on)hits.clear();}

    boolean over(float x,float y,float w,float h){
        return drag==null&&!covered&&forge.over(x,y,w,h)&&(area==null||forge.over(area.x,area.y,area.w,area.h));
    }
    boolean at(String key){return key.equals(focus);}
    Hit hit(String key,float x,float y,float w,float h,Runnable run){
        Hit hit=new Hit(key,x,y,w,h,run);
        if(!covered)hits.add(hit);
        return hit;
    }
    private Hit top(float x,float y){
        for(int i=hits.size()-1;i>=0;i--)if(hits.get(i).contains(x,y))return hits.get(i);
        return null;
    }
    private Hit find(String key){
        if(key!=null)for(Hit h:hits)if(h.key.equals(key))return h;
        return null;
    }

    // ---- one picture

    private void size(){
        pixelsX=Math.max(1,Display.getWidth());pixelsY=Math.max(1,Display.getHeight());
        u=Iron.unit(pixelsX,pixelsY);
        W=pixelsX/u;H=pixelsY/u;
        gui=(float)(u*Math.max(1,new Window(minecraft,pixelsX,pixelsY).getScaledWidth())/pixelsX);
        place();
    }
    /** Where the window goes. */
    void place(){
        wh=Math.min(wh(),H-70);
        wx=Math.round((W-ww)/2*u)/u;wy=Math.round((H-wh)/2*u)/u;
    }
    float wh(){return 800;}
    @Override public final void render(int mouseX,int mouseY,float delta){
        now=System.nanoTime();
        size();
        float mx=Mouse.isCreated()?(Mouse.getX()+.5f)/u:-1e6f,my=Mouse.isCreated()?(pixelsY-1-Mouse.getY()+.5f)/u:-1e6f;
        if(pull!=null&&down&&drag==null&&Mouse.isButtonDown(0)&&Math.abs(my-pullY)>8){
            // Not a click any more: the list moves with the mouse.
            Scroll s=pull;
            float from=my,pos=s.pos;
            pull=null;pressed=null;
            take("pull",(a,b)->s.set(Math.max(0,Math.min(s.limit,pos+from-b))));
        }
        if(drag!=null&&down&&valid&&Mouse.isButtonDown(0))drag.to(mx,my);
        if(opened==Long.MIN_VALUE)opened=now-painted<250_000_000L?now-1_000_000_000L:now;
        painted=now;
        float t=calm()?1:Math.min(1,(now-opened)/130e6f),z=1-(1-t)*(1-t)*(1-t),zoom=.98f+.02f*z;
        hits.clear();area=null;list=null;covered=false;
        forge.frame(now,mx,my,down,calm());
        before();
        if(minecraft.screen!=this)return;
        float cx=(wx+ww/2)*u,cy=(wy+wh/2)*u;
        Iron.begin(pixelsX,pixelsY,u*zoom,u,cx*(1-zoom),cy*(1-zoom),.3f+.7f*z);
        try{
            paint();
            Hit at=find(focus);
            if(at!=null&&at.input==null&&!at.quiet){
                if(at.area!=null)Iron.clip(at.area.x-6,at.area.y-2,at.area.w+12,at.area.h+4);
                Iron.flush();
                Iron.iron(Iron.RING,at.x,at.y,at.w,at.h,at.cut,at.duo,0,0);
                if(at.area!=null)Iron.unclip();
            }
            String text=notice();
            if(!text.isEmpty())forge.note(text,wx+ww/2,Math.min(H-8,wy+wh-26),ww-80);
            forge.done();
        }finally{Iron.end();}
        valid=true;
    }
    /** What a line at the bottom says now. */
    String notice(){
        String problem=StudioConfig.notice();
        return !problem.isEmpty()?problem:now-saidAt<4_000_000_000L?said:"";
    }
    /** Dims the game. */
    static void dim(float strength){Iron.shade(Iron.tint(Iron.NIGHT,strength));}
    /** Draws something of the game itself inside the menu, cut to a place. GUI units, 0,0 at the middle of that place. */
    void live(float x,float y,float w,float h,Runnable draw){
        Iron.pause();
        GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
        GL11.glPushMatrix();
        try{
            GL11.glEnable(GL11.GL_SCISSOR_TEST);
            GL11.glScissor(Math.round(x*u),Math.round(pixelsY-(y+h)*u),Math.max(0,Math.round(w*u)),Math.max(0,Math.round(h*u)));
            GL11.glTranslatef((x+w/2)*gui,(y+h/2)*gui,0);
            draw.run();
        }finally{GL11.glPopMatrix();GL11.glPopAttrib();Iron.resume();}
    }

    // ---- mouse

    @Override public void handleMouse(){
        eventX=Mouse.getEventX();eventY=Mouse.getEventY();exact=true;
        try{super.handleMouse();}finally{exact=false;}
        int wheel=Mouse.getEventDWheel();
        if(wheel==0||!valid||drag!=null||minecraft.screen!=this)return;
        float x=(eventX+.5f)/u,y=(pixelsY-1-eventY+.5f)/u;
        Scroll s=null;
        for(Scroll one:lists)if(in(x,y,one.x,one.y,one.w,one.h))s=one;
        if(s==null&&in(x,y,wx,wy,ww,wh))s=list;
        if(s!=null&&s.limit>0){s.glide(s.target-wheel/120f*s.step,System.nanoTime());focus=null;pressed=null;}
    }
    private float eventX(int x){return exact?(eventX+.5f)/u:(x+.5f)*pixelsX/Math.max(1,width)/u;}
    private float eventY(int y){return exact?(pixelsY-1-eventY+.5f)/u:(y+.5f)*pixelsY/Math.max(1,height)/u;}
    private boolean current(){
        if(valid&&pixelsX==Display.getWidth()&&pixelsY==Display.getHeight())return true;
        release();return false;
    }
    @Override protected void mouseClicked(int gx,int gy,int button){
        if(!current())return;
        float x=eventX(gx),y=eventY(gy);
        if(clicked(x,y,button)){stale();return;}
        Hit hit=top(x,y);
        if(button==1){
            if(hit!=null&&hit.alt!=null){hit.alt.run();stale();}
            return;
        }
        if(button!=0)return;
        down=true;focus=null;
        forge.tap(x,y);
        type(hit==null?null:hit.input);
        if(hit==null||hit.drag==null&&hit.input==null)for(Scroll one:lists)if(one.limit>0&&in(x,y,one.x,one.y,one.w,one.h)){pull=one;pullY=y;}
        if(hit==null)return;
        if(hit.input!=null){StudioTextInput line=hit.input;line.press(x);take(hit.key,(a,b)->line.drag(a));}
        else if(hit.drag!=null){take(hit.key,hit.drag);hit.drag.to(x,y);}
        else pressed=hit.key;
    }
    private void take(String key,Drag what){drag=what;dragKey=key;}
    @Override protected void mouseReleased(int gx,int gy,int button){
        if(button!=0)return;
        float x=eventX(gx),y=eventY(gy);
        String key=pressed;
        if(drag!=null&&down&&valid&&Display.isActive())drag.to(x,y);
        release();
        if(key==null||!current())return;
        Hit hit=top(x,y);
        if(hit!=null&&hit.key.equals(key)&&hit.run!=null){hit.run.run();stale();}
    }

    // ---- keyboard

    void type(StudioTextInput line){
        if(typing==line)return;
        if(typing!=null)typing.setFocused(false);
        typing=line;
        if(line!=null)line.setFocused(true);
    }
    StudioTextInput typing(){return typing;}
    static boolean shift(){return Keyboard.isKeyDown(Keyboard.KEY_LSHIFT)||Keyboard.isKeyDown(Keyboard.KEY_RSHIFT);}
    static boolean ctrl(){return Keyboard.isKeyDown(Keyboard.KEY_LCONTROL)||Keyboard.isKeyDown(Keyboard.KEY_RCONTROL);}
    static boolean enter(int key){return key==Keyboard.KEY_RETURN||key==Keyboard.KEY_NUMPADENTER;}
    @Override protected void keyPressed(char ch,int key){
        if(key==Keyboard.KEY_ESCAPE){
            release();
            back();stale();return;
        }
        if(typing!=null&&key!=Keyboard.KEY_TAB){
            if(typing.keyPressed(ch,key))return;
            if(enter(key)){type(null);return;}
            if(key!=Keyboard.KEY_UP&&key!=Keyboard.KEY_DOWN)return;
            type(null);
        }
        if(typed(ch,key)){stale();return;}
        if(!valid||drag!=null)return;
        if(key==Keyboard.KEY_TAB){step(shift());return;}
        Hit at=find(focus);
        int dx=key==Keyboard.KEY_LEFT?-1:key==Keyboard.KEY_RIGHT?1:0,dy=key==Keyboard.KEY_UP?-1:key==Keyboard.KEY_DOWN?1:0;
        if(at!=null&&at.nudge!=null&&dx!=0){at.nudge.accept(dx);StudioConfig.save();return;}
        if(dx!=0||dy!=0){walk(at,dx,dy);return;}
        if(at!=null&&(enter(key)||key==Keyboard.KEY_SPACE)){
            Runnable run=enter(key)&&at.alt!=null?at.alt:at.run;
            if(run!=null){run.run();stale();}
            return;
        }
        if(list==null)return;
        if(key==Keyboard.KEY_HOME)list.glide(0,System.nanoTime());
        else if(key==Keyboard.KEY_END)list.glide(list.limit,System.nanoTime());
        else if(key==Keyboard.KEY_PRIOR||key==Keyboard.KEY_NEXT)
            list.glide(list.target+(key==Keyboard.KEY_PRIOR?-1:1)*Math.max(60,list.h-80),System.nanoTime());
        else return;
        focus=null;
    }
    private void step(boolean backwards){
        int n=hits.size(),i=-1;
        for(int k=0;k<n;k++)if(hits.get(k).key.equals(focus)||typing!=null&&hits.get(k).input==typing)i=k;
        if(i<0)i=backwards?0:-1;
        for(int k=0;k<n;k++){
            i=(i+(backwards?-1:1)+n)%n;
            if(!hits.get(i).quiet){focus(hits.get(i));return;}
        }
    }
    private void walk(Hit from,int dx,int dy){
        Hit best=null;
        float score=Float.MAX_VALUE;
        for(Hit h:hits){
            if(h.quiet||h==from)continue;
            float s;
            if(from==null)s=h.area==null?1e6f+h.y:h.y*4+h.x;
            else{
                float x=h.x+h.w/2-from.x-from.w/2,y=h.y+h.h/2-from.y-from.h/2;
                float along=dx!=0?dx*x:dy*y,cross=dx!=0?Math.max(0,Math.abs(y)-(h.h+from.h)/2+6):Math.max(0,Math.abs(x)-(h.w+from.w)/2+6);
                if(along<4||dx!=0&&cross>from.h)continue;
                s=along+cross*4+Math.abs(dx!=0?y:x)*.2f;
            }
            if(s<score){score=s;best=h;}
        }
        if(best!=null)focus(best);
    }
    private void focus(Hit h){
        focus=h.key;
        type(h.input);
        if(h.area!=null){
            float top=h.y-h.area.y+h.area.pos;
            if(h.y<h.area.y+8)h.area.glide(top-16,System.nanoTime());
            else if(h.y+h.h>h.area.y+h.area.h-8)h.area.glide(top+h.h-h.area.h+16,System.nanoTime());
        }
    }

    // ---- lists

    private final List<Scroll> lists=new ArrayList<>();
    /** Opens a list. total: how high all of it is. Returns where its top is now. */
    float open(Scroll s,float x,float y,float w,float h,float total){
        if(list==null)lists.clear();
        s.x=x;s.y=y;s.w=w;s.h=h;s.limit=Math.max(0,total-h);
        s.advance(now);
        area=s;list=s;
        if(!covered)lists.add(s);
        Iron.clip(x-6,y,w+12,h);
        return y-Math.round(s.pos*u)/u;
    }
    /** Ends it, with its bar at railX. */
    void shut(float railX){
        Scroll s=area;
        Iron.unclip();
        area=null;
        if(s==null||s.limit<=0)return;
        float size=Math.max(40,s.h*s.h/(s.h+s.limit))/s.h,room=(1-size)*s.h;
        String key="rail"+Math.round(railX);
        float top=s.y+s.pos/s.limit*room;
        forge.rail(railX,s.y,s.h,(top-s.y)/s.h,size,held(key)||over(railX-6,s.y,26,s.h));
        float grab=forge.my>=top&&forge.my<top+size*s.h?forge.my-top:size*s.h/2;
        hit(key,railX-6,s.y,26,s.h,null).drag((x,y)->s.set(Math.max(0,Math.min(s.limit,(y-grab-s.y)/room*s.limit)))).quiet();
    }
    /** Part of the open list is on screen. */
    boolean seen(float y,float h){return area==null||y<area.y+area.h&&y+h>area.y;}

    // ---- small parts, drawn and made clickable

    /** A key as wide as its word. Returns the width. */
    float word(String key,String text,float x,float y,float h,boolean on,Runnable run){
        float w=wide(text);
        button(key,text,x,y,w,h,21,on,run);
        return w;
    }
    static float wide(String text){return Iron.width(text,21,Iron.BOLD)+38;}
    void button(String key,String text,float x,float y,float w,float h,float size,boolean on,Runnable run){
        if(seen(y,h))forge.key(key,Iron.fit(text,w-16,size,Iron.BOLD),x,y,w,h,size,on,over(x,y,w,h));
        hit(key,x,y,w,h,run);
    }
    void icon(String key,String icon,String tip,float x,float y,float side,boolean on,Runnable run){
        if(seen(y,side)){
            boolean hot=over(x,y,side,side);
            forge.iconKey(key,icon,x,y,side,side,side/2,on,hot);
            if(tip!=null&&(hot||at(key)))forge.tip(tip,x+side/2,y+side+8,wx+8,wx+ww-8);
        }
        hit(key,x,y,side,side,run);
    }
    void ghost(String key,String icon,String tip,float x,float y,float side,float size,int color,boolean turn,Runnable run){
        boolean hot=over(x,y,side,side);
        forge.ghost(key,icon,x,y,side,size,color,hot,turn);
        if(tip!=null&&(hot||at(key)))forge.tip(tip,x+side/2,y+side+8,wx+8,wx+ww-8);
        hit(key,x,y,side,side,run);
    }
    /** Words next to each other, one of them chosen. Returns where they end. */
    float chips(String group,String[] names,int chosen,float x,float y,float h,float size,float pad,IntConsumer choose){
        float at=x;
        for(int i=0;i<names.length;i++){
            float w=Iron.width(names[i],size,Iron.BOLD)+2*pad;
            if(i==chosen)forge.chosen(group,at,y,w,h);
            at+=w+6;
        }
        at=x;
        for(int i=0;i<names.length;i++){
            float w=Iron.width(names[i],size,Iron.BOLD)+2*pad;
            int one=i;
            forge.tab(group+names[i],names[i],at,y,w,h,size,i==chosen,over(at,y,w,h));
            hit(group+names[i],at,y,w,h,()->choose.accept(one)).shape(h*.32f,true);
            at+=w+6;
        }
        return at-6;
    }
    void field(String key,StudioTextInput line,float x,float y,float w,float h,String icon){
        if(seen(y,h)){
            forge.slot(key,x,y,w,h,15,true,over(x,y,w,h)||line.isFocused());
            if(icon!=null)Iron.icon(icon,x+15,y+(h-21)/2,21,Iron.MUTED);
            line.render(x,y,w,h,icon==null?16:50,u);
        }
        hit(key,x,y,w,h,null).input=line;
    }
    static final String[] TABS={"Mods","Packs","Cosmetics","Party"};
    /** The head of the big menu. chosen: a tab, or -1 with settings for the gear. edit: null without a world. */
    void head(int chosen,boolean settings,IntConsumer go,Runnable edit,Runnable gear,Runnable close){
        float all=-6;
        for(String name:TABS)all+=Iron.width(name,27,Iron.BOLD)+58;
        float x=wx+(ww-all)/2,right=wx+ww-78;
        if(settings)forge.chosen("tab",right-62,wy+24,56,50);
        chips("tab",TABS,chosen,x,wy+24,50,27,26,go);
        if(edit!=null)ghost("edit","layout","Edit HUD",right-124,wy+21,56,30,Iron.MUTED,false,edit);
        ghost("gear","gear","Settings",right-62,wy+21,56,30,settings?Iron.ON:Iron.MUTED,!settings,gear);
        ghost("close","close","Close",right,wy+21,56,30,Iron.MUTED,false,close);
    }
    /** The window with its mark, and the words in its head. */
    void shell(String title,float hx,float hy,float hw,float hh,boolean splash){
        Iron.window(wx,wy,ww,wh,28,91,hx==0?0:hx-wx,hy==0?0:hy-wy,hw,hh);
        if(splash)Iron.splash(wx+ww-3,wy+wh-3,Math.min(660,ww*.55f),26,.5f);
        forge.mark(wx+32,wy-34,140,true);
        if(title!=null)Iron.text(title,wx+146,wy+47,32,Iron.BOLD,Iron.INK);
    }
    float close(Runnable run){
        ghost("close","close","Close",wx+ww-78,wy+19,56,30,Iron.MUTED,false,run);
        return wx+ww-84;
    }

    // ---- rows with settings

    abstract class Row {
        final String key,title,help;
        /** How much room the right side needs. */
        float control;
        boolean plain;
        Row(String key,String title,String help){this.key=key;this.title=title;this.help=help==null?"":help;}
        float words(float w){return w-28-control-(control>0?14:0);}
        float height(float w){
            if(help.isEmpty())return 60;
            return Iron.width(help,18,Iron.THIN)<=words(w)?66:88;
        }
        void label(float x,float y,float w,float h,boolean hot,int color){
            if(hot)forge.shade("row"+key,x,y,w,h,14,true,.55f);else forge.shade("row"+key,x,y,w,h,14,false,.55f);
            float room=words(w);
            String name=Iron.fit(title,room,22,Iron.BOLD);
            if(help.isEmpty()){Iron.text(name,x+14,y+h/2,22,Iron.BOLD,color);return;}
            boolean two=h>70;
            Iron.text(name,x+14,y+(two?21:22),22,Iron.BOLD,color);
            Iron.lines(help,x+14,y+(two?45:46),room,18,21,Iron.THIN,Iron.SOFT,2);
        }
        abstract void paint(float x,float y,float w,float h,boolean see);
    }
    Row toggle(String key,String title,String help,boolean on,Runnable run){
        return new Row(key,title,help){
            {control=74;plain=this.help.isEmpty();}
            @Override void paint(float x,float y,float w,float h,boolean see){
                boolean hot=over(x,y,w,h);
                if(see){
                    label(x,y,w,h,hot,hot||on?Iron.LIT:Iron.LABEL);
                    forge.toggle(key,x+w-14-74,y+(h-36)/2,on,hot);
                }
                hit(key,x,y,w,h,run);
            }
        };
    }
    Row slider(String key,String title,String help,int low,int high,int step,int value,String shown,IntConsumer set){
        return new Row(key,title,help){
            {control=396;}
            @Override void paint(float x,float y,float w,float h,boolean see){
                float sx=x+w-14-86-10-300,line=y+h/2;
                boolean mine=held(key),hot=over(x,y,w,h);
                float part=mine?Math.max(0,Math.min(1,(forge.mx-sx-9)/282)):(value-low)/(float)(high-low);
                if(see){
                    label(x,y,w,h,hot||mine,hot||mine?Iron.LIT:Iron.LABEL);
                    forge.slider(key,sx,line,300,part,over(sx-8,y,316,h),mine);
                    Iron.right(shown,x+w-14,line,22,Iron.BOLD,Iron.LIT);
                }
                hit(key,sx-8,y+4,316,h-8,null).nudge(d->set.accept(Math.max(low,Math.min(high,value+step*d)))).drag(new Drag(){
                    @Override public void to(float mx,float my){
                        float at=Math.max(0,Math.min(1,(mx-sx-9)/282));
                        int next=low+Math.round((high-low)*at/step)*step;
                        set.accept(Math.max(low,Math.min(high,next)));
                    }
                    @Override public void end(){StudioConfig.save();}
                });
            }
        };
    }
    Row choice(String key,String title,String help,String[] names,int chosen,IntConsumer set){
        return new Row(key,title,help){
            {control=-6;for(String name:names)control+=wide(name)+6;}
            @Override void paint(float x,float y,float w,float h,boolean see){
                if(see)label(x,y,w,h,false,Iron.LABEL);
                float at=x+w-14-control;
                for(int i=0;i<names.length;i++){
                    int one=i;
                    at+=word(key+i,names[i],at,y+(h-46)/2,46,i==chosen,()->set.accept(one))+6;
                }
            }
        };
    }
    static final class Key {
        final String word;final boolean on;final Runnable run;
        Key(String word,boolean on,Runnable run){this.word=word;this.on=on;this.run=run;}
    }
    Row keys(String key,String title,String help,float least,Key... keys){
        return new Row(key,title,help){
            {control=-10;for(Key one:keys)control+=Math.max(least,wide(one.word))+10;}
            @Override void paint(float x,float y,float w,float h,boolean see){
                if(see)label(x,y,w,h,false,Iron.LABEL);
                float at=x+w-14-control;
                for(int i=0;i<keys.length;i++){
                    float wide=Math.max(least,wide(keys[i].word));
                    button(key+i,keys[i].word,at,y+(h-46)/2,wide,46,21,keys[i].on,keys[i].run);
                    at+=wide+10;
                }
            }
        };
    }
    /** Cannot be used now. The help says what to do about it. */
    Row off(String key,String title,String help,String state){
        return new Row(key,title,help){
            {control=Iron.width(state,21,Iron.BOLD);}
            @Override void paint(float x,float y,float w,float h,boolean see){
                if(!see)return;
                label(x,y,w,h,false,Iron.DIM);
                Iron.right(state,x+w-14,y+h/2,21,Iron.BOLD,Iron.DIM);
            }
        };
    }
    Row line(String key,String title,String help,float wide,StudioTextInput input){
        return new Row(key,title,help){
            {control=wide;}
            @Override void paint(float x,float y,float w,float h,boolean see){
                if(see)label(x,y,w,h,false,Iron.LABEL);
                field(key,input,x+w-14-wide,y+(h-48)/2,wide,48,null);
            }
        };
    }
    /** Height of all rows. Switches without a word of help stand side by side when there are many. */
    float height(List<Row> rows,float w){return lay(rows,0,0,w,false);}
    void paint(List<Row> rows,float x,float y,float w){lay(rows,x,y,w,true);}
    /** The row the search led to. It lights up for a moment. */
    private String aim;
    private long aimedAt;
    private float aimY;
    void aim(String key){aim=key;aimedAt=now;}
    /** How far down the row from the search is, or -1. */
    float aimed(List<Row> rows,float w){aimY=-1;lay(rows,0,0,w,false);return aimY;}
    private void place(Row row,float x,float y,float w,float h,boolean draw){
        boolean found=aim!=null&&row.key.equals(aim);
        if(!draw){if(found)aimY=y;return;}
        float left=found?1-(now-aimedAt-1_400_000_000L)/700e6f:0;
        if(left>0&&seen(y,h)){
            float strong=Math.min(1,left);
            int red=Iron.tint(Iron.AIM,.6f*strong),none=Iron.AIM&0xffffff;
            Iron.fill(x,y+3,w,h-6,red,none,none,red);
            Iron.fill(x,y+3,4,h-6,Iron.tint(Iron.AIM_EDGE,strong));
        }
        row.paint(x,y,w,h,seen(y,h));
    }
    private float lay(List<Row> rows,float x,float y,float w,boolean draw){
        float at=y;
        for(int i=0;i<rows.size();){
            int run=i;
            while(run<rows.size()&&rows.get(run).plain)run++;
            int n=run-i;
            if(n>3){
                float half=(w-20)/2;
                int left=(n+1)/2;
                for(int k=0;k<n;k++)place(rows.get(i+k),x+(k<left?0:half+20),at+(k<left?k:k-left)*60,half,60,draw);
                at+=left*60;i=run;
                continue;
            }
            Row row=rows.get(i++);
            float h=row.height(w);
            place(row,x,at,w,h,draw);
            at+=h;
        }
        return at-y;
    }

    // ---- a colour, chosen right under its row

    private String picking;
    private final float[] hsv=new float[3];
    private int pickStart,pickShown;
    private IntConsumer pickSet;
    private final StudioTextInput hex=new StudioTextInput(7,"RRGGBB");
    boolean picking(){return picking!=null;}
    void pickNothing(){if(picking!=null){picking=null;if(typing==hex)type(null);StudioConfig.save();}}
    private void show(int argb){
        float hue=hsv[0];
        Color.RGBtoHSB(argb>>16&255,argb>>8&255,argb&255,hsv);
        if(hsv[1]==0||hsv[2]==0)hsv[0]=hue;
        pickShown=argb;
        if(typing!=hex)hex.setText("#"+StudioColors.hex(argb));
    }
    private void mix(){
        int rgb=Color.HSBtoRGB(hsv[0],hsv[1],hsv[2])|0xff000000;
        pickShown=rgb;hex.setText("#"+StudioColors.hex(rgb));
        pickSet.accept(rgb);
    }
    private void typedHex(){
        String s=hex.getText().trim().replace("#","");
        if(s.matches("[0-9a-fA-F]{6}")){
            int rgb=0xff000000|Integer.parseInt(s,16);
            show(rgb);pickSet.accept(rgb);StudioConfig.save();
        }
    }
    /** set gets a colour, or the number of one of Gore's own colours. */
    void color(List<Row> rows,String key,String title,String help,int value,IntConsumer set){color(rows,key,title,help,value,null,set);}
    /** first: colors that stand next to the row, one press each. Without them Gore's own colors are in the picker. */
    void color(List<Row> rows,String key,String title,String help,int value,int[] first,IntConsumer set){
        int argb=StudioColors.argb(value);
        boolean open=key.equals(picking);
        rows.add(new Row(key,title,help){
            {control=170+(first==null?0:first.length*44+10);}
            @Override void paint(float x,float y,float w,float h,boolean see){
                float bx=x+w-14-170,by=y+(h-46)/2;
                if(first!=null)for(int i=0;i<first.length;i++){
                    float cx=x+w-14-control+i*44;
                    int c=first[i];
                    if(see)swatch(cx,by+6,34,c,argb);
                    hit(key+"first"+i,cx,by+6,34,34,()->{type(null);set.accept(c);if(open)show(c);StudioConfig.save();}).shape(0,true);
                }
                if(see){
                    label(x,y,w,h,false,Iron.LABEL);
                    boolean hot=over(bx,by,170,46);
                    forge.key(key,"",bx,by,170,46,21,open,hot);
                    Iron.fill(bx+20,by+10,26,26,Iron.RIMMED);Iron.fill(bx+22,by+12,22,22,argb|0xff000000);
                    Iron.text("#"+StudioColors.hex(argb),bx+58,by+23,21,Iron.BOLD,forge.words(key,open,hot,Iron.KEY));
                }
                hit(key,bx,by,170,46,()->{
                    if(open){pickNothing();return;}
                    pickNothing();
                    picking=key;pickStart=value;show(argb);
                });
            }
        });
        if(!open)return;
        pickSet=set;hex.changed=this::typedHex;hex.enter=()->{typedHex();type(null);show(pickShown);};
        if(!held(key+"plane")&&!held(key+"hue")&&typing!=hex&&(argb|0xff000000)!=(pickShown|0xff000000))show(argb);
        rows.add(new Row(key+"pick","",null){
            @Override float height(float w){return 228;}
            @Override void paint(float x,float y,float w,float h,boolean see){
                float px=x+20,py=y+20,pw=w-40-20-320,ph=180,sx=px+pw+20;
                if(see){
                    Iron.iron(Iron.SLOT,x,y,w,h-8,18,true,0,.3f);
                    int tone=Color.HSBtoRGB(hsv[0],1,1)|0xff000000;
                    Iron.fill(px,py,pw,ph,0xffffffff,tone,tone,0xffffffff);
                    Iron.fill(px,py,pw,ph,0,0,0xff000000,0xff000000);
                    for(int i=0;i<6;i++){
                        int a=Color.HSBtoRGB(i/6f,1,1)|0xff000000,b=Color.HSBtoRGB((i+1)/6f,1,1)|0xff000000;
                        Iron.fill(sx+320*i/6f,py,320/6f,34,a,b,b,a);
                    }
                    Iron.flush();
                    float ax=px+hsv[1]*pw,ay=py+(1-hsv[2])*ph;
                    Iron.frame(ax-9,ay-9,18,18,5,0xff000000);Iron.frame(ax-7,ay-7,14,14,3,Iron.LIT);
                    float hx=sx+hsv[0]*320;
                    Iron.fill(hx-6,py-5,12,44,0xff000000);Iron.fill(hx-4,py-3,8,40,Iron.LIT);
                }
                hit(key+"plane",px,py,pw,ph,null).drag(new Drag(){
                    @Override public void to(float mx,float my){hsv[1]=unit((mx-px)/pw);hsv[2]=1-unit((my-py)/ph);mix();}
                    @Override public void end(){StudioConfig.save();}
                }).quiet();
                hit(key+"hue",sx,py-5,320,44,null).nudge(d->{hsv[0]=unit(hsv[0]+d/60f);mix();}).drag(new Drag(){
                    @Override public void to(float mx,float my){hsv[0]=Math.min(.9999f,unit((mx-sx)/320));mix();}
                    @Override public void end(){StudioConfig.save();}
                });
                int n=first==null?StudioConfig.COLORS.length:0;
                float sw=(320-10f*(n-1))/n,line=py+(n==0?84:112);
                for(int i=0;i<n;i++){
                    float cx=sx+i*(sw+10),cy=py+56;
                    int one=i,c=StudioConfig.COLORS[i]|0xff000000;
                    if(see)swatch(cx,cy,sw,c,argb);
                    hit(key+"own"+i,cx,cy,sw,34,()->{type(null);set.accept(one);show(c);StudioConfig.save();}).shape(0,true);
                }
                field(key+"hex",hex,sx,line,200,48,null);
                button(key+"undo","Undo",sx+210,line+1,110,46,21,false,()->{type(null);set.accept(pickStart);show(StudioColors.argb(pickStart));StudioConfig.save();});
            }
        });
    }
    private void swatch(float x,float y,float w,int color,int chosen){
        boolean hot=over(x,y,w,34),same=(chosen|0xff000000)==color;
        Iron.fill(x,y,w,34,Iron.RIMMED);Iron.fill(x+2,y+2,w-4,30,color);
        if(hot||same)Iron.frame(x-3,y-3,w+6,40,same?3:2,Iron.LIT);
    }
    private static float unit(float v){return Math.max(0,Math.min(1,v));}
    static String lower(String s){return s.toLowerCase(Locale.ROOT);}
}
