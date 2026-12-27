package gg.gore.menu;

import static gg.gore.menu.WoodLayout.*;
import static org.lwjgl.opengl.GL11.*;

import org.lwjgl.opengl.GL20;

/**
 * The picture of the main menu. The wood at night: a torch that follows the mouse and two straw figures that burn while their button is chosen.
 * In the calm looks a meadow by day, see {@link MeadowShader}.
 * One for the whole game, so coming back from another screen does not start it over. Port of art/main-menu/bleood.
 */
final class Wood {
    private static final double REST_X=.585,REST_Y=.44;
    private static final int FRAMES=26,CELLS_X=6,CELLS_Y=5;
    private static final float NEAR_GAIN=.933998f;
    /** Seconds from the press until the game goes on, for each item. Pressing again skips the rest. */
    private static final double[] SCENE={.34,.80,0,0,0,0,.44,0};
    private static final double CUT_AT=.17;
    /** The same for the meadow: only as long as the buttons need to go. */
    private static final double SHORT=.26;

    // time and torch
    private double now,since=-1;
    private long clock;
    private double beamX=.40,beamY=.93,speedX,speedY,beam;
    private final double[] burn=new double[2],burning=new double[2];
    private int scene=NONE;
    private double sceneTime;
    private boolean calm,off;
    private double switched=-9;

    /** The player presses the switch of the torch. */
    void flick(){off=!off;switched=now;}
    /** Whether the torch shines this long after its switch was pressed. An old lamp: it stutters before it stays on or off. */
    static boolean shines(boolean off,double t,boolean calm){
        if(calm)return !off;
        return off?t>=.04&&t<.10:t<.05||t>=.12&&t<.17||t>=.27;
    }

    /** Real time since the last picture. A long gap (another screen, a world) counts as nothing. */
    private double elapsed(){
        long t=System.nanoTime();
        double dt=clock==0?0:(t-clock)/1e9;
        clock=t;
        return dt>.5?0:Math.min(.05,dt);
    }
    /** When this menu was last on screen, for the frame limit. */
    long drawn(){return clock;}
    int scene(){return scene;}
    void press(int item){scene=item;sceneTime=0;}
    /** The item whose scene is over, once. */
    int done(){
        if(scene==NONE||sceneTime<(calm?0:Look.calm?Math.min(SHORT,SCENE[scene]):SCENE[scene]))return NONE;
        int item=scene;
        endScene();
        return item;
    }
    void endScene(){
        if(scene==NONE)return;
        boolean out=scene==SINGLE||scene==MULTI||scene==QUIT;
        scene=NONE;
        if(!out)return;
        // These put the torch out, so it clicks on again when the menu comes back.
        off=false;switched=-9;
        java.util.Arrays.fill(burn,0);java.util.Arrays.fill(burning,0);
        beam=0;since=now-.12;
    }

    private static double clamp(double v){return Math.max(0,Math.min(1,v));}
    private static double mix(double a,double b,double t){return a+(b-a)*t;}
    private static double smooth(double a,double b,double x){x=clamp((x-a)/(b-a));return x*x*(3-2*x);}
    private static double hash(double n){double s=Math.sin(n*127.1)*43758.5453;return s-Math.floor(s);}
    /** Slow noise from -0.5 to 0.5. */
    private static double noise(double t,double seed){
        double i=Math.floor(t),f=t-i;
        return mix(hash(i+seed),hash(i+1+seed),f*f*(3-2*f))-.5;
    }

    /**
     * Moves everything on. px and py are the mouse in pixels; steer says whether the torch follows it (not while keys
     * are used, not before the mouse has moved once).
     */
    void step(WoodLayout l,int chosen,double px,double py,boolean steer,boolean keys,boolean reduced){
        double dt=elapsed();
        calm=reduced;
        now+=dt;
        if(since<0&&WoodArt.ready())since=now;
        if(scene!=NONE)sceneTime+=dt;
        if(Look.calm){air(l,chosen,px,py,steer,keys,dt);return;}
        int act=scene!=NONE?scene:chosen,main=act==SINGLE||act==MULTI?act:NONE;
        double age=since<0?0:now-since,tx=REST_X,ty=REST_Y;
        if(steer&&!keys){tx=l.viewX+(px/l.w-.5)*l.viewW;ty=l.viewY+(py/l.h-.5)*l.viewH;}
        if(main!=NONE){
            tx=mix(FIGURE[main][0],tx,keys?0:.12);
            ty=mix(FIGURE[main][1]-.02,ty,.06);
        }else if(act!=NONE){
            tx=.17;ty=act==ACCOUNT?.22:.54;
        }
        if(age<.15&&!steer){tx=.40;ty=.93;}
        if(calm){beamX=tx;beamY=ty;speedX=speedY=0;}
        else{
            // A spring with weight, like an arm.
            int n=Math.max(1,(int)Math.ceil(dt/.008));
            double q=dt/n;
            for(int i=0;i<n;i++){
                speedX+=((tx-beamX)*74-speedX*12.5)*q;speedY+=((ty-beamY)*74-speedY*12.5)*q;
                beamX+=speedX*q;beamY+=speedY*q;
            }
        }
        boolean lit=since>=0&&age>.14&&shines(off,now-switched,calm)&&!(scene==QUIT&&sceneTime>.12||(scene==SINGLE||scene==MULTI)&&sceneTime>.1);
        beam+=((lit?1:0)-beam)*Math.min(1,dt*(lit&&now-switched>.5?16:60));
        for(int k=0;k<2;k++){
            boolean on=main==k;
            burn[k]=clamp(burn[k]+(on?dt/.62:-dt/.75));
            burning[k]=on?burning[k]+dt:0;
        }
    }

    /** The picture of the wood, over the whole window. Needs {@link TitleArt#begin} and pixel coordinates, 0,0 top left. */
    boolean film(WoodLayout l,boolean behind){
        if(!WoodArt.ready()||!WoodArt.film()){
            glDisable(GL_TEXTURE_2D);glDisable(GL_BLEND);
            glColor4f(.004f,.006f,.008f,1);
            page(l.w,l.h);
            glEnable(GL_TEXTURE_2D);glEnable(GL_BLEND);
            return false;
        }
        if(Look.calm){meadow(l,behind);return true;}
        double t=now,m=calm?0:1;
        int f24=(int)Math.floor(t*24);
        boolean near=scene==MULTI&&sceneTime>CUT_AT;
        double cut=near?sceneTime-CUT_AT:0;
        double flick1=flicker(t,0),flick2=flicker(t,1),l1=light(0,flick1),l2=light(1,flick2);
        double bx=beamX+m*(.0068*noise(t*1.9,11)+.0024*noise(t*6.3,12)),by=beamY+m*(.0092*noise(t*1.6,21)+.0032*noise(t*7.1,22));
        boolean main=scene==SINGLE||scene==MULTI;
        double flare=!main||calm?0:smooth(0,.18,sceneTime)*(scene==MULTI&&near?0:1);
        double push=!main||calm?0:scene==MULTI?(near?.012+cut*.013:0):smooth(.02,1.2,sceneTime)*.05;
        double wx=weaveX(f24),wy=weaveY(f24);
        double panX=m*(-(bx-.5)*.020+.0044*noise(t*.8,51)),panY=m*(-(by-.5)*.014+.0044*noise(t*.7,61));
        double keep=1-push,cx=main?FIGURE[scene][0]:.5,cy=main?FIGURE[scene][1]:.5;
        WoodArt.Uniforms at=WoodArt.at;
        GL20.glUniform4f(at.view,(float)(mix(cx,l.viewX,keep)+wx),(float)(mix(cy,l.viewY,keep)+wy),(float)(l.viewW*keep),(float)(l.viewH*keep));
        GL20.glUniform2f(at.pan,(float)panX,(float)panY);
        double sx=Math.abs(speedX)<.05?0:speedX*m*.005,sy=Math.abs(speedY)<.05?0:speedY*m*.005;
        GL20.glUniform2f(at.smear,(float)sx,(float)sy);
        GL20.glUniform3f(at.beam,(float)bx,(float)by,(float)(beam*(1-.62*clamp(l1))*(1-smooth(0,.45,burn[1]))));
        boolean dark=near||scene==QUIT&&sceneTime>.12||since<0;
        GL20.glUniform1f(at.name,dark?0:(float)(.95*(1-.30*clamp(l1+l2))));
        double nearLight=1.12*flick2;
        GL20.glUniform4f(at.fire,(float)(l1*(1+flare*.7)),(float)(near?nearLight*NEAR_GAIN:1.15*l2*(1+flare*.7)),near?1:0,
            (float)((1+flare*.45)*(behind?.62:1)));
        double a1=clamp(burn[0]*1.6),a2=clamp(burn[1]*1.6);
        GL20.glUniform4f(at.rise,(float)(1-Math.pow(1-burn[0],1.7)),(float)(near?0:a1*(1+flare*.8)),
            (float)(near?1:1-Math.pow(1-burn[1],1.7)),(float)(near?1.1:a2*(1+flare*.8)));
        GL20.glUniform4f(at.box1,FIRE1[0],FIRE1[1],FIRE1[2],FIRE1[3]);
        GL20.glUniform4f(at.box2,FIRE2[0],FIRE2[1],FIRE2[2],FIRE2[3]);
        int frame=calm?9:f24%FRAMES;
        GL20.glUniform4f(at.cell,frame%CELLS_X/(float)CELLS_X,frame/CELLS_X/(float)CELLS_Y,1f/CELLS_X,1f/CELLS_Y);
        GL20.glUniform2f(at.glow,(float)(near?0:l1*(1+flare)),(float)(near?1.1*flick2:l2*(1+flare)));
        double dust=calm?3:f24;
        GL20.glUniform2f(at.grainO,(float)hash(dust),(float)hash(dust+99));
        GL20.glUniform1f(at.grainA,1);
        glDisable(GL_BLEND);
        glColor4f(1,1,1,1);
        page(l.w,l.h);
        GL20.glUseProgram(0);
        glEnable(GL_BLEND);
        return true;
    }
    // ---- the meadow

    private static final java.util.Random DICE=new java.util.Random();
    private double wind,lookX,lookY,open=1,blink=-9,next=4;
    /** The sun closes its eyes for a moment. */
    void blink(){if(wind-blink>.5)blink=wind;}
    private double frameX,frameY,frameW,frameH;
    /** Everything in it stands still while the window is not in front, and with less movement. */
    private void air(WoodLayout l,int chosen,double px,double py,boolean steer,boolean keys,double dt){
        if(!org.lwjgl.opengl.Display.isActive())return;
        double x=0,y=0;
        if(keys&&chosen!=NONE){px=(l.box[chosen][0]+l.box[chosen][2]/2)*l.u;py=(l.box[chosen][1]+l.box[chosen][3]/2)*l.u;steer=true;}
        if(steer){
            frame(l);x=(frameX+(px/l.w-.5)*frameW-.635)*3.2;y=(frameY+(py/l.h-.5)*frameH-.318)*2.6;
            double far=Math.sqrt(1+x*x+y*y);x/=far;y/=far;
        }
        if(calm){lookX=lookY=0;open=1;return;}
        double near=1-Math.exp(-dt*7);
        lookX+=(x-lookX)*near;lookY+=(y-lookY)*near;
        wind+=dt;
        if(wind>next){blink=wind;next=wind+3.5+DICE.nextDouble()*5;}
        double t=(wind-blink)/.20,shut=t<0||t>1?0:Math.sin(t*Math.PI);
        if(scene==QUIT)shut=Math.max(shut,smooth(0,.16,sceneTime));
        open=1-shut*shut*(3-2*shut);
    }
    /** What part of the meadow is seen: all of it if it fits, and the letters in line with the buttons. */
    private void frame(WoodLayout l){
        double wide=l.w*9.0/(l.h*16.0);
        frameW=Math.min(1,wide);frameH=Math.min(1,1/wide);
        frameX=Math.max(frameW/2,Math.min(1-frameW/2,.0365+frameW*(.5-l.box[SINGLE][0]*l.u/l.w)));
        frameY=Math.max(frameH/2,Math.min(1-frameH/2,.513+frameH*(.5-l.box[SINGLE][1]*l.u/l.h)));
    }
    private void meadow(WoodLayout l,boolean behind){
        WoodArt.Uniforms at=WoodArt.at;
        frame(l);
        GL20.glUniform4f(at.view,(float)frameX,(float)frameY,(float)frameW,(float)frameH);
        GL20.glUniform2f(at.pan,(float)(-lookX*.0055),(float)(-lookY*.0040));
        // One round of the clouds takes about nine minutes, so the numbers may start over after a day.
        GL20.glUniform4f(at.air,(float)(wind*.0018%1),(float)(wind*.95%(2*Math.PI*100)),calm?0:.0026f,behind?.52f:1);
        GL20.glUniform3f(at.eyes,(float)lookX,(float)lookY,(float)open);
        glDisable(GL_BLEND);
        glColor4f(1,1,1,1);
        page(l.w,l.h);
        GL20.glUseProgram(0);
        glEnable(GL_BLEND);
    }
    private static void page(int w,int h){
        glBegin(GL_QUADS);
        glTexCoord2f(0,1);glVertex2f(0,0);
        glTexCoord2f(0,0);glVertex2f(0,h);
        glTexCoord2f(1,0);glVertex2f(w,h);
        glTexCoord2f(1,1);glVertex2f(w,0);
        glEnd();
    }
    private double weaveX(int f){return calm?0:.0007*noise(f*.7,31);}
    private double weaveY(int f){return calm?0:.0012*noise(f*.7,41);}
    private double flicker(double t,int k){return calm?1:1+.13*noise(t*7+k*50,1)+.10*noise(t*13+k*90,4);}
    /** How bright a fire is. It flares a little while it catches. */
    private double light(int k,double flick){
        double p=burning[k],flash=p>0&&p<1.4&&!calm?.30*smooth(0,.3,p)*(1-smooth(.35,1.2,p)):0;
        return (1-Math.pow(1-burn[k],2.2))*(flick+flash);
    }

    /** How much of the buttons is seen: they go while a scene plays. */
    float buttons(){
        if(calm||scene==NONE)return 1;
        boolean cut=scene==MULTI&&!Look.calm;
        double from=cut?CUT_AT-.05:.10,to=cut?CUT_AT:.28;
        return scene==SINGLE||scene==MULTI||scene==QUIT?(float)(1-smooth(from,to,sceneTime)):1;
    }
    /** The sparks over the fires. Their dot is bound by the caller. */
    void sparks(WoodLayout l){
        boolean near=scene==MULTI&&sceneTime>CUT_AT;
        if(calm||Look.calm)return;
        if(burn[0]<.12&&burn[1]<.12&&!near)return;
        glBlendFunc(GL_SRC_ALPHA,GL_ONE);
        glBegin(GL_QUADS);
        for(int k=0;k<2;k++){
            double strength=near?k:burn[k];
            if(strength<.12)continue;
            float[] b=k==1?FIRE2:FIRE1;
            for(int n=0;n<30;n++){
                double period=1.5+hash(n+k*40)*1.6,phase=now/period+hash(n*3.1+k),life=phase-Math.floor(phase);
                double id=Math.floor(phase)*31+n+k*500;
                if(hash(id+.5)>strength*.85)continue;
                double x0=mix(b[0],b[2],.28+.44*hash(id)),y0=mix(b[1],b[3],.35+.55*hash(id+7)),side=(hash(id+2)-.42)*.10,up=.16+.42*hash(id+4);
                double later=life+.012;
                double ax=l.across(x0+side*life+.012*Math.sin(life*9+id)*life),ay=l.down(y0-up*life);
                double bx=l.across(x0+side*later+.012*Math.sin(later*9+id)*later),by=l.down(y0-up*later);
                double length=Math.hypot(bx-ax,by-ay)*1.9+l.h*.003,bright=(1-life)*(.5+.5*hash(id+9))*smooth(0,.06,life);
                double half=l.h*(.0022+.0022*hash(id+5)),turn=Math.atan2(by-ay,bx-ax),c=Math.cos(turn),q=Math.sin(turn);
                // Brighter than white is allowed in the design, so two of the three colours stop at full strength here.
                glColor4f(1,(float)(.62/1.6),(float)(.16/1.6),(float)Math.min(1,1.6*bright));
                corner(ax,ay,-length/2,-half,c,q,0,0);
                corner(ax,ay,-length/2,half,c,q,0,1);
                corner(ax,ay,length/2,half,c,q,1,1);
                corner(ax,ay,length/2,-half,c,q,1,0);
            }
        }
        glEnd();
        glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
    }
    private static void corner(double x,double y,double dx,double dy,double c,double s,float u,float v){
        glTexCoord2f(u,v);glVertex2f((float)(x+dx*c-dy*s),(float)(y+dx*s+dy*c));
    }
}
