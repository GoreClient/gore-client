package dev.goreclient.port1710.studio;

import dev.goreclient.port1710.hud.HudProfiles.Widget;
import dev.goreclient.port1710.studio.StudioConfig.Mod;
import java.nio.ByteBuffer;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;

/** One lazily uploaded coverage atlas. Each symbol costs a single textured quad. */
public enum ModuleGlyph {
    CAMERA, FOV, ZOOM, EYE, MOUSE, SPRINT, SUN, CLOCK, BOX, TARGET,
    CHAT, BOARD, TAB, TRAIL, PIN, GAUGE, COORDS, COMPASS, MEMORY,
    SIGNAL, CLICKS, FOOD, EFFECTS, POTION, SPRINT_STATUS, MODULES,
    PERFORMANCE, CONTROLS, HUD_LAYOUT, SETTINGS, ANIMATIONS, NAMETAG, CAPE, ARMOR, KEYSTROKES, SPEED,
    PARTY, MARKER, TEAM, MUSIC, TNT, BARRIER, HEART;

    private static final int SIDE=1024, CELL=80, SIZE=72, COLUMNS=12;
    private static int atlas;

    public static ModuleGlyph forMod(Mod mod) {
        switch (mod) {
            case HURT: return CAMERA;
            case FOV: return FOV;
            case ZOOM: return ZOOM;
            case FREELOOK: return EYE;
            case HIT_DELAY_FIX: case RAW: return MOUSE;
            case CHUNK_FADE: return COORDS;
            case PARTY: return PARTY;
            case PING: return MARKER;
            case TEAM_TAGGER: return TEAM;
            case CENTERED_INVENTORY: return MODULES;
            case OPTIFINE_CAPES: return MODULES;
            case TNT_TIMER: return TNT;
            case HUNGER_SATURATION: return FOOD;
            case CLEAR_GLASS: return BOX;
            case BLOCKHIT_SOUND: return TARGET;
            case CLIPS: return CAMERA;
            case CUSTOM_SKY: case NO_FOG: return SUN;
            case NO_PARTICLES: return EFFECTS;
            case SPRINT: return SPRINT;
            case BRIGHT: return SUN;
            case TIME: return CLOCK;
            case HITBOX: return BOX;
            case CROSSHAIR: return TARGET;
            case CHAT: return CHAT;
            case BOARD: return BOARD;
            case TAB: return TAB;
            case BLUR: return TRAIL;
            case WAYPOINTS: return PIN;
            case ANIMATIONS: return ANIMATIONS;
            case NAMETAGS: return NAMETAG;
            case VANILLA_HUD: return HUD_LAYOUT;
            case WEATHER: return SUN;
            case ENCHANT_LEVELS: return BOARD;
            case NIGHT_VISION: return POTION;
            case OVERLAYS: return HUD_LAYOUT;
            case MODERN_KEYBINDS: return KEYSTROKES;
            case VIGNETTE: return EYE;
            case SCROLL: return MOUSE;
            case CAPE_MOTION: return CAPE;
            case ITEM_POSE: return ANIMATIONS;
            case BLOCK_HIGHLIGHT: return BOX;
            case DAMAGE_TINT: return EFFECTS;
            case GLINT_COLOR: return ARMOR;
            case WORLD_COLOR: return EYE;
            case PARTICLE_STYLE: return TRAIL;
            case ENHANCED_AO: return PERFORMANCE;
        }
        throw new AssertionError(mod);
    }

    public static ModuleGlyph forWidget(Widget widget) {
        switch (widget) {
            case FPS: return GAUGE;
            case COORDINATES: return COORDS;
            case DIRECTION: return COMPASS;
            case HEAP: return MEMORY;
            case PING: return SIGNAL;
            case CPS: return CLICKS;
            case SATURATION: return FOOD;
            case HEALTH: return HEART;
            case REACH: return TARGET;
            case EFFECTS: return EFFECTS;
            case POTIONS: return POTION;
            case SPRINT: return SPRINT_STATUS;
            case ARMOR: return ARMOR;
            case KEYSTROKES: return KEYSTROKES;
            case SPEED: return SPEED;
            case COMPASS: return COMPASS;
            case MEDIA: return MUSIC;
            case BIOME: return SUN;
            case ENTITIES: return GAUGE;
            case CLOCK: case GAME_CLOCK: case DAY: return CLOCK;
            case CHUNK: return COORDS;
            case PARTY: return PARTY;
            case SERVER: return SIGNAL;
            case RESOURCE_PACK: case FREE_SLOTS: return BOX;
            case HELD_COUNT: return ARMOR;
            case SESSION: return CLOCK;
            case CUSTOM_TEXT: case CUSTOM_TEXT_2: case CUSTOM_TEXT_3: case CUSTOM_TEXT_4: case CUSTOM_TEXT_5: case CUSTOM_TEXT_6: case CUSTOM_TEXT_7: case CUSTOM_TEXT_8: return CHAT;
        }
        throw new AssertionError(widget);
    }

    public void draw(int centerX, int top, int color) {
        draw(centerX, top, color, 2);
    }

    public void draw(int centerX,int top,int color,int scale) {
        int width=9*scale;
        float x=centerX-width*.5f;
        float u=(ordinal()%COLUMNS*CELL+4f)/SIDE;
        float v=(ordinal()/COLUMNS*CELL+4f)/SIDE;
        float size=SIZE/(float)SIDE;
        GL11.glPushAttrib(GL11.GL_TEXTURE_BIT|GL11.GL_ENABLE_BIT|GL11.GL_COLOR_BUFFER_BIT|GL11.GL_CURRENT_BIT);
        try {
            // Vanilla entity overlays leave COMBINE on unit 0. Multiplying the
            // zero RGB of an alpha-only atlas turns every icon black. MODULATE
            // uses the tint for RGB and the atlas only for coverage.
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV,GL11.GL_TEXTURE_ENV_MODE,GL11.GL_MODULATE);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA,GL11.GL_ONE_MINUS_SRC_ALPHA);
            if(atlas==0)upload();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D,atlas);
            GL11.glColor4f((color>>16&255)/255f,(color>>8&255)/255f,(color&255)/255f,(color>>>24)/255f);
            GL11.glBegin(GL11.GL_QUADS);
            GL11.glTexCoord2f(u,v+size);GL11.glVertex2f(x,top+width);
            GL11.glTexCoord2f(u+size,v+size);GL11.glVertex2f(x+width,top+width);
            GL11.glTexCoord2f(u+size,v);GL11.glVertex2f(x+width,top);
            GL11.glTexCoord2f(u,v);GL11.glVertex2f(x,top);
            GL11.glEnd();
        }finally{GL11.glPopAttrib();}
    }

    private static void upload(){
        ByteBuffer alpha=BufferUtils.createByteBuffer(SIDE*SIDE);
        for(ModuleGlyph glyph:values()){
            int x0=glyph.ordinal()%COLUMNS*CELL+4;
            int y0=glyph.ordinal()/COLUMNS*CELL+4;
            Mark mark=glyph.design();
            for(int y=0;y<SIZE;y++)for(int x=0;x<SIZE;x++){
                int hits=0;
                for(int j=0;j<2;j++)for(int i=0;i<2;i++)
                    if(mark.at((x+i*.5+.25)/8,(y+j*.5+.25)/8))hits++;
                alpha.put((y0+y)*SIDE+x0+x,(byte)(hits*255/4));
            }
        }
        atlas=GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D,atlas);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,GL11.GL_LINEAR_MIPMAP_LINEAR);
        // Downsample the coverage, not the path coordinates. Four pixels of gutter
        // leave each icon isolated even at the smallest gear size.
        for(int level=0,size=SIDE;level<=3;level++,size/=2){
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D,level,GL11.GL_ALPHA8,size,size,0,GL11.GL_ALPHA,GL11.GL_UNSIGNED_BYTE,alpha);
            if(level==3)break;
            for(int y=0;y<size;y+=2)for(int x=0;x<size;x+=2){
                int p=y*size+x;
                int sum=(alpha.get(p)&255)+(alpha.get(p+1)&255)+(alpha.get(p+size)&255)+(alpha.get(p+size+1)&255);
                alpha.put(y/2*(size/2)+x/2,(byte)((sum+2)/4));
            }
        }
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D,org.lwjgl.opengl.GL12.GL_TEXTURE_MAX_LEVEL,3);
    }

    private interface Mark { boolean at(double x,double y); }
    private static Mark line(double ax,double ay,double bx,double by){
        double dx=bx-ax,dy=by-ay,den=dx*dx+dy*dy;
        return (x,y)->{
            double t=den==0?0:Math.max(0,Math.min(1,((x-ax)*dx+(y-ay)*dy)/den));
            double px=x-ax-t*dx,py=y-ay-t*dy;
            return px*px+py*py<=.1521;
        };
    }
    private static Mark path(double... xy){
        Mark[] segments=new Mark[xy.length/2-1];
        for(int i=0;i<segments.length;i++)segments[i]=line(xy[i*2],xy[i*2+1],xy[i*2+2],xy[i*2+3]);
        return any(segments);
    }
    private static Mark any(Mark... marks){
        return (x,y)->{for(Mark mark:marks)if(mark.at(x,y))return true;return false;};
    }
    private static Mark rect(double x,double y,double w,double h){
        return path(x,y,x+w,y,x+w,y+h,x,y+h,x,y);
    }
    private static Mark ring(double cx,double cy,double radius){
        return (x,y)->Math.abs(Math.hypot(x-cx,y-cy)-radius)<=.39;
    }
    private static Mark filledRect(double x,double y,double w,double h){
        return (px,py)->px>=x&&px<=x+w&&py>=y&&py<=y+h;
    }
    private static Mark gauge(){
        return (x,y)->{
            double dx=x-4.5,dy=y-6.4,r=Math.hypot(dx,dy);
            if(dy>0||r<2.45||r>3.65)return false;
            double a=Math.atan2(-dy,dx);
            return Math.abs(a-Math.PI/4)>.075&&Math.abs(a-Math.PI/2)>.075
                &&Math.abs(a-3*Math.PI/4)>.075;
        };
    }
    private static Mark dot(double cx,double cy,double radius){
        return (x,y)->(x-cx)*(x-cx)+(y-cy)*(y-cy)<=radius*radius;
    }
    private Mark design(){
        switch(this){
            case CAMERA: return any(path(1,2.5,2.8,2.5,3.5,1.4,5.5,1.4,6.2,2.5,8,2.5,8,7.5,1,7.5,1,2.5),ring(4.5,5,1.55));
            case FOV: return any(path(1,3.3,1,1.5,3,1.5),path(8,3.3,8,1.5,6,1.5),path(1,5.7,1,7.5,3,7.5),path(8,5.7,8,7.5,6,7.5),dot(4.5,4.5,.65));
            case ZOOM: return any(ring(3.7,3.7,2.65),line(5.6,5.6,8,8),line(2.4,3.7,5,3.7),line(3.7,2.4,3.7,5));
            case EYE: return any(path(.8,4.5,2.6,2.5,4.5,1.9,6.4,2.5,8.2,4.5,6.4,6.5,4.5,7.1,2.6,6.5,.8,4.5),ring(4.5,4.5,1.15));
            case MOUSE: return any(path(4.5,.9,6.2,1.4,7,3,7,6.5,6,7.8,4.5,8.1,3,7.8,2,6.5,2,3,2.8,1.4,4.5,.9),line(2,3.6,7,3.6),line(4.5,1,4.5,3.5));
            case SPRINT: return any(dot(6.5,1.3,.9),path(5.8,3,4.3,4.5,6.2,5.6,7.5,8),path(4.3,4.5,3.3,6.7,1.2,7.8),path(5.8,3,7.2,3.8,8,3.2),path(5.8,3,3.9,2.5,2.5,3.7));
            case SUN: return any(ring(4.5,4.5,1.9),line(4.5,.6,4.5,1.4),line(4.5,7.6,4.5,8.4),line(.6,4.5,1.4,4.5),line(7.6,4.5,8.4,4.5),line(1.7,1.7,2.3,2.3),line(6.7,6.7,7.3,7.3),line(1.7,7.3,2.3,6.7),line(6.7,2.3,7.3,1.7));
            case CLOCK: return any(ring(4.5,4.5,3.4),path(4.5,2,4.5,4.5,6.3,5.6));
            case BOX: return any(path(1,2.6,4.5,.9,8,2.6,8,6.4,4.5,8.1,1,6.4,1,2.6,4.5,4.4,8,2.6),line(4.5,4.4,4.5,8.1));
            case TARGET: return any(ring(4.5,4.5,2.6),line(4.5,.6,4.5,2.1),line(4.5,6.9,4.5,8.4),line(.6,4.5,2.1,4.5),line(6.9,4.5,8.4,4.5),dot(4.5,4.5,.55));
            case CHAT: return any(path(1,1.5,8,1.5,8,6.2,4,6.2,2,8,2,6.2,1,6.2,1,1.5),line(2.6,3.2,6.4,3.2),line(2.6,4.6,5.3,4.6));
            case BOARD: return any(rect(1,1,7,7),line(2.5,3,6.5,3),line(2.5,4.5,5.5,4.5),line(2.5,6,6.5,6));
            case TAB: return any(rect(1,1,7,7),line(1,3.4,8,3.4),line(4.5,3.4,4.5,8),line(1,5.7,8,5.7));
            case TRAIL: return any(path(.8,2.5,3.2,2.5),path(.8,4.5,5.5,4.5),path(.8,6.5,3.2,6.5),path(5,1.5,8,4.5,5,7.5));
            case PIN: return any(path(4.5,8,1.7,4.7,1.6,3.2,2.5,1.6,4.5,.9,6.5,1.6,7.4,3.2,7.3,4.7,4.5,8),ring(4.5,3.5,1.1));
            case GAUGE: return any(gauge(),line(4.5,6.4,6.7,3.9),dot(4.5,6.4,.9));
            case COORDS: return any(path(4.5,6,4.5,.9,3.2,2.2),line(4.5,.9,5.8,2.2),path(8,4.1,4.5,6,1,4.1),line(4.5,6,4.5,8),path(1,6.2,4.5,8.1,8,6.2));
            case COMPASS: return any(ring(4.5,4.5,3.5),path(6.5,2.5,5.5,5.5,2.5,6.5,3.5,3.5,6.5,2.5));
            case MEMORY: return any(rect(2,2,5,5),rect(3.3,3.3,2.4,2.4),line(3,.7,3,2),line(6,.7,6,2),line(3,7,3,8.3),line(6,7,6,8.3),line(.7,3,2,3),line(7,3,8.3,3),line(.7,6,2,6),line(7,6,8.3,6));
            case SIGNAL: return any(line(1.4,7.7,1.4,6.2),line(3.5,7.7,3.5,4.6),line(5.5,7.7,5.5,2.8),line(7.6,7.7,7.6,1.1));
            case CLICKS: return any(path(2.4,2.1,2.9,7.7,4.4,6.1,6.1,8.2,7.3,7.2,5.6,5.1,7.7,4.6,2.4,2.1),line(2.5,.3,2.5,.8),line(.6,.7,1.2,1.3),line(.4,2.8,1.1,2.7),line(4.3,1.2,4.9,.6));
            case FOOD: return any(path(3.7,5.6,3.1,3.7,4.2,1.5,6.3,1,8,2.8,7.5,5.1,5.2,6.2,3.7,5.6),path(3.7,5.6,2.5,6.8,1.7,6.4,.9,7.4,1.9,8.1,2.8,7.6,3.7,6.5));
            case EFFECTS: return any(line(4.5,.7,4.5,3.8),line(3,2.25,6,2.25),line(2,4.8,2,8),line(.5,6.4,3.5,6.4),line(7,4.2,7,7.4),line(5.5,5.8,8.5,5.8));
            case POTION: return any(path(3,1,6,1,6,2,5.6,2,5.6,3.5,7.5,5.5,7.5,7.5,6.4,8,2.6,8,1.5,7.5,1.5,5.5,3.4,3.5,3.4,2,3,2,3,1),line(2.2,5.5,6.8,5.5));
            case SPRINT_STATUS: return any(path(1.5,4.3,4.5,1.2,7.5,4.3),path(1.5,7.5,4.5,4.4,7.5,7.5));
            case MODULES: return any(filledRect(.9,.9,2.9,2.9),filledRect(5.2,.9,2.9,2.9),filledRect(.9,5.2,2.9,2.9),filledRect(5.2,5.2,2.9,2.9));
            case PERFORMANCE: return path(5.1,.8,2,4.8,4.4,4.8,3.9,8.2,7,4,4.6,4,5.1,.8);
            case CONTROLS: return any(rect(.9,2,7.2,5),line(2.3,3.5,2.3,3.5),line(4.5,3.5,4.5,3.5),line(6.7,3.5,6.7,3.5),line(2.3,5.3,6.7,5.3));
            case HUD_LAYOUT: return any(rect(.9,.9,7.2,7.2),rect(2.2,2.2,2,1.6),rect(4.8,5.2,2,1.6));
            case SETTINGS: return any(ring(4.5,4.5,2.7),ring(4.5,4.5,1.05),line(4.5,.7,4.5,1.8),line(4.5,7.2,4.5,8.3),line(.7,4.5,1.8,4.5),line(7.2,4.5,8.3,4.5),line(1.8,1.8,2.6,2.6),line(6.4,6.4,7.2,7.2),line(1.8,7.2,2.6,6.4),line(6.4,2.6,7.2,1.8));
            case ANIMATIONS: return any(path(2.3,5.3,6.5,1.1,8.1,.9,7.9,2.5,3.7,6.7),line(1.5,4.5,4.5,7.5),line(3,6,1.1,7.9),dot(1.1,7.9,.63));
            case NAMETAG: return any(path(.9,2.8,6.7,2.8,8.2,4.5,6.7,6.2,.9,6.2,.9,2.8),dot(2.6,4.5,.6),line(4.1,4.5,5.8,4.5));
            case CAPE: return any(path(2.7,1.1,6.3,1.1,7.8,7.9,1.2,7.9,2.7,1.1),line(3.4,2.4,3,6.8),line(5.6,2.4,6,6.8));
            case ARMOR: return any(path(.8,3,2.4,1.4,3.6,1,4.5,2.35,5.4,1,6.6,1.4,8.2,3,7,4.7,6.5,4.2,6.5,8,2.5,8,2.5,4.2,2,4.7,.8,3),line(4.5,2.35,4.5,4.45));
            case KEYSTROKES: return any(rect(3.15,1.2,2.7,2.7),rect(.15,4.7,2.6,2.7),rect(3.15,4.7,2.7,2.7),rect(6.25,4.7,2.6,2.7),line(4.5,2.1,4.5,2.9));
            case SPEED: return any(path(5.35,1.1,2.95,4.3,5.45,4.3,4.65,7.9,8.2,3.6,5.7,3.6,6.25,1.1,5.35,1.1),line(.8,3.3,2.4,3.3),line(.8,5,2.65,5),line(1.65,6.7,3.1,6.7));
            // Three joined shards, a cut diamond with its shadow on the ground, and the chevron drawn over teammates.
            case PARTY: return any(path(4.5,.8,6.1,2.7,4.5,4.6,2.9,2.7,4.5,.8),path(2.3,4.5,3.9,6.4,2.3,8.2,.7,6.4,2.3,4.5),path(6.7,4.5,8.3,6.4,6.7,8.2,5.1,6.4,6.7,4.5));
            case MARKER: return any(path(4.5,.7,7.2,3.7,4.5,6.7,1.8,3.7,4.5,.7),dot(4.5,3.7,.75),line(2.2,8.2,6.8,8.2));
            case TEAM: return any(path(1,1.6,4.5,4.9,8,1.6),path(1,4.4,4.5,7.7,8,4.4));
            case MUSIC: return any(dot(2.2,7,1.25),dot(6.5,6.1,1.25),line(3.05,6.9,3.05,1.9),line(7.35,6,7.35,1),line(3.05,1.9,7.35,1),line(3.05,3.2,7.35,2.3));
            case TNT: return any(rect(1.2,3.8,6.6,4.2),line(3.4,3.8,3.4,8),line(5.6,3.8,5.6,8),path(4.5,3.8,4.5,2.4,5.2,1.6,6.4,1.4),dot(7.2,1.2,.6));
            case BARRIER: return any(ring(4.5,4.5,3.5),line(2.1,2.1,6.9,6.9));
            case HEART: return path(4.5,8,1.1,4.7,.8,3,2,1.4,3.6,1.5,4.5,2.8,5.4,1.5,7,1.4,8.2,3,7.9,4.7,4.5,8);
            default: throw new AssertionError(this);
        }
    }
}
