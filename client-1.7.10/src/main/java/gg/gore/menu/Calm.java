package gg.gore.menu;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.Random;
import javax.imageio.ImageIO;

/**
 * How the two calm looks draw a part: flat and dark, with square cut corners. What is on is shown by a thin line in the
 * player's color with a small sun coming up behind it, or by a bar at the side with a tulip growing next to it.
 */
final class Calm {
    private Calm(){}
    private static final float LINE=3,CUT=16;

    // ---- the plain parts

    static void iron(int kind,float x,float y,float w,float h,float cut,float hot){
        cut=Math.min(cut,Math.min(CUT,h*.3f));
        switch(kind){
            case Iron.SLOT:Iron.box(x,y,w,h,cut,Look.field,1,Iron.blend(Look.edge,Iron.DIM,hot*.6f),1.5f);break;
            case Iron.GHOST:Iron.box(x,y,w,h,cut,Look.warm,hot,0,0);break;
            case Iron.BLOCK:Iron.box(x,y,w,h,cut,Iron.blend(Iron.DIM,Iron.INK,hot*.6f),1,0,0);break;
            case Iron.BONE:Iron.box(x,y,w,h,cut,Iron.INK,1,0,0);break;
            case Iron.RING:Iron.box(x,y,w,h,cut,0,0,Iron.INK,3);break;
            case Iron.RIM:Iron.box(x,y,w,h,cut,0,0,Look.edge,2);break;
            case Iron.SMOKE:
                Iron.shadow(x,y+3,w,h,cut,10,.42f);
                Iron.box(x,y,w,h,cut,Iron.blend(Look.key,Look.keyWarm,hot),1,0,0);break;
            default:Iron.box(x,y,w,h,cut,Iron.blend(Look.tile,Look.warm,hot),1,0,0);
        }
    }
    static void window(float x,float y,float w,float h,float cut,float head,float hx,float hy,float hw,float hh){
        if(hw<=0)Iron.shadow(x,y+12,w,h,cut,44,.5f);
        Iron.box(x,y,w,h,cut,Look.win,1,Look.edge,1.5f,head,Look.head,Look.theme==Look.HANNAH,hx,hy,hw,hh);
        if(Look.theme==Look.HANNAH)Iron.small("grass",x+2,y+h-17.5f,w-cut-6,16,16,1);
    }

    // ---- parts that are on. r runs from 0 to 1 while they are switched on.

    /** bloom: the small sun or the tulip comes too. ground: from here down a mod's tile is lighter, 0 for the whole part. */
    static void on(float x,float y,float w,float h,float cut,float r,float hot,float ground){
        cut=Math.min(cut,Math.min(CUT,h*.3f));
        int fill=Iron.blend(Look.lit,0xffffffff,hot*.05f);
        if(Look.theme==Look.HANNAH&&ground>0)Iron.box(x,y,w,h,cut,fill,r,0,0,ground,Iron.blend(Look.tile,Look.warm,hot),false,0,0,0,0);
        else Iron.box(x,y,w,h,cut,fill,r,0,0);
    }
    static void line(float x,float y,float w,float h,float cut,float r){
        cut=Math.min(cut,Math.min(CUT,h*.3f));
        if(Look.theme==Look.SUN)Iron.fill(x,y+h-LINE,(w-cut)*r,LINE,Look.accent);
        else Iron.fill(x,y+cut+(h-cut)*(1-r),LINE,(h-cut)*r,Look.accent);
    }
    /** A sun behind the line at height y, this wide. */
    static void sun(float x,float y,float w,float r){
        float up=w*.60f*r;
        if(up>1)Iron.small("sun",x,y-up,w,w*Calm.tall("sun"),up,Math.min(1,r*3));
    }
    /** A tulip that stands on the height y, this high. */
    static void tulip(float x,float y,float h,float r){
        float up=h*r,w=h/Calm.tall("tulip");
        if(up>1)Iron.small("tulip",x,y-up,w,h,up,Math.min(1,r*3));
    }
    /** The word of a group that is open. */
    static void chosen(float x,float y,float w,float h){
        if(Look.theme==Look.SUN)Iron.fill(x+8,y+h-LINE-1,w-16,LINE,Look.accent);
        else{Iron.box(x,y,w,h,9,Look.lit,1,0,0);Iron.fill(x,y+9,LINE,h-9,Look.accent);}
    }
    /** A key of the drawn keyboard that does something. */
    static void cap(float x,float y,float w,float h,float r,float hot){
        Iron.box(x,y,w,h,11,Iron.blend(Look.field,Look.accent,.20f+.10f*hot),r,0,0);
        line(x,y,w,h,11,r);
    }
    /** 74 x 36. at: where the knob is, 0 to 1. */
    static void toggle(float x,float y,float r,float at,float hot){
        Iron.box(x,y,74,36,10,Iron.blend(Look.field,Look.accent,.26f*r),1,Iron.blend(Iron.blend(Look.edge,Iron.DIM,hot*.6f),Look.accent,.55f*r),1.5f);
        Iron.box(x+6+34*at,y+6,28,24,7,Iron.blend(Iron.blend(Iron.DIM,Iron.INK,hot*.7f),Look.accent,r),1,0,0);
    }
    static void slider(float x,float y,float w,float part,float hot){
        Iron.box(x,y-3,w,6,0,Look.edge,1,0,0);
        if(part>0)Iron.box(x,y-3,Math.max(1,(w-16)*part+4),6,0,Look.accent,1,0,0);
        Iron.box(x+(w-16)*part,y-14,16,28,5,Iron.blend(Iron.INK,0xffffffff,hot*.5f),1,0,0);
    }

    // ---- the small pictures. Read when one of these looks is worn, made for the exact size on screen.

    private static final class Raw {BufferedImage sun,tulip;}
    private static volatile Raw raw;
    private static Thread reader;
    static synchronized void prepare(){
        if(raw!=null||reader!=null)return;
        reader=new Thread(()->{
            try{Raw r=new Raw();r.sun=read("sun");r.tulip=read("tulip");synchronized(Calm.class){if(reader==Thread.currentThread())raw=r;}}
            catch(IOException|RuntimeException|LinkageError bad){System.err.println("[Gore] Menu picture unavailable ("+bad+")");}
        },"Gore menu picture");
        reader.setDaemon(true);
        reader.start();
    }
    static synchronized void drop(){raw=null;reader=null;}
    private static BufferedImage read(String name)throws IOException{
        try(InputStream in=Calm.class.getResourceAsStream("/assets/gore/textures/gui/calm/"+name+".png")){
            BufferedImage image=in==null?null:ImageIO.read(in);
            if(image==null)throw new IOException("missing "+name);
            return image;
        }
    }
    /** Null while it is still being read. */
    static BufferedImage picture(String name,int w,int h){
        if(name.equals("grass"))return grass(w,h);
        Raw r=raw;
        if(r==null){prepare();return null;}
        boolean tulip=name.equals("tulip");
        BufferedImage from=tulip?r.tulip:r.sun,out=shrink(from,w,h);
        if(tulip)tint(out,Look.accent);
        return out;
    }
    /** Height for a width of 1. */
    static float tall(String name){
        Raw r=raw;
        if(r==null){prepare();return 1;}
        BufferedImage i=name.equals("sun")?r.sun:r.tulip;
        return (float)i.getHeight()/i.getWidth();
    }
    /** Every pixel of the small one is the average of what it covers. The color counts as much as it is seen. */
    private static BufferedImage shrink(BufferedImage from,int w,int h){
        int fw=from.getWidth(),fh=from.getHeight();
        int[] in=from.getRGB(0,0,fw,fh,null,0,fw),out=new int[w*h];
        for(int y=0;y<h;y++){
            double t=y*(double)fh/h,b=(y+1)*(double)fh/h;
            for(int x=0;x<w;x++){
                double l=x*(double)fw/w,r=(x+1)*(double)fw/w,sa=0,sr=0,sg=0,sb=0,all=0;
                for(int j=(int)t;j<b&&j<fh;j++)for(int i=(int)l;i<r&&i<fw;i++){
                    double part=(Math.min(b,j+1)-Math.max(t,j))*(Math.min(r,i+1)-Math.max(l,i));
                    int c=in[j*fw+i];
                    double a=(c>>>24)*part;
                    all+=part;sa+=a;sr+=(c>>16&255)*a;sg+=(c>>8&255)*a;sb+=(c&255)*a;
                }
                if(sa>0)out[y*w+x]=(int)Math.round(sa/all)<<24|(int)Math.round(sr/sa)<<16|(int)Math.round(sg/sa)<<8|(int)Math.round(sb/sa);
            }
        }
        BufferedImage image=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0,0,w,h,out,0,w);
        return image;
    }
    /** The petals take the player's color, stalk and leaves stay green. */
    private static void tint(BufferedImage image,int color){
        for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++){
            int c=image.getRGB(x,y),r=c>>16&255,g=c>>8&255,b=c&255;
            float petal=Math.max(0,Math.min(1,(r-g)/36f));
            if(petal<=0)continue;
            float bright=Math.min(1.12f,r/205f);
            int want=Iron.blend(0xff000000,color,Math.min(1,bright));
            if(bright>1)want=Iron.blend(want,0xffffffff,(bright-1)*1.5f);
            image.setRGB(x,y,c&0xff000000|Iron.blend(c|0xff000000,want,petal)&0xffffff);
        }
    }
    /** A thin row of grass. */
    private static BufferedImage grass(int w,int h){
        BufferedImage image=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
        Graphics2D g=image.createGraphics();
        try{
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL,RenderingHints.VALUE_STROKE_PURE);
            g.setColor(new Color(0x35523a));
            double u=h/16.0,wide=w/u;
            g.scale(u,u);
            Random dice=new Random(4);
            for(double x=0;x<wide-3;x+=3.8){
                double at=x+dice.nextDouble()*3-1.5,high=6+dice.nextDouble()*9,lean=dice.nextDouble()*8-4;
                Path2D.Double p=new Path2D.Double();
                p.moveTo(at-1.4,16);p.quadTo(at-.4,16-high*.6,at+lean,16-high);p.quadTo(at+1+lean*.3,16-high*.5,at+1.4,16);
                p.closePath();g.fill(p);
            }
        }finally{g.dispose();}
        return image;
    }
}
