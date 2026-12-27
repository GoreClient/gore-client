package gg.gore.menu;

import dev.goreclient.port1710.studio.StudioColors;
import dev.goreclient.port1710.studio.StudioConfig;

/**
 * Which look Gore's menus have: Gore, with blood, or one of the two calm ones without any. The calm ones are dark, flat and
 * take a color the player picks. Places and behaviour are the same in all of them. The colors are kept in {@link Iron} and
 * here, where every screen reads them.
 */
public final class Look {
    public static final int GORE=0,SUN=1,HANNAH=2;
    /** What the player sees in the settings, in the order of the numbers above. To swap or change the names, only change this line. */
    public static final String[] NAMES={"Gore","Sun mode","Hannah mode"};
    /** The color each calm look starts with. */
    private static final int[] FIRST={0,StudioConfig.SUN_COLOR,StudioConfig.HANNAH_COLOR};
    /** What is offered next to it. Any other color works too. */
    private static final int[] MORE={0xffd8b56c,0xffd98f62,0xffd38aa0,0xffab9bd0,0xff86aed2,0xff8fb886,0xffd3cdbf};

    static int theme;
    /** True for the two looks without blood. */
    static boolean calm;
    /** The player's color, light enough for words and lines on the dark window. */
    static int accent;
    /** The window, its top, a part, a part under the mouse, a part that is on, a hole, thin lines, big buttons. */
    static int win,head,tile,warm,lit,field,edge,key,keyWarm;
    private static int chosen;
    private static boolean known;

    private Look(){}
    public static int theme(){return theme;}

    /** Takes over what the player chose. Called for each picture; does nothing when nothing changed. */
    static void follow(){
        int now=StudioConfig.menuTheme,color=now==GORE?0:StudioColors.argb(StudioConfig.menuColor(now));
        if(known&&now==theme&&color==chosen)return;
        known=true;
        wear(now,color);
    }
    static void wear(int now,int color){
        theme=now;chosen=color;calm=now!=GORE;
        if(calm)calm(now==SUN,color);else gore();
    }
    /** The colors that stand next to the setting: first the one this look starts with. */
    public static int[] colors(int look){
        int[] out=new int[MORE.length];
        out[0]=FIRST[look];
        int n=1;
        for(int c:MORE)if(c!=out[0]&&n<out.length)out[n++]=c;
        return out;
    }

    static void gore(){
        Iron.INK=0xfff3e9da;Iron.LIT=0xfffff6e8;Iron.MUTED=0xffb9ada4;Iron.CARD=0xffcdc2b8;Iron.SOFT=0xffc4b9af;Iron.DIM=0xff968b86;
        Iron.LABEL=0xffddd2c6;Iron.KEY=0xffe3d8cc;Iron.IDLE=0xffa39894;Iron.CLOT=0xff2a0406;
        Iron.ON=Iron.ON_WORD=Iron.ON_ICON=0xfffff6e8;Iron.ON_SOFT=0xffffe9d8;Iron.ON_CLOSE=0xffffd9c8;
        Iron.IDLE_HOT=0xffdcd1c5;Iron.DEAD=0xff5d5250;Iron.COG=0xff9d928d;Iron.CAP=0xffa2968f;Iron.PALE=0xffd8cdc1;
        Iron.NIGHT=0xff070405;Iron.PIT=0xff0a0607;Iron.RIMMED=0xff0b0708;Iron.MODEL=0xff1a1416;Iron.PAPER=0xffded5cc;
        Iron.WIRE=0xfff0202a;Iron.WASH=0xffa10d16;Iron.SELECT=0xffc4121b;Iron.AIM=0xffb3121f;Iron.AIM_EDGE=0xffe0323f;
        Iron.CELL=0xff201719;Iron.CELL_LINE=0xff302125;Iron.CELL_MIDDLE=0xff4b2226;Iron.CELL_HOT=0xff7a1a20;Iron.CELL_OFF=0xffffc9bd;
    }

    /** Sun mode is graphite, Hannah mode is dark moss. */
    private static void calm(boolean sun,int color){
        int ink,mut,dim;
        if(sun){
            win=0xff18191b;head=0xff1c1d20;tile=0xff222326;lit=0xff2a2a2d;field=0xff111214;edge=0xff2f3135;key=0xff1c1d20;
            ink=0xffdcdbd6;mut=0xffa5a6a7;dim=0xff919395;
        }else{
            win=0xff151916;head=0xff191e1a;tile=0xff1f2521;lit=0xff2b332d;field=0xff0f1310;edge=0xff2c352f;key=0xff1a1f1b;
            ink=0xffd9ddd5;mut=0xffa0a89f;dim=0xff8d968d;
        }
        warm=mix(tile,0xffffffff,.055f);keyWarm=mix(key,0xffffffff,.06f);
        accent=lift(color,.34);
        Iron.INK=ink;Iron.LIT=mix(ink,0xffffffff,.45f);Iron.MUTED=Iron.CARD=Iron.SOFT=Iron.IDLE=Iron.ON_SOFT=mut;Iron.DIM=Iron.COG=Iron.CAP=dim;
        Iron.LABEL=mix(mut,ink,.65f);Iron.KEY=Iron.PALE=Iron.IDLE_HOT=Iron.ON_CLOSE=ink;
        // In Sun mode words on a part that is on take the color, in Hannah mode the bar next to them does.
        Iron.ON=sun?lift(color,.45):Iron.LIT;Iron.ON_WORD=Iron.LIT;Iron.ON_ICON=accent;Iron.CLOT=0;
        Iron.DEAD=mix(tile,dim,.42f);
        Iron.NIGHT=0xff050607;Iron.PIT=field;Iron.RIMMED=mix(field,0xff000000,.35f);Iron.MODEL=tile;Iron.PAPER=0xffd5d6d2;
        Iron.WIRE=Iron.AIM_EDGE=accent;
        // Behind light words: never brighter than they can stand.
        Iron.SELECT=Iron.WASH=Iron.AIM=lift(sink(color,.085),.03);
        Iron.CELL=tile;Iron.CELL_LINE=mix(tile,0xffffffff,.05f);
        Iron.CELL_MIDDLE=mix(tile,accent,.25f);Iron.CELL_HOT=mix(tile,accent,.55f);Iron.CELL_OFF=mix(ink,accent,.45f);
    }

    /** How bright a color looks, 0 to 1. The same measure that says whether words can be read. */
    static double light(int color){return .2126*part(color>>16&255)+.7152*part(color>>8&255)+.0722*part(color&255);}
    private static double part(int v){double c=v/255.0;return c<=.04045?c/12.92:Math.pow((c+.055)/1.055,2.4);}
    /** The same color, made lighter until it can be seen on the dark window. */
    public static int lift(int color,double least){
        int out=color;
        for(int i=1;i<=50&&light(out)<least;i++)out=mix(color,0xffffffff,i/50f);
        return out;
    }
    private static int sink(int color,double most){
        int out=color;
        for(int i=1;i<=50&&light(out)>most;i++)out=mix(color,0xff000000,i/50f);
        return out;
    }
    /** Own copy of {@link Iron#blend}: the startup screen uses this class before the menus are loaded. */
    private static int mix(int from,int to,float t){
        int out=0;
        for(int s=0;s<32;s+=8){int a=from>>>s&255,b=to>>>s&255;out|=Math.round(a+(b-a)*t)<<s;}
        return out;
    }
}
