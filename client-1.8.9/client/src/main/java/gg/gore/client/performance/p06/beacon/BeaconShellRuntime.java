package gg.gore.client.performance.p06.beacon;

import java.nio.*;
import gg.gore.client.mixin.ParticleBufferAccess;
import net.minecraft.client.render.vertex.*;

/** The shell is resource-independent: only ordered corner indices and scratch words persist. */
public final strictfp class BeaconShellRuntime {
    private static final int[] CORNERS={0,1,3,2,1,3,2,0};
    private static volatile Owner owner;
    private BeaconShellRuntime(){}
    private static final class Owner {
        final Thread thread=Thread.currentThread();
        final int[] words=new int[96];
        long emitted;
    }
    private static synchronized Owner firstOwner(){
        if(owner==null)owner=new Owner();
        return owner;
    }
    public static long emitted(){Owner o=owner;return o==null?0:o.emitted;}
    public static boolean tryEmit(BufferBuilder b,double x,double y,double z,int low,int high,
            double bottom,double top,float r,float g,float blue){
        if(!BeaconShellGuard.allowed()||b==null||b.getClass()!=BufferBuilder.class
                ||!(b instanceof ParticleBufferAccess))return false;
        Owner o=owner;
        if(o!=null&&Thread.currentThread()!=o.thread)return false;
        VertexFormat f=DefaultVertexFormat.POSITION_TEX_COLOR;
        if(f==null||f.getClass()!=VertexFormat.class||f.getIntSize()!=6||f.getVertexSize()!=24||f.getElementCount()!=3
                ||f.getElement(0)!=DefaultVertexFormat.POSITION_ELEMENT
                ||f.getElement(1)!=DefaultVertexFormat.UV0_ELEMENT
                ||f.getElement(2)!=DefaultVertexFormat.COLOR_ELEMENT
                ||f.getOffset(0)!=0||f.getOffset(1)!=12||f.getOffset(2)!=20)return false;
        ParticleBufferAccess a=(ParticleBufferAccess)b;
        IntBuffer ints=a.gore$p05Ints();
        ByteBuffer bytes=b.getBuffer();
        // Ensure bulk append cannot replace the underlying view and that
        // restoring the old int position is valid.
        if(a.gore$p05Building()||ints==null||bytes==null||!ints.isDirect()||ints.isReadOnly()
                ||!bytes.isDirect()||bytes.isReadOnly()||ints.order()!=ByteOrder.LITTLE_ENDIAN
                ||bytes.order()!=ByteOrder.LITTLE_ENDIAN||ints.remaining()<102||bytes.capacity()<408)return false;
        double ox=a.gore$p05OffsetX(),oy=a.gore$p05OffsetY(),oz=a.gore$p05OffsetZ();
        if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z)
                ||!Double.isFinite(ox)||!Double.isFinite(oy)||!Double.isFinite(oz)
                ||!Double.isFinite(bottom)||!Double.isFinite(top)
                ||!Float.isFinite(r)||!Float.isFinite(g)||!Float.isFinite(blue))return false;
        if(o==null)o=firstOwner();
        if(Thread.currentThread()!=o.thread)return false;
        int[] words=o.words;
        // Preserve the two original double additions before casting, including
        // cancellation at large camera coordinates and nonzero buffer offsets.
        int x0=bits((x+0.2d)+ox),x1=bits((x+0.8d)+ox);
        int z0=bits((z+0.2d)+oz),z1=bits((z+0.8d)+oz);
        int y0=bits((y+(double)low)+oy),y1=bits((y+(double)high)+oy);
        int v0=bits(bottom),v1=bits(top);
        int color=((int)(r*255f)&255)|(((int)(g*255f)&255)<<8)|(((int)(blue*255f)&255)<<16)|(31<<24);
        for(int face=0;face<4;face++){
            int c=CORNERS[face*2],n=CORNERS[face*2+1];
            int cx=(c&1)==0?x0:x1,cz=(c&2)==0?z0:z1;
            int nx=(n&1)==0?x0:x1,nz=(n&2)==0?z0:z1;
            int i=face*24;
            put(words,i,cx,y1,cz,0x3f800000,v1,color);
            put(words,i+6,cx,y0,cz,0x3f800000,v0,color);
            put(words,i+12,nx,y0,nz,0,v0,color);
            put(words,i+18,nx,y1,nz,0,v1,color);
        }
        b.begin(7,f);
        int pos=ints.position();
        b.vertices(words);
        ints.position(pos);
        o.emitted++;
        return true;
    }
    private static int bits(double d){return Float.floatToRawIntBits((float)d);}
    private static void put(int[] w,int i,int x,int y,int z,int u,int v,int color){
        w[i]=x;w[i+1]=y;w[i+2]=z;w[i+3]=u;w[i+4]=v;w[i+5]=color;
    }
}
