package gg.gore.client.performance;
import org.lwjgl.opengl.*;

public final class TerrainAudit {
    static int[] queries=new int[4096], sizes=new int[4096];
    static int listCount=0, hidden, chests;
    static int[] timer=new int[48];
    static double prep, wait;
    static int[] queue=new int[6];
    static int ring, samples;
    static boolean measure=Boolean.getBoolean("gore.trial.audit");
    static final boolean invalidateDepth=Boolean.getBoolean("gore.trial.depthInvalidate");
    static void start(){
        if(!measure)return;
        int frame=PipelineTrial.frame;
        if(timer[0]==0)for(int i=0;i<timer.length;i++)timer[i]=GL15.glGenQueries();
        if(frame>16) {
            long a=GL33.glGetQueryObjectui64(timer[ring],GL15.GL_QUERY_RESULT);
            long b=GL33.glGetQueryObjectui64(timer[ring+1],GL15.GL_QUERY_RESULT);
            long c=GL33.glGetQueryObjectui64(timer[(ring+3)%48],GL15.GL_QUERY_RESULT);
            if(a<b && b<c && c-a<50000000L){prep+=b-a; wait+=c-b; samples++;}
        }
        GL33.glQueryCounter(timer[ring],GL33.GL_TIMESTAMP);
    }
    static final java.nio.IntBuffer depth=org.lwjgl.BufferUtils.createIntBuffer(1).put(0,GL11.GL_DEPTH);
    static void pre(){
        if(invalidateDepth && (PipelineTrial.mode&8)!=0) GL43.glInvalidateFramebuffer(GL30.GL_FRAMEBUFFER,depth);
        if(!measure)return;
        GL33.glQueryCounter(timer[ring+1],GL33.GL_TIMESTAMP);
        if(PipelineTrial.frame%32==0 && PipelineTrial.frame>16){
            int i=0;
            for(;i<5;i++)if(GL15.glGetQueryObjecti(timer[(ring+46-3*i)%48],GL15.GL_QUERY_RESULT_AVAILABLE)!=0)break;
            queue[i]++;
        }
        ring=(ring+3)%48;
    }
    static void report() {
        System.out.println("event=gore_gl_diag prep="+prep/(1000*samples)+" sync="+wait/(1000*samples)+" queue="+java.util.Arrays.toString(queue)+" chests="+chests+" hidden="+hidden);
        prep=wait=samples=chests=hidden=0; java.util.Arrays.fill(queue,0);
    }
    public static boolean step(int primitive,long counts,int type,long offsets,int size,long bases) {
        if(!measure)return false;
        if(PipelineTrial.frame==7210 && listCount>0){
            int x=0,y=0,v=0,k=0;
            for(int i=0;i<listCount;i++) {
                int n=GL15.glGetQueryObjecti(queries[i],GL15.GL_QUERY_RESULT);
                GL15.glDeleteQueries(queries[i]);
                x+=sizes[i]; if(n==0){k++;y+=sizes[i];}v+=n;
            }
            System.out.println("event=gore_gl_coverage total="+x+" commands="+listCount+" invisible="+y+" empty="+k+" visibleSamples="+v);
            listCount=0;
        }
        if(PipelineTrial.frame!=7200||listCount+size>=4096)return false;
        try {
            int old=listCount;
            for(int i=0;i<size;i++){
                int n=(int)PipelineTrial.getInt.invokeExact(counts+i*4L);
                int base=(int)PipelineTrial.getInt.invokeExact(bases+i*4L);
                long offset=(long)PipelineTrial.getAddress.invokeExact(offsets+i*8L);
                sizes[listCount]=n;
                queries[listCount]=GL15.glGenQueries();
                GL15.glBeginQuery(GL15.GL_SAMPLES_PASSED,queries[listCount++]);
                GL32.glDrawElementsBaseVertex(primitive,n,type,offset,base);
                GL15.glEndQuery(GL15.GL_SAMPLES_PASSED);
            }
            return true;
        }catch(Throwable t){throw new RuntimeException(t);}
    }
}
