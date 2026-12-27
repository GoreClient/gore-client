package gg.gore.menu;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Path2D;
import java.util.function.DoubleSupplier;

/**
 * Gore's own alphabet from its first main menu, cut like a needle through film. Only slashes that run past each other.
 * It is also the "Gore Client font" that players can switch on for all of Gore's menus.
 * Port of art/main-menu/bleood/src/letters.js: same numbers, same dice, same letters. y points up, x-height 10, capitals 17.
 */
final class Scratch {
    /** Letter, width, then one point list for each stroke. */
    private static final String TABLE=
        "a7.6;5.4,8.1,3,10,.6,7.4,.6,2.6,2.8,-.1,5.4,2.8;5.5,10.8,5.3,1.4,7,-.7|"+
        "b7.2;.8,18.4,.5,-.3;.6,7.4,3.4,10.1,5.9,7.2,5.7,2.6,3,-.1,.4,2.2|"+
        "c6.4;5.8,8.4,3.3,10.2,.6,7.3,.7,2.5,3.2,-.1,6,2.3|"+
        "d7.5;5.7,18.6,5.6,-.5;5.6,7.8,3,10.1,.5,7.3,.6,2.6,3,-.1,5.8,2.6|"+
        "e6.8;.5,4.7,5.8,6.5,5.3,8.7,3.2,10.1,.6,7.2,.7,2.5,3.2,-.1,6.2,2.2|"+
        "f5.4;5.6,16.5,3.9,18.2,2.3,15.4,2.1,-2;-.2,9.8,5,10.7|"+
        "g7.5;5.6,8,3,10.1,.5,7.3,.6,3,2.9,.5,5.6,3;5.6,10.9,5.8,-3.2,3,-5.8,.2,-3.6|"+
        "h7.4;.8,18.4,.5,-.8;.6,6.8,3.5,10.1,5.6,7.6,5.4,1,6.9,-.8|"+
        "i3.2;.9,10.6,.8,1.1,2.3,-.7;.3,13.3,1.9,15|"+
        "j3.8;1.8,10.6,1.7,-3.6,-.5,-5.6;1.2,13.3,2.8,15|"+
        "k7;.8,18.4,.5,-.8;6,10.4,.6,4.6;2.4,6.2,6.8,-.9|"+
        "l3.2;.9,18.6,.7,1.1,2.4,-.7|"+
        "m11;.7,10.8,.5,-.7;.6,7,3.2,10.1,5,7.8,4.8,-.4;4.9,7.1,7.4,10.1,9.3,7.6,9.1,1,10.6,-.8|"+
        "n7.4;.7,10.8,.5,-.7;.6,7,3.5,10.1,5.6,7.6,5.4,1,6.9,-.8|"+
        "o7;3.6,10.3,.6,7.4,.7,2.6,3.2,-.1,5.9,2.8,5.8,7.3,2.6,10.7|"+
        "p7.2;.8,11,.5,-6;.6,7.6,3.3,10.1,5.9,7.4,5.7,2.7,3.1,0,.4,2.4|"+
        "q7.4;5.6,11,5.8,-6;5.6,8,3,10.1,.5,7.3,.6,2.7,3,-.1,5.6,2.6|"+
        "r5.4;.7,10.8,.6,-.7;.6,6.6,2.9,10,5.3,8.7|"+
        "s6.4;5.7,8.5,3.2,10.3,.8,8,1.4,6.1,5,4,5.4,1.9,3,-.2,.1,1.7|"+
        "t5.4;2.3,14.8,2.1,1.7,3.5,-.2,5.4,1.3;-.3,9.9,5.1,10.7|"+
        "u7.5;.7,10.6,.6,2.5,2.8,-.1,5.5,2.6;5.5,10.9,5.4,1.1,6.9,-.7|"+
        "v6.8;.4,10.6,3,-.4;2.7,-.5,6,10.7|"+
        "w10;.4,10.6,2.6,-.4;2.4,-.5,4.9,8.6;4.7,8.8,6.9,-.4;6.7,-.5,9.4,10.7|"+
        "x6.8;.4,10.4,6.2,-.7;5.9,10.7,.1,-.5|"+
        "y7.3;.7,10.6,.7,4.6,2.8,2.1,5.5,4.7;5.6,10.9,5.6,-2.6,3,-5.8,0,-4|"+
        "z6.6;.2,9.7,5.8,10.2;5.7,10.4,.4,0;.2,-.1,6.2,.5|"+
        "A10;4.9,17.8,.2,-.7;4.4,17.4,9,-.8;1.4,5.6,8.4,6.4|"+
        "B9.2;1,17.6,.7,-.6;.4,16.8,5.4,17,7.6,13.6,5.6,9.9,.8,9.2;4.8,9.6,8.2,5.8,6.4,.9,.2,-.1|"+
        "C9.4;8.2,14.4,5,17.4,1.1,13,.9,4.4,4.6,-.4,8.8,3.1|"+
        "D10;1,17.6,.7,-.6;.2,16.7,5,17,8.6,12.4,8.4,5,4.8,.2,.1,-.1|"+
        "E8.4;1.1,17.6,.8,-.6;.2,16.5,7.6,17.3;.8,9,5.8,9.7;.2,-.1,7.9,.5|"+
        "F8;1.1,17.6,.8,-1.4;.2,16.5,7.6,17.3;.8,9,5.8,9.7|"+
        "G10.4;8.4,14.5,5,17.4,1,13,.9,4.4,4.6,-.4,8.4,3;5,8.2,9.9,8.8;8.5,9.4,8.3,-1|"+
        "H10;1,17.7,.7,-.7;8.3,17.9,8.1,-.8;.1,8.6,9,9.4|"+
        "I3.6;1.4,17.8,1.2,-.7;-.1,17,2.9,17.3;-.2,0,2.8,.3|"+
        "J7;5.2,17.8,5.1,3,2.9,-.4,.2,2.6;2.4,16.9,7,17.4|"+
        "K9.2;1,17.7,.7,-.7;8,17.6,.8,7.6;2.9,10,8.6,-.9|"+
        "L7.6;1.1,17.8,.8,-.2;.1,-.1,7.4,.6|"+
        "M12.6;1,-.8,1.5,17.6;1.2,17.4,6,5.4;5.7,5.4,10.5,17.8;10.4,17.6,11,-.9|"+
        "N10.4;1,-.8,1.2,17.7;.9,17.5,8.6,.2;8.6,-.9,8.7,17.9|"+
        "O10.2;5.2,17.7,1,13,1,4.4,4.8,-.4,8.7,4.4,8.6,13,4.2,18|"+
        "P8.8;1,17.6,.8,-1;.2,16.7,5.3,17,8,13.2,5.6,8.8,.6,8|"+
        "Q10.4;5.2,17.7,1,13,1,4.4,4.8,-.4,8.7,4.4,8.6,13,4.2,18;5.6,4.6,10.2,-2.2|"+
        "R9.2;1,17.6,.8,-.8;.2,16.7,5.3,17,7.8,13.4,5.6,9.3,.6,8.6;3.6,9,8.8,-.9|"+
        "S9.2;7.9,14.7,4.9,17.5,1.3,14.4,1.8,11.2,7.1,6.4,7.7,2.7,4.4,-.5,.1,2.9|"+
        "T8.8;4.5,17.6,4.2,-.9;-.1,16.4,8.7,17.4|"+
        "U9.8;1,17.7,.8,4,4.4,-.4,8.1,3.8;8.2,17.9,8.1,-.7|"+
        "V9.4;.4,17.7,4.5,-.6;4.2,-.6,8.9,17.8|"+
        "W13;.4,17.7,3.4,-.6;3.1,-.6,6.4,14;6.2,14.2,9.2,-.6;8.9,-.6,12.4,17.8|"+
        "X9.4;.5,17.6,8.8,-.8;8.4,17.8,.2,-.7|"+
        "Y9;.4,17.7,4.4,8.4;8.4,17.9,4.2,8,4,-.8|"+
        "Z9;.2,16.6,8.2,17.2;8.1,17.5,.5,.1;.1,-.1,8.6,.6|"+
        "07.8;4,16.5,.9,12,1,4.2,3.7,-.3,6.5,4.3,6.4,12.2,3.2,16.8|"+
        "14.6;.4,13.2,2.8,16.7;2.7,16.8,2.5,-.7|"+
        "27.8;.8,13,3.4,16.5,6.2,13.4,5.6,9.6,.4,.1;.2,0,6.9,.6|"+
        "37.6;.8,15.4,5.8,16.4,3,9.8;2.6,9.8,5.9,7.4,5.9,2.6,3.2,-.4,.2,2|"+
        "48;5.4,16.8,.4,4.6;.2,4.7,7.4,5.3;5.4,9.4,5.2,-.8|"+
        "57.6;6.2,16.7,1.4,16;1.4,16.2,1,9;.9,9,4,10.2,6.2,7,5.8,2.4,3,-.3,.2,2|"+
        "67.6;5.8,15.4,3.2,14,1,8.6,1,3.2,3.5,-.3,6.3,3,6,7.2,3.6,9,1,6.6|"+
        "77.2;.2,15.8,6.4,16.6;6.3,16.9,2,-.8|"+
        "87.8;3.6,16.6,1.2,13,5.9,5.4,5.8,2,3.3,-.3,.8,2.4,1.2,6,6,12.6,5.6,14.8,3.2,16.9|"+
        "97.8;6.2,12.2,3.6,8,1,10.4,1,14,3.6,16.5,6.2,14,6.2,5,4,-.6|"+
        ".3.2;.7,.2,1.7,1.4|"+
        "_7.4;0,-1.6,6.8,-1.2|"+
        "-5;.4,6.4,4.4,7|"+
        ",3.2;1.8,1.6,.5,-2.8|"+
        "'3;1.5,17.6,1.1,12.6|"+
        "\"5.2;1.3,17.6,1,12.8;3.9,17.8,3.5,13|"+
        ":3.4;.8,8,1.8,9.2;.7,.2,1.7,1.4|"+
        "!3.6;1.8,17.7,1.4,4.4;.9,.1,1.9,1.3|"+
        "?7.4;.5,13.8,3.4,17.2,6.2,13.4,3.1,8.8,2.9,4.4;2.3,.1,3.3,1.3|"+
        "(4.8;4.2,18.4,1.2,12.6,1.2,4.4,4.4,-2.4|"+
        ")4.8;.5,18.4,3.4,12.6,3.4,4.4,.3,-2.4|"+
        "/7;6.3,18.2,.4,-1.4|"+
        "\\7;.5,18.2,6.3,-1.4|"+
        "%11.4;9,17.6,2,-.6;2.7,17,.6,14.4,2.7,11.9,4.6,14.6,2.4,17.3;8.6,5.4,6.6,2.6,8.7,0,10.6,2.8,8.3,5.7|"+
        "+8;3.9,12.3,3.7,3.5;.2,7.6,7.4,8.2|"+
        "=7.6;.3,10,7,10.5;.2,5.4,7,5.8|"+
        "<7;6.2,13.2,.6,8;.6,8.2,6.4,2.8|"+
        ">7;.5,13.2,6.2,8;6.2,8.2,.4,2.8|"+
        "[4.6;4,18.1,1.1,17.8;1.4,18.2,1.2,-2.2;1,-2,4.2,-1.7|"+
        "]4.6;.4,18.1,3.3,17.8;3.1,18.2,3.2,-2.2;3.4,-2,.3,-1.7|"+
        "&9.8;8.8,-.6,2.4,13.4,4,17.2,5.8,13.6,1,5,3.4,-.3,8.6,6.6|"+
        "*6;2.9,17.4,2.8,11.4;.4,15.8,5.3,13;.5,12.9,5.2,15.9|"+
        "#9;3.4,16.4,2,.4;7,16.6,5.4,.6;.6,11.2,8.6,11.7;.2,5.4,8,5.9|"+
        " 5;|";
    private static final class Glyph { double width; double[][] strokes; }
    private static final Glyph[] GLYPHS=new Glyph[128];
    static {
        for(String row:TABLE.split("\\|")){
            String[] part=row.substring(1).split(";");
            Glyph g=new Glyph();
            g.width=Double.parseDouble(part[0]);
            g.strokes=new double[part.length-1][];
            for(int i=1;i<part.length;i++){
                String[] n=part[i].split(",");
                double[] points=new double[n.length];
                for(int k=0;k<n.length;k++)points[k]=Double.parseDouble(n[k]);
                g.strokes[i-1]=points;
            }
            GLYPHS[row.charAt(0)]=g;
        }
    }
    /** How a word is cut. Values of the design: once more beside it, how far past a bend, how far stems may run on. */
    static final class Style {
        final double shake,again,space,over,wild,narrow;
        Style(double shake,double again,double space,double over,double wild,double narrow){
            this.shake=shake;this.again=again;this.space=space;this.over=over;this.wild=wild;this.narrow=narrow;
        }
        Style again(double value){return new Style(shake,value,space,over,wild,narrow);}
    }
    static final Style BIG=new Style(.22,.3,1.7,.9,5,.86), SMALL=new Style(.16,.06,1.9,.32,1.2,.92);

    private Scratch(){}

    static boolean has(char c){return c<128&&GLYPHS[c]!=null;}
    private static Glyph glyph(char c){return has(c)?GLYPHS[c]:GLYPHS['_'];}
    static double width(String text,Style s){
        double w=0;
        for(int i=0;i<text.length();i++)w+=glyph(text.charAt(i)).width*s.narrow+s.space;
        return w-s.space;
    }
    /** The same dice as in the design, so the letters come out the same. */
    static DoubleSupplier dice(int seed){
        int[] state={seed};
        return ()->{
            int s=state[0]+=0x6D2B79F5;
            int t=(s^s>>>15)*(1|s);
            t=t+(t^t>>>7)*(61|t)^t;
            return ((t^t>>>14)&0xffffffffL)/4294967296.0;
        };
    }

    /** One sliver that bites in, wanders, tears a little and lifts out. Points are x,y pairs in pixels. */
    static void cut(Graphics2D g,double[] p,double w,DoubleSupplier r,double alpha){
        int ends=p.length/2,total=1;
        int[] steps=new int[ends];
        for(int i=0;i<ends-1;i++)
            total+=steps[i]=Math.max(2,(int)(Math.hypot(p[i*2+2]-p[i*2],p[i*2+3]-p[i*2+1])/(w*.55)));
        double[] x=new double[total],y=new double[total];
        int n=0;
        for(int i=0;i<ends-1;i++)for(int k=0;k<steps[i];k++){
            double t=(double)k/steps[i];
            x[n]=p[i*2]+(p[i*2+2]-p[i*2])*t;
            y[n++]=p[i*2+1]+(p[i*2+3]-p[i*2+1])*t;
        }
        x[n]=p[ends*2-2];y[n]=p[ends*2-1];
        double[] rx=new double[total],ry=new double[total];
        Path2D.Double path=new Path2D.Double(Path2D.WIND_NON_ZERO,total*2+2);
        double o=0,q=0;
        for(int i=0;i<total;i++){
            int a=Math.max(0,i-1),b=Math.min(total-1,i+1);
            double dx=x[b]-x[a],dy=y[b]-y[a],l=Math.hypot(dx,dy);
            if(l==0)l=1;
            dx/=l;dy/=l;
            double t=(double)i/(total-1);
            o+=(r.getAsDouble()-.5)*.16;o*=.9;
            q+=(r.getAsDouble()-.5)*.3;q*=.85;
            double e=Math.min(1,t*total/3+.3)*Math.min(1,(1-t)*total/7+.05)*(1.18-.36*t);
            double h=w*.5*e*(.92+q*.5+(r.getAsDouble()-.5)*.24);
            double px=x[i]-dy*o*w,py=y[i]+dx*o*w;
            if(i==0)path.moveTo(px-dy*h,py+dx*h);else path.lineTo(px-dy*h,py+dx*h);
            rx[i]=px+dy*h;ry[i]=py-dx*h;
        }
        for(int i=total-1;i>=0;i--)path.lineTo(rx[i],ry[i]);
        path.closePath();
        g.setColor(alpha>=1?Color.WHITE:new Color(1f,1f,1f,(float)alpha));
        g.fill(path);
    }

    /** Text with its base line at x,y. u = pixels for one unit, w = stroke width in units. Every bend is a new slash. */
    static void word(Graphics2D g,String text,double x,double y,double u,double w,int seed,Style s){
        DoubleSupplier r=dice(seed);
        for(int n=0;n<text.length();n++){
            Glyph glyph=glyph(text.charAt(n));
            double rise=(r.getAsDouble()-.5)*s.shake*2,skew=(r.getAsDouble()-.5)*.05;
            for(double[] stroke:glyph.strokes){
                int points=stroke.length/2;
                double[] p=new double[stroke.length];
                for(int i=0;i<points;i++){
                    p[i*2]=x+(stroke[i*2]*s.narrow+(r.getAsDouble()-.5)*s.shake*2+stroke[i*2+1]*skew)*u;
                    p[i*2+1]=y-(stroke[i*2+1]+(r.getAsDouble()-.5)*s.shake*2+rise)*u;
                }
                for(int i=0;i<points-1;i++){
                    double ax=p[i*2],ay=p[i*2+1],bx=p[i*2+2],by=p[i*2+3],l=Math.hypot(bx-ax,by-ay);
                    double dx=(bx-ax)/l,dy=(by-ay)/l;
                    boolean stem=Math.abs(dy)>.96&&l>8*u,last=i>=points-2;
                    double before=(i>0?s.over*(.4+r.getAsDouble()*.9):0)*u;
                    double after=s.over*(last?r.getAsDouble()*.8:.4+r.getAsDouble()*1.1);
                    if(stem&&last&&r.getAsDouble()<.6)after+=s.wild*r.getAsDouble();
                    after*=u;
                    if(stem&&i==0&&r.getAsDouble()<.5)before+=s.wild*.6*r.getAsDouble()*u;
                    ax-=dx*before;ay-=dy*before;bx+=dx*after;by+=dy*after;
                    double mx=(ax+bx)/2-dy*(r.getAsDouble()-.5)*l*.05,my=(ay+by)/2+dx*(r.getAsDouble()-.5)*l*.05;
                    double[] q=r.getAsDouble()<.25&&!stem?new double[]{bx,by,mx,my,ax,ay}:new double[]{ax,ay,mx,my,bx,by};
                    cut(g,q,w*u*(.78+r.getAsDouble()*.42),r,1);
                    if(r.getAsDouble()<s.again){
                        double d=(r.getAsDouble()-.5)*1.3*u,e=(r.getAsDouble()-.5)*1.4*u;
                        for(int k=0;k<6;k+=2){q[k]+=d;q[k+1]+=e;}
                        cut(g,q,w*u*.36,r,.8);
                    }
                }
            }
            x+=(glyph.width*s.narrow+s.space)*u;
        }
    }

    /** One letter for the menus. size = the text size, which = one of the hands that cut it, so doubled letters differ. */
    static final int HANDS=3;
    private static final double UNIT=.053,DOWN=.095;
    static double step(char c,double size){return (GLYPHS[c].width*SMALL.narrow+SMALL.space)*UNIT*size;}
    static void letter(Graphics2D g,char c,double x,double y,double size,boolean bold,int which){
        double u=UNIT*size;
        // Never thinner than a line the screen can show.
        double thick=Math.max(bold?1.8:1.35,(bold?1.95:1.5)/u);
        word(g,String.valueOf(c),x+SMALL.space*.5*u,y+DOWN*size,u,thick,c*31+which*977,size>=30?BIG_ROW:SMALL);
    }
    private static final Style BIG_ROW=new Style(.2,.22,1.9,.6,2.2,.92);
}
