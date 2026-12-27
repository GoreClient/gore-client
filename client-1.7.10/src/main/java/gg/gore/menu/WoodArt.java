package gg.gore.menu;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReferenceArray;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL20;

import static org.lwjgl.opengl.GL11.*;

/**
 * The finished pictures of the main menu and the one shader that mixes them: the wood, or the meadow of the calm looks. Reading and unpacking happens on helper threads,
 * so the menu never waits. All of it leaves the graphics card when a world starts and comes back with the menu.
 */
final class WoodArt {
    /** The most pictures a look has. */
    private static final int PICTURES=7;
    private static final String BASE="/assets/gore/textures/gui/title/";
    /** The pictures of each look. The grain comes after them and is made here. */
    private static final String[][] NAMES={{"hand","fire1","fire2","near","flame","mask"},{"meadow","tulips","clouds","cut"}};
    private static final String[][] SLOTS={{"tHand","tF1","tF2","tNear","tFlame","tMask","tGrain"},{"tMeadow","tTulips","tClouds","tCut","tGrain"}};
    private static final int GRAIN_SIDE=256;
    private static final class Picture {
        final int w,h;
        final byte[] bgr;
        Picture(int w,int h,byte[] bgr){this.w=w;this.h=h;this.bgr=bgr;}
    }
    private static final int[] ids=new int[PICTURES];
    /** What the helper threads have finished. A new one for each round, so late answers of an old round go nowhere. */
    private static AtomicReferenceArray<Picture> waiting;
    private static ByteBuffer upload;
    private static int there,dotId;
    /** Which look the pictures on the graphics card are for. */
    private static int look;
    private static final int[] programs=new int[2];
    /** One bit for each look that cannot be shown. */
    private static volatile int broken;
    static final class Uniforms {
        int view,pan,smear,grainO,beam,fire,rise,box1,box2,cell,glow,name,grainA,air,eyes;
    }
    private static final Uniforms[] AT={new Uniforms(),new Uniforms()};
    static Uniforms at=AT[0];

    private WoodArt(){}

    /** False when this computer cannot show it. Then the game's own menu stays. */
    static boolean usable(){return !broken(wanted());}
    static boolean ready(){return look==wanted()&&there==count();}
    private static int wanted(){return Look.calm?1:0;}
    private static int count(){return NAMES[look].length+1;}
    private static boolean broken(int look){return (broken>>look&1)!=0;}
    private static synchronized void fail(int look,String what,Throwable cause){
        if(!broken(look))System.err.println("[Gore] Main menu picture unavailable, using the standard menu: "+what+(cause==null?"":" ("+cause+")"));
        broken|=1<<look;
    }

    /** Starts reading, once. Cheap to call again. */
    static void prepare(){
        Look.follow();
        // The other look was chosen. Its pictures go when the menu is drawn next.
        if(look!=wanted()&&(waiting!=null||there!=0))return;
        look=wanted();
        if(broken(look)||waiting!=null||there==count())return;
        final int mine=look,grain=NAMES[look].length;
        final AtomicReferenceArray<Picture> round=waiting=new AtomicReferenceArray<>(count());
        // Biggest first, on two threads: the PC is often still busy starting the game.
        final java.util.concurrent.atomic.AtomicInteger next=new java.util.concurrent.atomic.AtomicInteger();
        for(int n=0;n<2;n++){
            Thread thread=new Thread(()->{
                for(int i;(i=next.getAndIncrement())<=grain&&!broken(mine);){
                    try{round.set(i,i==grain?grain():read(NAMES[mine][i]));}
                    catch(IOException|RuntimeException|LinkageError bad){fail(mine,i==grain?"grain":NAMES[mine][i],bad);}
                }
            },"Gore menu picture");
            thread.setDaemon(true);
            thread.start();
        }
    }
    private static Picture read(String name)throws IOException{
        try(InputStream in=WoodArt.class.getResourceAsStream(BASE+name+".jpg")){
            if(in==null)throw new IOException("missing");
            BufferedImage image=ImageIO.read(new MemoryCacheImageInputStream(in));
            if(image==null)throw new IOException("unreadable");
            int w=image.getWidth(),h=image.getHeight();
            if(image.getType()==BufferedImage.TYPE_3BYTE_BGR){
                byte[] data=((DataBufferByte)image.getRaster().getDataBuffer()).getData();
                if(data.length==w*h*3)return new Picture(w,h,data);
            }
            byte[] data=new byte[w*h*3];
            int[] row=new int[w];
            for(int y=0,n=0;y<h;y++){
                image.getRGB(0,y,w,1,row,0,w);
                for(int p:row){data[n++]=(byte)p;data[n++]=(byte)(p>>8);data[n++]=(byte)(p>>16);}
            }
            return new Picture(w,h,data);
        }
    }
    private static Picture grain(){
        int s=GRAIN_SIDE,mask=s-1;
        Random dice=new Random(5);
        float[] a=new float[s*s];
        for(int i=0;i<a.length;i++)a[i]=dice.nextFloat()+dice.nextFloat()+dice.nextFloat()-1.5f;
        byte[] data=new byte[s*s*3];
        for(int y=0;y<s;y++)for(int x=0;x<s;x++){
            float sum=0;
            for(int j=-1;j<2;j++)for(int i=-1;i<2;i++)
                sum+=a[(y+j&mask)*s+(x+i&mask)]*(i==0&&j==0?1:i!=0&&j!=0?.35f:.6f);
            byte v=(byte)Math.max(0,Math.min(255,Math.round((.5f+sum*.19f)*255)));
            int n=(y*s+x)*3;
            data[n]=data[n+1]=data[n+2]=v;
        }
        return new Picture(s,s,data);
    }

    /** One picture for each frame goes to the graphics card. Only between {@link TitleArt#begin} and end. */
    static void step(){
        if(look!=wanted()){release();prepare();}
        if(waiting==null)return;
        int count=count();
        for(int i=0;i<count;i++){
            Picture p=waiting.get(i);
            if(p==null)continue;
            waiting.set(i,null);
            ids[i]=texture(ids[i],p.w,p.h,p.bgr,GL_RGB8,GL12.GL_BGR,i==count-1||look==1&&i==2?GL_REPEAT:GL12.GL_CLAMP_TO_EDGE);
            if(ids[i]!=0)there++;
            break;
        }
        if(there==count){waiting=null;upload=null;}
    }
    private static int texture(int id,int w,int h,byte[] data,int inside,int format,int wrap){
        if(upload==null||upload.capacity()<data.length)upload=BufferUtils.createByteBuffer(Math.max(data.length,there<count()?12<<20:0));
        upload.clear();
        upload.put(data).flip();
        glPushClientAttrib(GL_CLIENT_PIXEL_STORE_BIT);
        try{
            glPixelStorei(GL_UNPACK_ALIGNMENT,1);
            glPixelStorei(GL_UNPACK_ROW_LENGTH,0);
            glPixelStorei(GL_UNPACK_SKIP_ROWS,0);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS,0);
            if(id==0)id=glGenTextures();
            glBindTexture(GL_TEXTURE_2D,id);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,wrap);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,wrap);
            glTexImage2D(GL_TEXTURE_2D,0,inside,w,h,0,format,GL_UNSIGNED_BYTE,upload);
            if(glGetTexLevelParameteri(GL_TEXTURE_2D,0,GL_TEXTURE_WIDTH)!=w)fail(look,"texture "+w+"x"+h,null);
        }finally{glPopClientAttrib();}
        return id;
    }
    /** Binds the soft round dot of the sparks. */
    static void dot(){
        if(dotId!=0){glBindTexture(GL_TEXTURE_2D,dotId);return;}
        byte[] alpha=new byte[64*64];
        for(int v=0;v<64;v++)for(int c=0;c<64;c++){
            double q=Math.cos(Math.min(1,Math.hypot(c-31.5,v-31.5)/31)*Math.PI/2);
            alpha[v*64+c]=(byte)Math.round(q*q*255);
        }
        dotId=texture(0,64,64,alpha,GL_ALPHA8,GL_ALPHA,GL12.GL_CLAMP_TO_EDGE);
        if(there==count())upload=null;
    }

    /** Called when a world is there: nothing of the menu may cost memory while playing. */
    static void release(){
        if(waiting==null&&there==0&&dotId==0)return;
        waiting=null;upload=null;there=0;
        for(int i=0;i<PICTURES;i++)if(ids[i]!=0){glDeleteTextures(ids[i]);ids[i]=0;}
        if(dotId!=0){glDeleteTextures(dotId);dotId=0;}
    }

    /** Turns the shader on with every picture in its place. False when the graphics card refuses it. */
    static boolean film(){
        if(programs[look]==0&&!broken(look))build();
        if(broken(look)||programs[look]==0)return false;
        at=AT[look];
        for(int i=count()-1;i>=0;i--){
            org.lwjgl.opengl.GL13.glActiveTexture(org.lwjgl.opengl.GL13.GL_TEXTURE0+i);
            glBindTexture(GL_TEXTURE_2D,ids[i]);
        }
        GL20.glUseProgram(programs[look]);
        return true;
    }
    private static void build(){
        int shader=0,made=0;
        Uniforms at=AT[look];
        try{
            shader=GL20.glCreateShader(GL20.GL_FRAGMENT_SHADER);
            GL20.glShaderSource(shader,look==1?MeadowShader.FILM:WoodShader.FILM);
            GL20.glCompileShader(shader);
            if(GL20.glGetShaderi(shader,GL20.GL_COMPILE_STATUS)==0){fail(look,"shader "+GL20.glGetShaderInfoLog(shader,2000),null);return;}
            made=GL20.glCreateProgram();
            GL20.glAttachShader(made,shader);
            GL20.glLinkProgram(made);
            if(GL20.glGetProgrami(made,GL20.GL_LINK_STATUS)==0){fail(look,"program "+GL20.glGetProgramInfoLog(made,2000),null);return;}
            GL20.glUseProgram(made);
            String[] pictures=SLOTS[look];
            for(int i=0;i<pictures.length;i++)GL20.glUniform1i(GL20.glGetUniformLocation(made,pictures[i]),i);
            at.view=GL20.glGetUniformLocation(made,"view");at.pan=GL20.glGetUniformLocation(made,"pan");
            at.smear=GL20.glGetUniformLocation(made,"smear");at.grainO=GL20.glGetUniformLocation(made,"grainO");
            at.beam=GL20.glGetUniformLocation(made,"beam");at.fire=GL20.glGetUniformLocation(made,"fire");
            at.rise=GL20.glGetUniformLocation(made,"rise");at.box1=GL20.glGetUniformLocation(made,"box1");
            at.box2=GL20.glGetUniformLocation(made,"box2");at.cell=GL20.glGetUniformLocation(made,"cell");
            at.glow=GL20.glGetUniformLocation(made,"glow");at.name=GL20.glGetUniformLocation(made,"name");
            at.grainA=GL20.glGetUniformLocation(made,"grainA");
            at.air=GL20.glGetUniformLocation(made,"air");at.eyes=GL20.glGetUniformLocation(made,"eyes");
            GL20.glUseProgram(0);
            programs[look]=made;made=0;
        }catch(RuntimeException|LinkageError bad){fail(look,"shader",bad);
        }finally{
            if(made!=0)GL20.glDeleteProgram(made);
            if(shader!=0)GL20.glDeleteShader(shader);
        }
    }
}
