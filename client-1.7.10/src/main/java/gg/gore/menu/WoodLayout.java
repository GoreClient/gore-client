package gg.gore.menu;

/**
 * Where everything on the main menu sits. Made once for each window size, shared by paint and input. The wood is in real
 * pixels, the buttons in the design pixels of {@link Iron}, {@link #u} real pixels each.
 */
final class WoodLayout {
    static final int SINGLE=0,MULTI=1,GORE=2,COSMETICS=3,OPTIONS=4,LANGUAGE=5,QUIT=6,ACCOUNT=7,ITEMS=8,NONE=-1;
    /** Where the picture of the wood has its straw figures and their flames: left, top, right, bottom. */
    static final float[] FIRE1={.27535796f,.03240156f,.5278718f,.74358064f},FIRE2={.5274852f,.0957523f,.76325506f,.7379581f};
    static final double[][] FIGURE={{.40161487,.47333259},{.64537013,.4939199}};
    /** The carved name in the picture with its drips: left, top, right, bottom. */
    static final float[] NAME={.0606f,.268f,.2324f,.528f};
    /** Heights of the buttons and the space between them, when the window is high enough. */
    static final float BIG=70,ROW=54,GAP=10;
    /** Distance to the edges of the window, and the room the two version lines take in the bottom right corner. */
    static final float EDGE=48,LINES_W=230,LINES_H=52;

    final int w,h;
    /** Centre and size of the part of the picture that is seen, for windows wider or narrower than 16:9. */
    final double viewX,viewY,viewW,viewH;
    /** Real pixels in one design pixel, and the window in design pixels. */
    final float u,W,H;
    /** Left, top, width, height of every button. */
    final float[][] box=new float[ITEMS][];

    WoodLayout(int w,int h){
        this.w=w;this.h=h;
        double a=(double)w/h,wide=16/9.0,zoom=1/1.055;
        if(a>=wide){viewW=zoom;viewH=zoom*wide/a;viewX=.5;viewY=.5+.015*Math.max(0,Math.min(1,(a-wide)*2));}
        else{viewH=zoom;viewW=zoom*a/wide;viewY=.5;
            // Narrow windows lose the right side first. The second figure always stays in.
            viewX=Math.max(.034+viewW/2,FIGURE[1][0]-.36*viewW);}
        u=Iron.unit(w,h);W=w/u;H=h/u;
        // One column on the dark tree, as wide as the carved name above it and built like the Esc menu.
        float x=Math.max(16,(float)across(NAME[0])/u),full=Math.max(300,(float)across(NAME[2])/u-x),half=(full-GAP)/2;
        float top=(float)down(NAME[3])/u,k=Math.min(1,(H-32-top)/(2*BIG+3*ROW+4*GAP));
        float big=BIG*k,row=ROW*k,gap=GAP*k,y=top;
        box[SINGLE]=new float[]{x,y,full,big};y+=big+gap;
        box[MULTI]=new float[]{x,y,full,big};y+=big+gap;
        box[GORE]=new float[]{x,y,half,row};box[COSMETICS]=new float[]{x+half+GAP,y,half,row};y+=row+gap;
        box[OPTIONS]=new float[]{x,y,half,row};box[LANGUAGE]=new float[]{x+half+GAP,y,half,row};y+=row+gap;
        box[QUIT]=new float[]{x,y,full,row};
        // Above the name, or in the other corner when the window is so wide that the name starts right at the top.
        float room=(float)down(NAME[1])/u-12-76;
        box[ACCOUNT]=room>=12?new float[]{x,Math.min(EDGE,room),full,76}:new float[]{W-EDGE-300,24,300,76};
    }
    /** From a place in the picture to a place on the screen. */
    double across(double px){return ((px-viewX)/viewW+.5)*w;}
    double down(double py){return ((py-viewY)/viewH+.5)*h;}

    /** px, py: real pixels. */
    int hit(double px,double py){
        double x=px/u,y=py/u;
        for(int i=0;i<ITEMS;i++){
            float[] b=box[i];
            if(x>=b[0]&&y>=b[1]&&x<b[0]+b[2]&&y<b[1]+b[3])return i;
        }
        return NONE;
    }
    static int tab(int now,int step){return now<0?(step<0?ITEMS-1:0):Math.floorMod(now+step,ITEMS);}
    /** Arrow keys go to the button that lies in that direction: 0 left, 1 right, 2 up, 3 down. */
    static int arrow(int now,int way){
        if(now<0)return SINGLE;
        switch(way){
            case 0:return now==COSMETICS?GORE:now==LANGUAGE?OPTIONS:now;
            case 1:return now==GORE?COSMETICS:now==OPTIONS?LANGUAGE:now;
            case 2:return now==SINGLE||now==ACCOUNT?ACCOUNT:now==MULTI?SINGLE:now<=COSMETICS?MULTI:now==QUIT?OPTIONS:now-2;
            default:return now==ACCOUNT?SINGLE:now==SINGLE?MULTI:now==MULTI?GORE:now<=COSMETICS?now+2:QUIT;
        }
    }

    /** A button's word without colours and dots. The game's English names become Gore's shorter ones. */
    static String label(String label,String english,String gameEnglish){
        if(label==null)return english;
        String s=label.replaceAll("\u00a7.","").replace("\u2026","").trim().replaceAll("\\.+$","").trim();
        return s.isEmpty()||s.equalsIgnoreCase(gameEnglish)?english:s;
    }
}
