package gg.gore.menu;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The parts Gore's menus are built from, and how they move: keys, cards, switches, sliders, tabs. One of these per screen.
 * Everything is in design pixels, see {@link Iron}. A part is known by its name, so it goes on moving where it was in the picture before.
 */
public final class Forge {
    /** What one part looks like now: blood, and warmth from the mouse. */
    private static final class Part {
        boolean known,on;
        float r,from,ox,oy,heat,seed;
        long turned=Long.MIN_VALUE;
        int seen;
    }
    private static final class Slide { float l,r,t,b; int seen; }
    private static final class Top { int kind; float x,y,w,h,cut; boolean duo; String text; float size; int font,color; }

    private final Map<String,Part> parts=new HashMap<>();
    private final Map<String,Slide> slides=new HashMap<>();
    private final List<Top> tops=new ArrayList<>();
    private int frame;
    private long now,last=Long.MIN_VALUE,tapped=Long.MIN_VALUE,beat=Long.MIN_VALUE;
    private float dt,tapX,tapY;
    private boolean down,still;
    /** What plates and keys are made of here. */
    public int metal=Iron.PLATE;
    public float mx=-1e6f,my=-1e6f;

    /** Starts one picture. held: the left button is down. calm: the player asked for less movement. */
    public void frame(long time,float x,float y,boolean held,boolean calm){
        frame++;now=time;mx=x;my=y;down=held;still=calm;
        dt=last==Long.MIN_VALUE?0:Math.max(0,Math.min(100,(time-last)/1e6f));
        last=time;
    }
    /** Draws what lies on top, and forgets the parts that are gone. */
    public void done(){
        Iron.flush();
        for(Top t:tops){
            // The calm parts are flat, so what lies on top of them needs a shadow.
            Iron.iron(Look.calm&&t.kind==Iron.PLATE?Iron.SMOKE:t.kind,t.x,t.y,t.w,t.h,t.cut,t.duo,0,.7f);
            if(t.text!=null){Iron.center(t.text,t.x,t.w,t.y+t.h/2,t.size,t.font,t.color);Iron.flush();}
        }
        tops.clear();
        parts.values().removeIf(p->p.seen!=frame);
        slides.values().removeIf(s->s.seen!=frame);
    }
    /** Where the left button went down. The blood starts from there. */
    public void tap(float x,float y){tapX=x;tapY=y;tapped=System.nanoTime();}
    /** Everything at rest, as when a menu has just opened. */
    public void calm(){parts.clear();slides.clear();tops.clear();}
    /** The mark beats once. */
    public void beat(){beat=System.nanoTime();}
    public boolean over(float x,float y,float w,float h){return mx>=x&&mx<x+w&&my>=y&&my<y+h;}
    /** This part is being pushed in now. */
    public boolean pressed(float x,float y,float w,float h){
        return down&&over(x,y,w,h)&&tapX>=x&&tapX<x+w&&tapY>=y&&tapY<y+h;
    }
    private static float seed(String key){
        int a=7;
        for(int i=0;i<key.length();i++)a=a*31+key.charAt(i);
        return Integer.remainderUnsigned(a,97)/9.7f;
    }
    private Part part(String key){
        Part p=parts.get(key);
        if(p==null){p=new Part();p.seed=seed(key);parts.put(key,p);}
        if(p.seen!=frame)p.seen=frame;
        return p;
    }
    private float warm(Part p,boolean hot){return p.heat=hot?1:Math.max(0,p.heat-dt/130);}
    /** 0 to 1 for something that only fades with the mouse. */
    public float heat(String key,boolean hot){return warm(part(key),hot);}
    private float age(Part p){return p.turned==Long.MIN_VALUE?1e9f:(now-p.turned)/1e6f;}

    /** Lets the blood of a part run in or out. big: a slow spread with drops, and a first drop while it is held. */
    private void pour(Part p,float x,float y,float w,float h,float cut,boolean duo,float gap,float notch,boolean on,boolean big,boolean knob,boolean hot){
        if(!p.known){p.known=true;p.on=on;p.r=on?1:0;p.ox=w/2;p.oy=h/2;}
        if(on!=p.on){
            p.on=on;p.from=p.r;p.turned=now;
            if(knob){p.ox=16;p.oy=h/2;}
            else if(tapped!=Long.MIN_VALUE&&now-tapped<500_000_000L&&tapX>=x&&tapX<=x+w&&tapY>=y&&tapY<=y+h){p.ox=tapX-x;p.oy=tapY-y;}
            else{p.ox=w/2;p.oy=h/2;}
        }
        float age=age(p),length=still?0:on?big?520:230:210,t=length==0?1:Math.min(1,age/length);
        float z=1-(float)Math.pow(1-t,on?2.7:2);
        p.r=t>=1?on?1:0:p.from+((on?1:0)-p.from)*z;
        if(big&&!on&&hot&&!still&&pressed(x,y,w,h)){
            p.ox=tapX-x;p.oy=tapY-y;
            p.r=Math.max(p.r,.075f*Math.min(1,((now-tapped)/1e6f+30)/70));
        }
        if(p.r<=.001f&&!on||Look.calm)return;
        float live=duo?1:Math.max(p.heat,on?(float)Math.exp(-Math.max(0,age-260)/180):0);
        float wet=(on&&!still?(float)Math.exp(-age/260)*.9f:0)+(on?p.heat*.12f:0);
        // Big plates keep an uneven edge, keys are filled to the brim.
        float bay=!duo?2.6f:big&&h>=54?1.5f:0;
        Iron.blood(x,y,w,h,p.ox,p.oy,p.r,p.seed,Math.max(0,cut-1),duo,gap,notch,bay,big&&p.r<.9f,wet,live);
    }

    // ---- parts

    /** A big plate with blood on it when it is on. notch: the free corner for the cog. */
    public void plate(String key,float x,float y,float w,float h,float cut,boolean duo,float gap,float notch,boolean on,boolean hot){
        Part p=part(key);
        warm(p,hot);
        Iron.iron(metal,x,y,w,h,cut,duo,p.heat,p.seed);
        pour(p,x,y,w,h,cut,duo,gap,notch,on,w>150,false,hot);
        if(!Look.calm||p.r<=.001f)return;
        boolean tile=notch>0,main=key.equals("power");
        float ground=tile?h-62:0;
        Calm.on(x,y,w,h,cut,p.r,p.heat,ground);
        if(Look.theme==Look.SUN){if(tile)Calm.sun(x+9,y+h-2,58,p.r);else if(main)Calm.sun(x+18,y+h-2,Math.min(120,h*.42f),p.r);}
        else if(tile)Calm.tulip(x+12,y+ground,Math.min(100,ground-12),p.r);
        else if(main)Calm.tulip(x+18,y+h,Math.min(170,h*.55f),p.r);
        Calm.line(x,y,w,h,cut,p.r);
    }
    /** Something cut into the iron. */
    public void slot(String key,float x,float y,float w,float h,float cut,boolean duo,boolean hot){
        Part p=part(key);
        Iron.iron(Iron.SLOT,x,y,w,h,cut,duo,warm(p,hot),p.seed);
    }
    /** The color of words on a part that was just drawn. In the calm looks it comes with the part. */
    public int words(String key,boolean on,boolean hot,int idle){return words(key,on,hot,idle,Iron.ON);}
    public int words(String key,boolean on,boolean hot,int idle,int lit){
        int off=hot?Iron.LIT:idle;
        if(!on)return off;
        Part p=Look.calm?parts.get(key):null;
        return p==null?lit:Iron.blend(off,lit,p.r*1.6f-.3f);
    }
    /** A key with a word on it. Returns nothing: the screen keeps the clicks. */
    public void key(String key,String word,float x,float y,float w,float h,float size,boolean on,boolean hot){
        float sink=hot&&pressed(x,y,w,h)?1.5f:0;
        body(key,x,y+sink,w,h,on,hot);
        if(Look.calm&&w>=300)bloom(parts.get(key),x,y+sink,w,h,(w-Iron.width(word,size,Iron.BOLD))/2);
        Iron.center(word,x+6,w-12,y+h/2+sink,size,Iron.BOLD,words(key,on,hot,Iron.KEY));
    }
    private void body(String key,float x,float y,float w,float h,boolean on,boolean hot){
        Part p=part(key);
        warm(p,hot);
        Iron.iron(metal,x,y,w,h,14,true,p.heat,p.seed);
        pour(p,x,y,w,h,14,true,3,0,on,w>150,false,hot);
        if(Look.calm&&p.r>.001f){Calm.on(x,y,w,h,14,p.r,p.heat,0);Calm.line(x,y,w,h,14,p.r);}
    }
    /** The sun or the tulip of a big button. It stays in the room beside the word. */
    private void bloom(Part p,float x,float y,float w,float h,float room){
        if(p.r<=.001f)return;
        if(Look.theme==Look.SUN){float side=Math.min(74,room-32);if(side>20)Calm.sun(x+w-15-side,y+h-2,side,p.r);}
        else{float high=h+14,wide=high/Calm.tall("tulip");if(room>wide+6)Calm.tulip(x+Math.min(22,room-wide-4),y+h,high,p.r);}
    }
    public void iconKey(String key,String icon,float x,float y,float w,float h,float size,boolean on,boolean hot){
        float sink=hot&&pressed(x,y,w,h)?1.5f:0;
        body(key,x,y+sink,w,h,on,hot);
        symbol(icon,x+(w-size)/2,y+(h-size)/2+sink,size,words(key,on,hot,Iron.KEY),0);
    }
    /** The gear is made of two drawings. */
    public static void symbol(String icon,float x,float y,float size,int color,float turn){
        Iron.icon(icon,x,y,size,color,turn);
        if(icon.equals("gear"))Iron.icon("gearhole",x,y,size,color,turn);
    }
    /** Only an icon, with iron behind it when the mouse is there. turn: the icon turns with the mouse. */
    public void ghost(String key,String icon,float x,float y,float side,float size,int color,boolean hot,boolean turn){
        Part p=part(key);
        warm(p,hot);
        float sink=hot&&pressed(x,y,side,side)?1.5f:0;
        Iron.iron(Iron.GHOST,x,y+sink,side,side,14,true,p.heat,p.seed);
        symbol(icon,x+(side-size)/2,y+(side-size)/2+sink,size,hot?Iron.LIT:color,turn&&!still?45*p.heat:0);
    }
    /** A row or a word that only shows iron when the mouse is there. */
    public void shade(String key,float x,float y,float w,float h,float cut,boolean hot,float most){
        Part p=part(key);
        warm(p,hot);
        Iron.iron(Iron.GHOST,x,y,w,h,cut,true,p.heat*most,p.seed);
    }
    /** One word of a group, such as a tab. The blood behind the chosen one runs to the next. Draw the chosen one with {@link #chosen} first. */
    public void tab(String key,String word,float x,float y,float w,float h,float size,boolean on,boolean hot){
        Part p=part(key);
        warm(p,hot);
        if(!on)Iron.iron(Iron.GHOST,x,y,w,h,h*.32f,true,p.heat*(Look.calm?.6f:.9f),p.seed);
        if(word!=null)Iron.center(word,x,w,y+h/2+(hot&&pressed(x,y,w,h)?1.5f:0),size,Iron.BOLD,on?Iron.ON:hot?Iron.LIT:Iron.MUTED);
    }
    public void chosen(String group,float x,float y,float w,float h){
        Slide s=slides.get(group);
        if(s==null||still||Math.abs(s.b-y-h)>2){
            if(s==null)slides.put(group,s=new Slide());
            s.l=x;s.r=x+w;
        }
        s.t=y;s.b=y+h;s.seen=frame;
        boolean right=x+x+w>s.l+s.r;
        float away=Math.abs(s.l-x)+Math.abs(s.r-x-w);
        s.l=near(s.l,x,right?62:26);s.r=near(s.r,x+w,right?26:62);
        if(away<.5f){s.l=x;s.r=x+w;}
        if(Look.calm){Calm.chosen(s.l,y,s.r-s.l,h);return;}
        Iron.blood(s.l,y,s.r-s.l,h,(s.r-s.l)/2,20,1,Integer.remainderUnsigned((int)(seed(group)*9.7f),9)+.4f,h*.32f,true,2.5f,0,0,false,Math.min(.5f,away/300),1);
    }
    private float near(float a,float b,float t){return b+(a-b)*(float)Math.exp(-dt/t);}
    /** A small key of a drawn keyboard: blood in it when it does something. */
    public void cap(String key,float x,float y,float w,float h,boolean on,boolean hot){
        Part p=part(key);
        warm(p,hot);
        Iron.iron(Iron.SLOT,x,y,w,h,11,true,p.heat,p.seed);
        pour(p,x,y,w,h,11,true,2,0,on,false,false,hot);
        if(Look.calm&&p.r>.001f)Calm.cap(x,y,w,h,p.r,p.heat);
    }
    /** 74 x 36. */
    public void toggle(String key,float x,float y,boolean on,boolean hot){
        Part p=part(key);
        warm(p,hot);
        Iron.iron(Iron.SLOT,x,y,74,36,13,true,p.heat,p.seed);
        pour(p,x,y,74,36,13,true,2.5f,0,on,false,true,hot);
        float t=still?1:Math.min(1,age(p)/130);
        t=1-(1-t)*(1-t)*(1-t);
        if(Look.calm){Calm.toggle(x,y,p.r,on?t:1-t,p.heat);return;}
        Iron.iron(Iron.BONE,x+5+34*(on?t:1-t),y+5,30,26,9,true,p.heat,p.seed+1);
    }
    /** w wide, 36 high around the middle y. */
    public void slider(String key,float x,float y,float w,float part,boolean hot,boolean held){
        Part p=part(key);
        warm(p,hot||held);
        if(Look.calm){Calm.slider(x,y,w,part,p.heat);return;}
        Iron.iron(Iron.SLOT,x,y-8,w,16,0,true,p.heat,p.seed);
        if(part>0)Iron.blood(x,y-8,w*part,16,0,8,1,p.seed,0,true,2,0,0,false,held?.35f:0,1);
        Iron.iron(Iron.BONE,x+(w-18)*part,y-18,18,36,7,true,p.heat,p.seed+1);
    }
    /** The bar next to a list. y, h: the list. at: where its part begins, size: how much of it shows, both 0 to 1. */
    public void rail(float x,float y,float h,float at,float size,boolean hot){
        Part p=part("rail");
        if(Look.calm)Iron.box(x+2.5f,y,9,h,0,Look.field,1,0,0);else Iron.iron(Iron.SLOT,x,y,14,h,0,true,0,p.seed);
        if(Look.calm){Iron.iron(Iron.BLOCK,x+2.5f,y+at*h,9,size*h,6,true,warm(p,hot),0);return;}
        Iron.iron(Iron.BLOCK,x,y+at*h,14,size*h,Math.min(11,size*h/3),true,warm(p,hot),p.seed);
    }
    /** The mark, with its beat. */
    public void mark(float x,float y,float h,boolean edge){
        float t=beat==Long.MIN_VALUE||still?1:(now-beat)/420e6f,a=0;
        if(t<1)a=t<.2f?Math.max(0,t)/.2f:(float)(Math.pow(1-(t-.2)/.8,2)*Math.cos((t-.2)*7));
        Iron.mark(x,y,h,1+.075f*a,1+.055f*a,edge);
    }

    // ---- on top of everything

    /** A few words about the part under the mouse. left, right: how far they may go. */
    public void tip(String text,float middle,float y,float left,float right){
        float w=Iron.width(text,20,Iron.BOLD)+28;
        top(Iron.PLATE,Math.max(left,Math.min(right-w,middle-w/2)),y,w,40,12,true,text,20,Iron.BOLD,Iron.INK);
    }
    /** One line at the bottom. */
    public void note(String text,float middle,float bottom,float room){
        String shown=Iron.fit(text,room-52,21,Iron.BOLD);
        float w=Iron.width(shown,21,Iron.BOLD)+52;
        top(Iron.PLATE,middle-w/2,bottom-56,w,56,14,true,shown,21,Iron.BOLD,Iron.INK);
    }
    /** Shows where the keyboard is. */
    public void ring(float x,float y,float w,float h,float cut,boolean duo){top(Iron.RING,x,y,w,h,cut,duo,null,0,0,0);}
    private void top(int kind,float x,float y,float w,float h,float cut,boolean duo,String text,float size,int font,int color){
        Top t=new Top();
        t.kind=kind;t.x=x;t.y=y;t.w=w;t.h=h;t.cut=cut;t.duo=duo;t.text=text;t.size=size;t.font=font;t.color=color;
        tops.add(t);
    }
}
