package gg.gore.menu;

import static org.lwjgl.opengl.GL11.*;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import dev.goreclient.port1710.studio.StudioConfig;
import javax.imageio.ImageIO;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;

/**
 * Everything Gore's own menus are drawn with: black iron with cut corners, blood, bone letters and icons.
 * Coordinates are design pixels, the size at 1920 x 1080. {@link #begin} says how many real pixels one of them is.
 * Letters and icons are made once for the exact size on screen. Iron and blood are drawn at once, letters wait until {@link #flush}.
 * Nothing in here runs while no menu is open.
 */
public final class Iron {
    /** The player's choice of letters: true for the scratched ones of the first main menu. */
    private static boolean scratched;
    public static final int WINDOW=0,PLATE=1,SLOT=2,BONE=3,GHOST=4,BLOCK=5,RING=6,RIM=7,SMOKE=8;
    /** The two weights of Gore Cut. */
    public static final int BOLD=0,THIN=1;
    /** Words and icons. {@link Look} sets these and all other colors for the look the player chose. */
    public static int INK,LIT,MUTED,CARD,SOFT,DIM,LABEL,KEY,IDLE,IDLE_HOT,DEAD,COG,CAP,PALE;
    /** On a part that is on: words on keys and tabs, names, icons, small words, its close cross, and the shadow under words. */
    public static int ON,ON_WORD,ON_ICON,ON_SOFT,ON_CLOSE,CLOT;
    /** Behind pictures and over the world. */
    public static int NIGHT,PIT,RIMMED,MODEL,PAPER;
    /** Lines and flat places in the color of the look. */
    public static int WIRE,WASH,SELECT,AIM,AIM_EDGE,CELL,CELL_LINE,CELL_MIDDLE,CELL_HOT,CELL_OFF;
    public static final int WARN=0xffffc28f;
    static {Look.gore();}

    private static final String BASE="/assets/gore/iron/";
    private static final int NOISE=0,GRAIN=1,MARK=2,SPLAT=3,PICTURES=4;
    private static final int STATE=GL_ENABLE_BIT|GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT|GL_TEXTURE_BIT|GL_CURRENT_BIT|GL_TRANSFORM_BIT|
        GL_LIGHTING_BIT|GL_SCISSOR_BIT;

    // ---- what a helper thread reads and works out before the first menu

    private static final class Parts {
        final byte[][] data=new byte[PICTURES][];
        final int[] w=new int[PICTURES],h=new int[PICTURES];
        final Font[] fonts=new Font[2];
        final Map<String,Shape[]> icons=new HashMap<>();
    }
    private static volatile Parts parts;
    private static volatile Throwable trouble;
    private static Thread reader;
    private static final int[] ids=new int[PICTURES];
    private static boolean loaded,flat;
    private static int bloodProgram,ironProgram,boxProgram;
    private static final int[] at=new int[5],it=new int[4],flatAt=new int[6];

    private Iron(){}

    /** Starts the reading, once. Cheap to call again. */
    public static synchronized void prepare(){
        if(reader!=null)return;
        reader=new Thread(()->{
            try{parts=read();}catch(Throwable bad){trouble=bad;}
        },"Gore menu parts");
        reader.setDaemon(true);
        reader.start();
    }
    private static Parts read()throws Exception{
        Parts p=new Parts();
        String[] files={"cut.ttf","thin.ttf"};
        for(int i=0;i<2;i++)try(InputStream in=open(files[i])){p.fonts[i]=Font.createFont(Font.TRUETYPE_FONT,in);}
        picture(p,MARK,"g.png");
        picture(p,SPLAT,"splat.png");
        p.w[NOISE]=p.h[NOISE]=256;p.data[NOISE]=noise();
        p.w[GRAIN]=p.h[GRAIN]=512;p.data[GRAIN]=grain(p.data[NOISE]);
        try(BufferedReader in=new BufferedReader(new InputStreamReader(open("icons.txt"),StandardCharsets.UTF_8))){
            for(String line;(line=in.readLine())!=null;){
                String[] part=line.split("\\|",-1);
                if(part.length==3)p.icons.put(part[0],new Shape[]{path(part[1]),path(part[2])});
            }
        }
        return p;
    }
    private static InputStream open(String name)throws IOException{
        InputStream in=Iron.class.getResourceAsStream(BASE+name);
        if(in==null)throw new IOException("missing "+name);
        return in;
    }
    /** The colours in these files are already multiplied with their strength. */
    private static void picture(Parts p,int i,String name)throws IOException{
        BufferedImage image;
        try(InputStream in=open(name)){image=ImageIO.read(in);}
        if(image==null)throw new IOException("unreadable "+name);
        int w=p.w[i]=image.getWidth(),h=p.h[i]=image.getHeight(),n=0;
        byte[] out=p.data[i]=new byte[w*h*4];
        for(int c:image.getRGB(0,0,w,h,null,0,w)){out[n++]=(byte)(c>>16);out[n++]=(byte)(c>>8);out[n++]=(byte)c;out[n++]=(byte)(c>>>24);}
    }
    /** Only M, L, H, V and Z with whole coordinates, as the icon sheet writes them. */
    private static Shape path(String text){
        if(text.isEmpty())return null;
        Path2D.Double out=new Path2D.Double(Path2D.WIND_NON_ZERO);
        double x=0,y=0;
        int n=0,end=text.length();
        char order='M';
        while(n<end){
            char c=text.charAt(n);
            if(c==' '){n++;continue;}
            if(Character.isLetter(c)){
                order=c;n++;
                if(c=='Z')out.closePath();
                continue;
            }
            int from=n;
            n=number(text,n);
            double first=Double.parseDouble(text.substring(from,n));
            if(order=='H')x=first;
            else if(order=='V')y=first;
            else{
                x=first;
                while(text.charAt(n)==' ')n++;
                from=n;n=number(text,n);
                y=Double.parseDouble(text.substring(from,n));
            }
            if(order=='M'){out.moveTo(x,y);order='L';}else out.lineTo(x,y);
        }
        return out;
    }
    private static int number(String s,int n){
        if(s.charAt(n)=='-')n++;
        while(n<s.length()&&(Character.isDigit(s.charAt(n))||s.charAt(n)=='.'))n++;
        return n;
    }
    /** The same dice as in the design, so blood and iron look the same. */
    private static double[] dice(int count,long[] state){
        double[] out=new double[count];
        for(int i=0;i<count;i++){state[0]=state[0]*16807%2147483647L;out[i]=state[0]/2147483647.0;}
        return out;
    }
    private static byte[] noise(){
        int s=256;
        long[] state={91};
        byte[] out=new byte[s*s*4];
        for(int layer=0;layer<4;layer++){
            float[] f=new float[s*s];
            double strength=1;
            for(int m=4;m<=32;m*=2,strength*=.5){
                double[] t=dice(m*m,state);
                for(int y=0;y<s;y++)for(int x=0;x<s;x++){
                    double u=(double)x/s*m,w=(double)y/s*m;
                    int i=(int)u,j=(int)w;
                    double a=u-i,b=w-j;
                    a=a*a*(3-2*a);b=b*b*(3-2*b);
                    int r=(i+1)%m,d=(j+1)%m*m;
                    f[y*s+x]+=strength*((t[j*m+i]*(1-a)+t[j*m+r]*a)*(1-b)+(t[d+i]*(1-a)+t[d+r]*a)*b);
                }
            }
            float low=9,high=-9;
            for(float v:f){low=Math.min(low,v);high=Math.max(high,v);}
            for(int i=0;i<f.length;i++)out[i*4+layer]=(byte)(int)(255*(f[i]-low)/(high-low));
        }
        return out;
    }
    /** r fine grain, g slow stains, b scratches. */
    private static byte[] grain(byte[] stains){
        int s=512,all=s-1;
        long[] state={17};
        byte[] out=new byte[s*s*4];
        double[] f=dice(s*s,state);
        for(int y=0;y<s;y++)for(int x=0;x<s;x++){
            int i=y*s+x,q=((y>>1)*256+(x>>1))*4;
            double a=(f[i]+f[y*s+(x+1&all)]+f[(y+1&all)*s+x]+f[(y+1&all)*s+(x+1&all)])/4;
            out[i*4]=(byte)(int)(255*Math.min(1,Math.max(0,.5+(a-.5)*1.5+((stains[q+3]&255)/255.0-.5)*.35)));
            out[i*4+1]=(byte)(int)((stains[q]&255)*.6+(stains[q+1]&255)*.4);
            out[i*4+3]=(byte)255;
        }
        for(int k=0;k<70;k++){
            double[] r=dice(4,state);
            double x=r[0]*s,y=r[1]*s,angle=-.9+r[2]*.7+(r[3]<.2?1.4:0);
            double[] q=dice(3,state);
            double length=14+q[0]*q[1]*150,w=.25+q[2]*.75;
            for(int t=0;t<length;t++){
                int px=(int)(x+Math.cos(angle)*t)&all,py=(int)(y+Math.sin(angle)*t)&all,i=(py*s+px)*4+2;
                out[i]=(byte)Math.max(out[i]&255,(int)(255*w*Math.sin(Math.PI*t/length)));
            }
        }
        return out;
    }

    // ---- graphics card

    private static void complain(String what,Throwable cause){
        System.err.println("[Gore] Menu "+what+" unavailable, using plain shapes"+(cause==null?"":" ("+cause+")"));
        flat=true;
    }
    private static void load(){
        loaded=true;
        prepare();
        boolean interrupted=false;
        while(parts==null&&trouble==null)try{reader.join();}catch(InterruptedException again){interrupted=true;}
        if(interrupted)Thread.currentThread().interrupt();
        if(parts==null){
            complain("parts",trouble);
            Parts spare=new Parts();
            spare.fonts[0]=new Font(Font.SANS_SERIF,Font.BOLD,12);
            spare.fonts[1]=new Font(Font.SANS_SERIF,Font.PLAIN,12);
            parts=spare;
            return;
        }
        for(int i=0;i<PICTURES;i++){
            ids[i]=texture(parts.w[i],parts.h[i],parts.data[i],GL_RGBA8,GL_RGBA,i<MARK?GL_REPEAT:GL12.GL_CLAMP_TO_EDGE);
            parts.data[i]=null;
        }
    }
    /** Makes the shaders of the chosen look when it is first shown. */
    private static void dress(){
        if(flat)return;
        if(Look.calm){
            if(boxProgram==0)boxProgram=program(CalmShader.BOX,flatAt,"U0","U1","U2","U3","U4","U5");
        }else if(bloodProgram==0){
            bloodProgram=program(IronShader.BLOOD,at,"U0","U1","U2","U3","al");
            if(bloodProgram!=0)ironProgram=program(IronShader.IRON,it,"U0","U1","U2","U3");
        }
    }
    private static int program(String source,int[] places,String... names){
        int shader=0,made=0;
        try{
            shader=GL20.glCreateShader(GL20.GL_FRAGMENT_SHADER);
            GL20.glShaderSource(shader,source);
            GL20.glCompileShader(shader);
            if(GL20.glGetShaderi(shader,GL20.GL_COMPILE_STATUS)==0){complain("shader "+GL20.glGetShaderInfoLog(shader,2000),null);return 0;}
            made=GL20.glCreateProgram();
            GL20.glAttachShader(made,shader);
            GL20.glLinkProgram(made);
            if(GL20.glGetProgrami(made,GL20.GL_LINK_STATUS)==0){complain("program "+GL20.glGetProgramInfoLog(made,2000),null);return 0;}
            GL20.glUseProgram(made);
            GL20.glUniform1i(GL20.glGetUniformLocation(made,"n"),0);
            for(int i=0;i<names.length;i++)places[i]=GL20.glGetUniformLocation(made,names[i]);
            GL20.glUseProgram(0);
            int done=made;made=0;
            return done;
        }catch(RuntimeException|LinkageError bad){complain("shader",bad);return 0;
        }finally{
            if(made!=0)GL20.glDeleteProgram(made);
            if(shader!=0)GL20.glDeleteShader(shader);
        }
    }
    private static int texture(int w,int h,byte[] data,int inside,int format,int wrap){
        glPushClientAttrib(GL_CLIENT_PIXEL_STORE_BIT);
        try{
            rows();
            ByteBuffer upload=null;
            if(data!=null){upload=BufferUtils.createByteBuffer(data.length);upload.put(data).flip();}
            int id=glGenTextures();
            glBindTexture(GL_TEXTURE_2D,id);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,wrap);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,wrap);
            glTexImage2D(GL_TEXTURE_2D,0,inside,w,h,0,format,GL_UNSIGNED_BYTE,upload);
            return id;
        }finally{glPopClientAttrib();}
    }
    /** A picture of someone else's, for {@link #image}. Outside begin and end; what was bound stays bound. */
    public static int picture(int w,int h,byte[] rgba){
        int was=glGetInteger(GL_TEXTURE_BINDING_2D);
        try{return texture(w,h,rgba,GL_RGBA8,GL_RGBA,org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE);}
        finally{glBindTexture(GL_TEXTURE_2D,was);}
    }
    private static void rows(){
        glPixelStorei(GL_UNPACK_ALIGNMENT,1);
        glPixelStorei(GL_UNPACK_ROW_LENGTH,0);
        glPixelStorei(GL_UNPACK_SKIP_ROWS,0);
        glPixelStorei(GL_UNPACK_SKIP_PIXELS,0);
    }

    // ---- one picture

    private static int screenW,screenH,using,running;
    private static float scale=1,sharp=1,left,top,fade=1;
    private static boolean on,resized;

    /**
     * Starts drawing. The top left of the design lies at real pixel ox, oy and one design pixel is u real pixels.
     * still is the same u without the opening movement, so that letters are not made again for each step of it.
     */
    public static void begin(int w,int h,float u,float still,float ox,float oy,float strength){
        if(on)throw new IllegalStateException("menu drawing is already open");
        screenW=Math.max(1,w);screenH=Math.max(1,h);scale=u;left=ox;top=oy;fade=strength;
        Look.follow();
        scratched=StudioConfig.goreFont&&!Look.calm;
        if(sharp!=still){sharp=still;resized=true;}
        if(smallFor!=(Look.calm?Look.accent:0)||resized)forget();
        resume();
    }
    /** Back to the state before {@link #pause}. */
    public static void resume(){
        glPushAttrib(STATE);
        glMatrixMode(GL_TEXTURE);glPushMatrix();glLoadIdentity();
        glMatrixMode(GL_PROJECTION);glPushMatrix();glLoadIdentity();glOrtho(0,screenW,screenH,0,-1,1);
        glMatrixMode(GL_MODELVIEW);glPushMatrix();glLoadIdentity();
        glDisable(GL_DEPTH_TEST);glDepthMask(false);
        glDisable(GL_ALPHA_TEST);glDisable(GL_CULL_FACE);glDisable(GL_FOG);glDisable(GL_LIGHTING);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        glEnable(GL_TEXTURE_2D);
        glTexEnvi(GL_TEXTURE_ENV,GL_TEXTURE_ENV_MODE,GL_MODULATE);
        glShadeModel(GL_SMOOTH);
        glEnable(GL_BLEND);
        using=-1;running=-1;on=true;
        if(!loaded)load();
        dress();
        if(resized){resized=false;if(sheet!=0&&(sheetW!=wide()||sheetH!=tall())){glDeleteTextures(sheet);sheet=0;}else if(sheet!=0)wipe();}
    }
    /** Ends drawing. The game's own state comes back as it was. */
    public static void end(){
        if(!on)return;
        try{flush();}finally{
            on=false;quads=0;
            if(!flat)GL20.glUseProgram(0);
            glMatrixMode(GL_TEXTURE);glPopMatrix();
            glMatrixMode(GL_PROJECTION);glPopMatrix();
            glMatrixMode(GL_MODELVIEW);glPopMatrix();
            glPopAttrib();
        }
    }
    /** Lets the game draw something of its own in between. */
    public static void pause(){end();}
    public static boolean drawing(){return on;}

    private static final int LETTERS=10,PLAIN=11,ART=12,BOX=13;
    private static void use(int what){
        if(using==what)return;
        boolean now=what==NOISE||what==GRAIN;
        int wanted=what==NOISE?bloodProgram:what==GRAIN?ironProgram:what==BOX?boxProgram:0;
        if(wanted!=running){if(!flat)GL20.glUseProgram(wanted);running=wanted;}
        if(what==LETTERS){
            glEnable(GL_TEXTURE_2D);
            glBindTexture(GL_TEXTURE_2D,sheet);
            GL14.glBlendFuncSeparate(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA,GL_ONE,GL_ONE_MINUS_SRC_ALPHA);
        }else{
            if(now)glBindTexture(GL_TEXTURE_2D,ids[what]);
            if(what==PLAIN){
                glDisable(GL_TEXTURE_2D);
                GL14.glBlendFuncSeparate(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA,GL_ONE,GL_ONE_MINUS_SRC_ALPHA);
            }else{
                glEnable(GL_TEXTURE_2D);
                glBlendFunc(GL_ONE,GL_ONE_MINUS_SRC_ALPHA);
            }
        }
        using=what;
    }
    /** Only draw inside this box, in design pixels. */
    public static void clip(float x,float y,float w,float h){
        flush();
        int l=Math.round(left+x*scale),r=Math.round(left+(x+w)*scale),t=Math.round(top+y*scale),b=Math.round(top+(y+h)*scale);
        glEnable(GL_SCISSOR_TEST);
        glScissor(Math.max(0,l),Math.max(0,screenH-b),Math.max(0,r-Math.max(0,l)),Math.max(0,b-t));
    }
    public static void unclip(){flush();glDisable(GL_SCISSOR_TEST);}

    private static void quad(float x,float y,float w,float h){
        float a=left+x*scale,b=top+y*scale,c=a+w*scale,d=b+h*scale;
        glBegin(GL_QUADS);
        glTexCoord2f(0,0);glVertex2f(a,b);
        glTexCoord2f(w,0);glVertex2f(c,b);
        glTexCoord2f(w,h);glVertex2f(c,d);
        glTexCoord2f(0,h);glVertex2f(a,d);
        glEnd();
    }
    /** A window. head: how high its solid iron top is. The hole shows the world behind it, 0 wide for none. */
    public static void window(float x,float y,float w,float h,float cut,float head,float hx,float hy,float hw,float hh){
        if(Look.calm){Calm.window(x,y,w,h,cut,head,hx,hy,hw,hh);return;}
        if(flat){plain(WINDOW,x,y,w,h,cut,false,0);return;}
        use(GRAIN);
        GL20.glUniform4f(it[3],hx,hy,hx+hw,hy+hh);
        windowHead=head;
        iron(WINDOW,x,y,w,h,cut,false,0,.4f);
        GL20.glUniform4f(it[3],0,0,0,0);
    }
    private static float windowHead;
    /** One iron part. duo: two opposite corners cut and two square, otherwise all four cut. */
    public static void iron(int kind,float x,float y,float w,float h,float cut,boolean duo,float hot,float seed){
        if(w<=0||h<=0||kind==GHOST&&hot<=.004f)return;
        if(Look.calm){Calm.iron(kind,x,y,w,h,cut,hot);return;}
        if(flat){plain(kind,x,y,w,h,cut,duo,hot);return;}
        use(GRAIN);
        GL20.glUniform4f(it[0],w,h,seed*53,seed*37);
        GL20.glUniform4f(it[1],cut,1/scale,kind,hot);
        GL20.glUniform4f(it[2],windowHead,fade,duo?1:0,0);
        quad(x,y,w,h);
    }
    /** Blood in a box. ox, oy: where it starts, inside the box. r: 0 nothing, 1 full. notch: the free corner for the cog. */
    public static void blood(float x,float y,float w,float h,float ox,float oy,float r,float seed,float cut,boolean duo,
                             float gap,float notch,float bay,boolean drops,float wet,float live){
        if(w<1||h<1||r<=0)return;
        if(flat){
            use(PLAIN);
            float a=Math.min(1,r*1.4f);
            shape(x+gap,y+gap,w-2*gap,h-2*gap,Math.max(0,cut-1),duo,.42f,.015f,.025f,a);
            return;
        }
        float far=(float)Math.hypot(Math.max(ox,w-ox),Math.max(oy,h-oy));
        use(NOISE);
        GL20.glUniform4f(at[0],w,h,ox,oy);
        GL20.glUniform4f(at[1],r*(far*1.5f+30),seed,cut,wet);
        GL20.glUniform4f(at[2],gap,1/scale,notch,bay);
        GL20.glUniform4f(at[3],drops?1:0,duo?1:0,duo?1:0,live);
        GL20.glUniform1f(at[4],fade);
        quad(x,y,w,h);
    }
    private static final float[][] SHADES={{.03f,.02f,.023f,.9f},{.14f,.112f,.115f,1},{.018f,.011f,.013f,.86f},{.88f,.83f,.76f,1},
        {.175f,.142f,.145f,1},{.42f,.35f,.34f,1},{1,.96f,.88f,1},{.1f,.08f,.08f,1},{.04f,.028f,.022f,.8f}};
    private static void plain(int kind,float x,float y,float w,float h,float cut,boolean duo,float hot){
        use(PLAIN);
        float[] c=SHADES[kind];
        if(kind==RING||kind==RIM){
            glColor4f(c[0],c[1],c[2],fade);
            glBegin(GL_LINE_LOOP);corners(x,y,w,h,cut,duo);glEnd();
            return;
        }
        float lift=kind==PLATE||kind==BLOCK?1+hot*.5f:1;
        shape(x,y,w,h,cut,duo,Math.min(1,c[0]*lift),Math.min(1,c[1]*lift),Math.min(1,c[2]*lift),kind==GHOST?hot:c[3]);
    }
    private static void shape(float x,float y,float w,float h,float cut,boolean duo,float r,float g,float b,float a){
        glColor4f(r,g,b,a*fade);
        glBegin(GL_POLYGON);corners(x,y,w,h,cut,duo);glEnd();
    }
    private static void corners(float x,float y,float w,float h,float cut,boolean duo){
        point(x+cut,y);
        if(duo)point(x+w,y);else{point(x+w-cut,y);point(x+w,y+cut);}
        point(x+w,y+h-cut);point(x+w-cut,y+h);
        if(duo)point(x,y+h);else{point(x+cut,y+h);point(x,y+h-cut);}
        point(x,y+cut);
    }
    private static void point(float x,float y){glVertex2f(left+x*scale,top+y*scale);}

    /** The horned G. sx, sy: its beat. edge: a dark rim for a place without a window behind it. */
    public static void mark(float x,float y,float h,float sx,float sy,boolean edge){
        if(Look.calm){plainMark(x,y,h,sx,sy,edge);return;}
        if(ids[MARK]==0)return;
        flush();use(ART);
        glBindTexture(GL_TEXTURE_2D,ids[MARK]);
        float w=h*229/360,cx=x+w/2,cy=y+h*.4f;
        float l=cx-w/2*sx,t=cy-h*.4f*sy;
        if(edge)for(int i=0;i<8;i++){
            double a=i*Math.PI/4;
            glColor4f(0,0,0,.55f*fade);
            stamp(l+(float)Math.cos(a)*3,t+(float)Math.sin(a)*3+1,w*sx,h*sy,0);
        }
        glColor4f(fade,fade,fade,fade);
        stamp(l,t,w*sx,h*sy,0);
    }
    /** The G without horns and blood. It sits where the body of the other one is. */
    private static void plainMark(float x,float y,float h,float sx,float sy,boolean edge){
        flush();
        float w=h*229/360,cx=x+w/2,cy=y+h*.45f;
        Glyph g=drawing("mark",w*48/42);
        if(g==null)return;
        if(edge)for(int i=0;i<8;i++){
            double a=i*Math.PI/4;
            stamp(g,cx+(float)Math.cos(a)*3,cy+(float)Math.sin(a)*3+2,sx,sy,0x24000000);
        }
        stamp(g,cx,cy,sx,sy,Look.accent);
        flush();
    }
    private static void stamp(Glyph g,float x,float y,float sx,float sy,int color){
        float zoom=scale/sharp,a=g.w*zoom/2*sx,b=g.h*zoom/2*sy,cx=left+x*scale,cy=top+y*scale,k=1f/sheetW,v=1f/sheetH;
        if(sx==1&&sy==1&&zoom==1){cx=Math.round(cx-a)+a;cy=Math.round(cy-b)+b;}
        add(cx-a,cy-b,cx+a,cy-b,cx+a,cy+b,cx-a,cy+b,g.x*k,g.y*v,(g.x+g.w)*k,(g.y+g.h)*v,color,color,color,color);
    }
    /** The splatter in the bottom right corner of a window. x, y: that corner. */
    public static void splash(float x,float y,float w,float cut,float strength){
        if(ids[SPLAT]==0||Look.calm)return;
        flush();use(ART);
        glBindTexture(GL_TEXTURE_2D,ids[SPLAT]);
        float a=strength*fade,h=w*.76f;
        glColor4f(a,a,a,a);
        stamp(x-w,y-h,w,h,cut);
    }
    private static void stamp(float x,float y,float w,float h,float cut){
        glBegin(GL_POLYGON);
        glTexCoord2f(0,0);point(x,y);
        glTexCoord2f(1,0);point(x+w,y);
        glTexCoord2f(1,1-cut/h);point(x+w,y+h-cut);
        if(cut>0){glTexCoord2f(1-cut/w,1);point(x+w-cut,y+h);}
        glTexCoord2f(0,1);point(x,y+h);
        glEnd();
    }
    /** A picture that is already on the graphics card, such as a cape or a face. Bound without the game's memory of it, inside our own state. */
    public static void image(int id,float x,float y,float w,float h,float u0,float v0,float u1,float v1,boolean crisp){
        flush();use(ART);
        glBindTexture(GL_TEXTURE_2D,id);
        GL14.glBlendFuncSeparate(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA,GL_ONE,GL_ONE_MINUS_SRC_ALPHA);
        glColor4f(1,1,1,fade);
        float a=left+x*scale,b=top+y*scale,c=a+w*scale,d=b+h*scale;
        glBegin(GL_QUADS);
        glTexCoord2f(u0,v0);glVertex2f(a,b);glTexCoord2f(u1,v0);glVertex2f(c,b);
        glTexCoord2f(u1,v1);glVertex2f(c,d);glTexCoord2f(u0,v1);glVertex2f(a,d);
        glEnd();
        using=-2;
    }

    // ---- the calm looks

    /** A flat part with its top left and bottom right corner cut. line 0 wide: none. */
    static void box(float x,float y,float w,float h,float cut,int fill,float strength,int line,float wide){
        box(x,y,w,h,cut,fill,strength,line,wide,-9,fill,false,0,0,0,0);
    }
    /** head: down to here it has the other color. under: a line below that. The hole shows the world, 0 wide for none. */
    static void box(float x,float y,float w,float h,float cut,int fill,float strength,int line,float wide,float head,int top,boolean under,
                    float hx,float hy,float hw,float hh){
        if(w<=0||h<=0||strength<=.004f&&wide<=0)return;
        if(flat){
            use(PLAIN);
            if(strength>0)shape(x,y,w,h,cut,true,(fill>>16&255)/255f,(fill>>8&255)/255f,(fill&255)/255f,strength);
            if(wide>0){glColor4f((line>>16&255)/255f,(line>>8&255)/255f,(line&255)/255f,fade);glBegin(GL_LINE_LOOP);corners(x,y,w,h,cut,true);glEnd();}
            return;
        }
        use(BOX);
        GL20.glUniform4f(flatAt[0],w,h,cut,1/scale);
        tone(flatAt[1],fill,strength);tone(flatAt[2],line,wide);
        GL20.glUniform4f(flatAt[3],head,fade,0,0);
        GL20.glUniform4f(flatAt[4],hx,hy,hx+hw,hy+hh);
        tone(flatAt[5],top,under?1:0);
        quad(x,y,w,h);
    }
    private static void tone(int place,int color,float a){GL20.glUniform4f(place,(color>>16&255)/255f,(color>>8&255)/255f,(color&255)/255f,a);}
    /** The soft shadow of such a part. It reaches this far past its edge. */
    static void shadow(float x,float y,float w,float h,float cut,float far,float strength){
        if(flat)return;
        use(BOX);
        GL20.glUniform4f(flatAt[0],w,h,cut,1/scale);
        tone(flatAt[1],0,strength);
        GL20.glUniform4f(flatAt[3],-9,fade,far,0);
        quad(x-far,y-far,w+2*far,h+2*far);
    }
    /** The small pictures as textures, each for one size in real pixels. */
    private static final Map<String,int[]> small=new HashMap<>();
    private static int smallFor;
    private static void forget(){
        for(int[] one:small.values())glDeleteTextures(one[0]);
        small.clear();
        if(!Look.calm)Calm.drop();
        smallFor=Look.calm?Look.accent:0;
    }
    /** A small picture, from its top down to up. */
    static void small(String name,float x,float y,float w,float h,float up,float strength){
        int pw=Math.max(1,Math.round(w*sharp)),ph=Math.max(1,Math.round(h*sharp));
        String key=name+pw+'x'+ph;
        int[] one=small.get(key);
        if(one==null){
            BufferedImage image=pw>4096||ph>4096?null:Calm.picture(name,pw,ph);
            if(image==null)return;
            byte[] data=new byte[pw*ph*4];
            int n=0;
            for(int c:image.getRGB(0,0,pw,ph,null,0,pw)){
                int a=c>>>24;
                data[n++]=(byte)((c>>16&255)*a/255);data[n++]=(byte)((c>>8&255)*a/255);data[n++]=(byte)((c&255)*a/255);data[n++]=(byte)a;
            }
            flush();
            small.put(key,one=new int[]{texture(pw,ph,data,GL_RGBA8,GL_RGBA,GL12.GL_CLAMP_TO_EDGE)});
            using=-2;
        }
        flush();use(ART);
        glBindTexture(GL_TEXTURE_2D,one[0]);
        float l=left+x*scale,t=top+y*scale;
        if(scale==sharp){l=Math.round(l);t=Math.round(t);}
        float v=Math.min(1,up/h),r=l+w*scale,b=t+h*v*scale,a=strength*fade;
        glColor4f(a,a,a,a);
        glBegin(GL_QUADS);
        glTexCoord2f(0,0);glVertex2f(l,t);glTexCoord2f(1,0);glVertex2f(r,t);
        glTexCoord2f(1,v);glVertex2f(r,b);glTexCoord2f(0,v);glVertex2f(l,b);
        glEnd();
        using=-2;
    }

    /** One side of a turned box. Runs of the same picture go out together; {@link #close3} ends them. */
    static void quad3(int id,float light,float ax,float ay,float au,float av,float bx,float by,float bu,float bv,
                      float cx,float cy,float cu,float cv,float dx,float dy,float du,float dv){
        if(sides!=id){
            close3();flush();use(ART);
            glBindTexture(GL_TEXTURE_2D,id);
            GL14.glBlendFuncSeparate(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA,GL_ONE,GL_ONE_MINUS_SRC_ALPHA);
            glBegin(GL_QUADS);
            sides=id;
        }
        glColor4f(light,light,light,fade);
        glTexCoord2f(au,av);point(ax,ay);glTexCoord2f(bu,bv);point(bx,by);
        glTexCoord2f(cu,cv);point(cx,cy);glTexCoord2f(du,dv);point(dx,dy);
    }
    private static int sides;
    static void close3(){if(sides!=0){glEnd();sides=0;using=-2;}}

    // ---- letters, icons and flat colour: all from one sheet, drawn together

    private static final class Glyph {
        /** Place on the sheet, where it sits from the pen, how far the pen moves. Real pixels. */
        int x,y,w,h,ox,oy,step;
    }
    private static final class Face {
        final int font,size;
        final boolean hand=scratched;
        final Font face,spare;
        final Glyph[] near=new Glyph[256];
        final Map<Integer,Glyph> rest=new HashMap<>();
        Face(int font,int size){
            this.font=font;this.size=size;
            face=parts.fonts[font].deriveFont(size/4f);
            spare=new Font(Font.SANS_SERIF,font==BOLD?Font.BOLD:Font.PLAIN,12).deriveFont(size/4f*.92f);
        }
    }
    private static final FontRenderContext METRICS=new FontRenderContext(null,true,true);
    private static final List<Face> faces=new ArrayList<>();
    private static final Map<String,Glyph[]> icons=new HashMap<>();
    private static Face last;
    private static int sheet,sheetW,sheetH,penX,penY,rowTall;
    private static float[] spots=new float[1024*16];
    private static int[] tints=new int[1024*4];
    private static int quads;

    /** Draws the waiting letters now, for example before something that lies on top of them. */
    public static void flush(){
        if(quads==0)return;
        use(LETTERS);
        glBegin(GL_QUADS);
        int n=0,was=0;
        boolean first=true;
        for(int i=0;i<quads*4;i++){
            int c=tints[i];
            if(first||c!=was){
                glColor4f((c>>16&255)/255f,(c>>8&255)/255f,(c&255)/255f,(c>>>24)/255f*fade);
                was=c;first=false;
            }
            glTexCoord2f(spots[n+2],spots[n+3]);
            glVertex2f(spots[n],spots[n+1]);
            n+=4;
        }
        glEnd();
        quads=0;
    }
    private static void add(float x0,float y0,float x1,float y1,float x2,float y2,float x3,float y3,
                            float u0,float v0,float u1,float v1,int a,int b,int c,int d){
        if(quads*16>=spots.length){spots=java.util.Arrays.copyOf(spots,spots.length*2);tints=java.util.Arrays.copyOf(tints,tints.length*2);}
        int n=quads*16,k=quads*4;
        spots[n]=x0;spots[n+1]=y0;spots[n+2]=u0;spots[n+3]=v0;
        spots[n+4]=x1;spots[n+5]=y1;spots[n+6]=u1;spots[n+7]=v0;
        spots[n+8]=x2;spots[n+9]=y2;spots[n+10]=u1;spots[n+11]=v1;
        spots[n+12]=x3;spots[n+13]=y3;spots[n+14]=u0;spots[n+15]=v1;
        tints[k]=a;tints[k+1]=b;tints[k+2]=c;tints[k+3]=d;
        quads++;
    }
    private static int wide(){return sharp>1.2f?2048:1024;}
    private static int tall(){return sharp>.75f?2048:1024;}
    /** Makes room on the sheet. When it is full, everything on it is made again as it is needed. */
    private static Glyph place(int w,int h){
        if(sheet==0){
            sheetW=wide();sheetH=tall();
            sheet=texture(sheetW,sheetH,new byte[sheetW*sheetH],GL_ALPHA8,GL_ALPHA,GL12.GL_CLAMP_TO_EDGE);
            using=-2;wipe();
        }
        if(penX+w+2>sheetW){penX=1;penY+=rowTall+2;rowTall=0;}
        if(penY+h+2>sheetH){
            flush();
            wipe();
            if(h+penY+2>sheetH||w+penX+2>sheetW)return null;
        }
        Glyph g=new Glyph();
        g.x=penX;g.y=penY;g.w=w;g.h=h;
        penX+=w+2;rowTall=Math.max(rowTall,h);
        return g;
    }
    private static void wipe(){
        faces.clear();icons.clear();last=null;
        penX=1;penY=1;rowTall=0;
        // One solid spot for flat colour.
        byte[] solid=new byte[64];
        java.util.Arrays.fill(solid,(byte)255);
        penX=11;rowTall=8;
        put(1,1,8,8,solid);
    }
    private static void put(int x,int y,int w,int h,byte[] data){
        ByteBuffer b=BufferUtils.createByteBuffer(data.length);
        b.put(data).flip();
        glPushClientAttrib(GL_CLIENT_PIXEL_STORE_BIT);
        try{
            rows();
            glBindTexture(GL_TEXTURE_2D,sheet);
            glTexSubImage2D(GL_TEXTURE_2D,0,x,y,w,h,GL_ALPHA,GL_UNSIGNED_BYTE,b);
        }finally{glPopClientAttrib();}
        using=-2;
    }
    private interface Pen { void draw(Graphics2D g); }
    private static void bake(Glyph g,double strength,Pen pen){
        BufferedImage image=new BufferedImage(g.w,g.h,BufferedImage.TYPE_INT_ARGB);
        Graphics2D c=image.createGraphics();
        try{
            c.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            c.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL,RenderingHints.VALUE_STROKE_PURE);
            c.setColor(Color.WHITE);
            pen.draw(c);
        }finally{c.dispose();}
        int[] pixels=((DataBufferInt)image.getRaster().getDataBuffer()).getData();
        byte[] out=new byte[pixels.length];
        for(int i=0;i<out.length;i++)out[i]=(byte)Math.round(Math.pow((pixels[i]>>>24)/255.0,strength)*255);
        put(g.x,g.y,g.w,g.h,out);
    }
    private static Face face(int font,float size){
        if(sheet==0)place(1,1);
        int want=Math.max(28,Math.round(size*sharp*4));
        if(last!=null&&last.font==font&&last.size==want&&last.hand==scratched)return last;
        for(int i=0;i<faces.size();i++){Face f=faces.get(i);if(f.font==font&&f.size==want&&f.hand==scratched)return last=f;}
        Face made=new Face(font,want);
        faces.add(made);
        return last=made;
    }
    private static Glyph glyph(Face f,int c){
        Glyph g=c<256?f.near[c]:f.rest.get(c);
        if(g!=null)return g;
        if(f.hand&&(c&0xffff)<128&&Scratch.has((char)(c&0xffff)))return scratch(f,c);
        Font font=f.face.canDisplay(c)?f.face:f.spare;
        GlyphVector v=font.createGlyphVector(METRICS,new String(Character.toChars(c)));
        Shape line=v.getOutline();
        Rectangle2D box=line.getBounds2D();
        int step=Math.round((float)v.getGlyphPosition(v.getNumGlyphs()).getX());
        if(box.isEmpty()){g=new Glyph();g.step=step;}
        else{
            int x=(int)Math.floor(box.getMinX())-1,y=(int)Math.floor(box.getMinY())-1;
            int w=(int)Math.ceil(box.getMaxX())+1-x,h=(int)Math.ceil(box.getMaxY())+1-y;
            g=place(w,h);
            if(g==null)return new Glyph();
            g.ox=x;g.oy=y;g.step=step;
            bake(g,.86,p->{p.translate(-x,-y);p.fill(line);});
            if(!faces.contains(f)){java.util.Arrays.fill(f.near,null);f.rest.clear();faces.add(f);last=f;}
        }
        if(c<256)f.near[c]=g;else f.rest.put(c,g);
        return g;
    }
    /** A scratched letter. The high bits of c say which hand cut it. */
    private static Glyph scratch(Face f,int c){
        char letter=(char)(c&0xffff);
        double size=f.size/4.0;
        Glyph g;
        int step=(int)Math.round(Scratch.step(letter,size));
        if(letter==' '){g=new Glyph();g.step=step;}
        else{
            int side=(int)Math.ceil(size*.2)+2,up=(int)Math.ceil(size*1.05)+2,down=(int)Math.ceil(size*.45)+2;
            g=place(step+side*2,up+down);
            if(g==null)return new Glyph();
            g.ox=-side;g.oy=-up;g.step=step;
            bake(g,.8,p->Scratch.letter(p,letter,side,up,size,f.font==BOLD,c>>>16));
            if(!faces.contains(f)){java.util.Arrays.fill(f.near,null);f.rest.clear();faces.add(f);last=f;}
        }
        if(c<256)f.near[c]=g;else f.rest.put(c,g);
        return g;
    }
    /** How wide a text is, in design pixels. */
    public static float width(String s,float size,int font){
        if(s.isEmpty())return 0;
        ready();
        Face f=face(font,size);
        int sum=0;
        for(int i=0;i<s.length();){int c=s.codePointAt(i);i+=Character.charCount(c);sum+=glyph(f,c).step;}
        return sum/sharp;
    }
    /** Widths may be asked for before the drawing starts. */
    private static void ready(){
        if(on)return;
        throw new IllegalStateException("menu drawing is not open");
    }
    /** Text that fits, with dots at the end when it had to be cut. */
    public static String fit(String s,float room,float size,int font){
        if(room<=0)return "";
        if(width(s,size,font)<=room)return s;
        float dots=width("...",size,font);
        int end=s.length();
        while(end>0&&width(s.substring(0,end),size,font)+dots>room)end=s.offsetByCodePoints(end,-1);
        while(end>0&&s.charAt(end-1)==' ')end--;
        return end==0?"":s.substring(0,end)+"...";
    }
    /** Text with its middle at the height y. */
    public static void text(String s,float x,float y,float size,int font,int color){
        if(s.isEmpty())return;
        Face f=face(font,size);
        float px=size*sharp,zoom=scale/sharp;
        double pen=left+x*scale,line=top+y*scale+px*.27f*zoom;
        if(zoom==1){pen=Math.round(pen);line=Math.round(line);}
        for(int i=0;i<s.length();){
            int c=s.codePointAt(i),hand=f.hand&&c<128?i%Scratch.HANDS<<16:0;i+=Character.charCount(c);
            Glyph g=glyph(f,c|hand);
            if(g.w>0){
                float a=(float)(pen+g.ox*zoom),b=(float)(line+g.oy*zoom),r=a+g.w*zoom,d=b+g.h*zoom,k=1f/sheetW,v=1f/sheetH;
                add(a,b,r,b,r,d,a,d,g.x*k,g.y*v,(g.x+g.w)*k,(g.y+g.h)*v,color,color,color,color);
            }
            pen+=g.step*zoom;
        }
    }
    public static void center(String s,float x,float w,float y,float size,int font,int color){
        String shown=fit(s,w,size,font);
        text(shown,x+(w-width(shown,size,font))/2,y,size,font,color);
    }
    public static void right(String s,float x,float y,float size,int font,int color){text(s,x-width(s,size,font),y,size,font,color);}
    /** Several lines. Returns how many there were. Draws nothing when color is 0. */
    public static int lines(String s,float x,float y,float w,float size,float step,int font,int color,int most){
        int count=0,from=0;
        while(from<s.length()&&count<most){
            int end=from,good=from;
            while(end<s.length()){
                int next=s.indexOf(' ',end+1);
                if(next<0)next=s.length();
                if(width(s.substring(from,next),size,font)>w&&good>from)break;
                good=end=next;
            }
            String line=s.substring(from,good);
            if(count==most-1&&good<s.length())line=fit(s.substring(from),w,size,font);
            if(color!=0)text(fit(line,w,size,font),x,y+count*step,size,font,color);
            from=good;
            while(from<s.length()&&s.charAt(from)==' ')from++;
            count++;
        }
        return count;
    }
    /** An icon as it is on the sheet, made for this size. */
    private static Glyph drawing(String name,float size){
        if(sheet==0)place(1,1);
        int side=Math.max(6,Math.round(size*sharp));
        Glyph[] made=icons.get(name);
        Glyph g=null;
        if(made!=null)for(Glyph one:made)if(one.step==side)g=one;
        if(g==null){
            Shape[] shape=parts.icons.get(name);
            if(shape==null)shape=parts.icons.get("none");
            if(shape==null)return null;
            final Shape[] s=shape;
            double u=side/48.0;
            int pad=(int)Math.ceil(4*u)+1;
            g=place(side+pad*2,side+pad*2);
            if(g==null)return null;
            g.ox=pad;g.step=side;
            bake(g,.92,p->{
                p.translate(pad,pad);p.scale(u,u);
                if(s[1]!=null)p.fill(s[1]);
                if(s[0]!=null){p.setStroke(new BasicStroke(4,BasicStroke.CAP_BUTT,BasicStroke.JOIN_MITER,3));p.draw(s[0]);}
            });
            made=icons.get(name);
            Glyph[] more=made==null?new Glyph[1]:java.util.Arrays.copyOf(made,made.length+1);
            more[more.length-1]=g;
            icons.put(name,more);
        }
        return g;
    }
    /** An icon in a square of this size. turn in degrees. */
    public static void icon(String name,float x,float y,float size,int color,float turn){
        Glyph g=drawing(name,size);
        if(g==null)return;
        float zoom=scale/sharp,half=g.w*zoom/2,cx=left+(x+size/2)*scale,cy=top+(y+size/2)*scale,k=1f/sheetW,v=1f/sheetH;
        if(turn==0){
            if(zoom==1){cx=Math.round(cx-half)+half;cy=Math.round(cy-half)+half;}
            add(cx-half,cy-half,cx+half,cy-half,cx+half,cy+half,cx-half,cy+half,g.x*k,g.y*v,(g.x+g.w)*k,(g.y+g.h)*v,color,color,color,color);
        }else{
            float c=(float)Math.cos(Math.toRadians(turn))*half,s=(float)Math.sin(Math.toRadians(turn))*half;
            add(cx-c+s,cy-s-c,cx+c+s,cy+s-c,cx+c-s,cy+s+c,cx-c-s,cy-s+c,g.x*k,g.y*v,(g.x+g.w)*k,(g.y+g.h)*v,color,color,color,color);
        }
    }
    public static void icon(String name,float x,float y,float size,int color){icon(name,x,y,size,color,0);}
    /** Flat colour. Waits like the letters do. */
    public static void fill(float x,float y,float w,float h,int color){fill(x,y,w,h,color,color,color,color);}
    /** Flat colour that runs between its four corners: top left, top right, bottom right, bottom left. */
    public static void fill(float x,float y,float w,float h,int a,int b,int c,int d){
        if(w<=0||h<=0)return;
        if(sheet==0)place(1,1);
        float l=left+x*scale,t=top+y*scale,r=l+w*scale,e=t+h*scale;
        if(scale==sharp){l=Math.round(l);t=Math.round(t);r=Math.max(l+1,Math.round(r));e=Math.max(t+1,Math.round(e));}
        float k=5f/sheetW,v=5f/sheetH;
        add(l,t,r,t,r,e,l,e,k,v,k,v,a,b,c,d);
    }
    /** A line around a box, inside of it. */
    public static void frame(float x,float y,float w,float h,float line,int color){
        fill(x,y,w,line,color);fill(x,y+h-line,w,line,color);
        fill(x,y+line,line,h-2*line,color);fill(x+w-line,y+line,line,h-2*line,color);
    }
    /** Darkens the whole screen. */
    public static void shade(int color){
        fill(-left/scale,-top/scale,screenW/scale,screenH/scale,color);
        flush();
    }
    public static int tint(int color,float alpha){
        return color&0xffffff|Math.round((color>>>24)*Math.max(0,Math.min(1,alpha)))<<24;
    }
    public static int blend(int from,int to,float t){
        if(t<=0)return from;
        if(t>=1)return to;
        int out=0;
        for(int s=0;s<32;s+=8){int a=from>>>s&255,b=to>>>s&255;out|=Math.round(a+(b-a)*t)<<s;}
        return out;
    }
    /** For the tests of the plain look. */
    static void plainOnly(){flat=true;}

    /** How big one design pixel is on this screen. Small windows get a bit more, so that words stay readable. */
    public static float unit(int w,int h){
        float g=Math.min(w/1920f,h/1080f);
        return Math.max(g,Math.min(.62f,Math.min(w/1310f,h/700f)));
    }
}
