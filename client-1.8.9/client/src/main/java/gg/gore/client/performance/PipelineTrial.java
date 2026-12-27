package gg.gore.client.performance;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.IntBuffer;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.*;

public final class PipelineTrial {
    public static final boolean PROFILE = Boolean.getBoolean("gore.trial.profile");
    static final String series=System.getProperty("gore.trial.series","0");
    static final String[] fullModes=series.contains(",") ? series.split(",") : null;
    static final int interval = Integer.getInteger("gore.trial.interval",3000);
    public static int frame, mode = Integer.getInteger("gore.trial.fixedMode", 0);
    static long dc, last, swap, pumps, terrain, scene, t0, t1;
    static int draws, commands;
    static MethodHandle gdiSwap, getInt, getAddress;
    public static MethodHandle find(String cls,String name,Class<?> ret,Class<?>... params) throws Exception {
        return MethodHandles.publicLookup().findStatic(Class.forName("org.lwjgl."+cls),name,MethodType.methodType(ret,params));
    }
    static void init() throws Throwable {
        dc=(long)find("opengl.WGL","wglGetCurrentDC",long.class).invokeExact();
        getInt=find("system.MemoryUtil","memGetInt",int.class,long.class);
        getAddress=find("system.MemoryUtil","memGetAddress",long.class,long.class);
        gdiSwap=find("system.windows.GDI32","nSwapBuffers",int.class,long.class,long.class);
        int id=(int)find("system.windows.GDI32","nGetPixelFormat",int.class,long.class,long.class).invokeExact(0L,dc);
        int[] attrs={0x2007,0x2014,0x201b,0x2022,0x2023,0x2042,0x2011,0x2003};
        int[] values=new int[attrs.length];
        boolean ok=(boolean)find("opengl.WGLARBPixelFormat","wglGetPixelFormatAttribivARB",boolean.class,long.class,int.class,int.class,int[].class,int[].class).invokeExact(dc,id,0,attrs,values);
        int vsync=(int)find("opengl.WGLEXTSwapControl","wglGetSwapIntervalEXT",int.class).invokeExact();
        System.out.println("event=gore_gl_info version="+GL11.glGetString(GL11.GL_VERSION)+" renderer="+GL11.glGetString(GL11.GL_RENDERER)+" pixel="+id+" attrs="+java.util.Arrays.toString(values)+" ok="+ok+" swapInterval="+vsync+" size="+Display.getWidth()+"x"+Display.getHeight()+" focus="+Display.isActive()+" err="+GL11.glGetError());
    }
    public static void batch(int primitive, long counts, int type, long offsets, int size, long bases) {
        ++draws;
        commands+=size;
        if(frame!=6300) return;
        try {
            int count=0, min=Integer.MAX_VALUE, max=0,from=0;
            StringBuilder b=new StringBuilder();
            for(int i=0;i<size;i++){
                int n=(int)getInt.invokeExact(counts+i*4L);
                int base=(int)getInt.invokeExact(bases+i*4L);
                long address=(long)getAddress.invokeExact(offsets+i*8L);
                if(address!=0) from++;
                if(i<4) b.append(base).append(':').append(n).append('/');
                min=Math.min(min,base);
                max=Math.max(max,base+n/6*4);
                count+=n;
            }
            System.out.println("event=gore_gl_batch prog="+GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)+" vao="+GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING)+" ebo="+GL11.glGetInteger(GL15.GL_ELEMENT_ARRAY_BUFFER_BINDING)+" prim="+primitive+" type="+type+" draws="+size+" count="+count+" range="+(max-min)+" nonzero="+from+" sample="+b);
        }catch(Throwable e){throw new RuntimeException(e);}
    }
    public static void terrainStart(){t0=System.nanoTime();}
    public static void terrainEnd(){terrain+=System.nanoTime()-t0;}
    public static void worldStart(){TrialFrames.frameStart();TerrainCoverageReplay.frameStart();TerrainAudit.start();t1=System.nanoTime();}
    public static void worldEnd(){scene+=System.nanoTime()-t1;TerrainCoverageReplay.frameEnd();}
    public static void update(Minecraft game) {
        if (game.world==null || game.screen!=null) {Display.update();return;}
        try {
            if(frame==0)init();
            TerrainAudit.pre();
            TrialFrames.beforePresent();
            long a=System.nanoTime();
            Display.swapBuffers();
            long b=System.nanoTime();
            Display.processMessages();
            long c=System.nanoTime();
            swap+=b-a;
            pumps+=c-b;
            if(++frame%interval==0){
                TerrainAudit.report();
                TerrainCoverageReplay.report();
                TerrainArrayTrial.report();
                StableTerrainCommands.report();
                double div=interval*1000.0;
                System.out.println("event=gore_gl_trial frame="+frame+" mode="+mode+" us="+((c-last)/div)+" swap="+swap/div+" pump="+pumps/div+" terrain="+terrain/div+" world="+scene/div+" batches="+(float)draws/interval+" cmds="+(float)commands/interval+" err="+GL11.glGetError()+" active="+Display.isActive());
                swap=pumps=terrain=scene=draws=commands=0;
                int block=frame/interval-1;
                mode=fullModes==null ? Character.digit(series.charAt(block%series.length()),36)
                    : Integer.parseInt(fullModes[block%fullModes.length]);
                last=System.nanoTime();
            }
        }catch(Throwable e){throw new RuntimeException(e);}
    }
}
