package gg.gore.client.performance.p05.weather;

import gg.gore.client.mixin.ParticleBufferAccess;
import gg.gore.client.weathergeometry.mixin.WeatherGeometryBufferAccess;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.vertex.*;
import java.nio.*;

/** Returns false before modifying any state; true only after exactly four vertices are committed. */
public final strictfp class WeatherGeometryRuntime {
    // Never run archive verification here. Fail closed if initialized before
    // admission; the plugin only weaves on a published successful decision.
    private static final boolean ADMITTED=WeatherGeometryGuard.requested()&&WeatherGeometryGuard.allowed();
    private static final ThreadLocal<int[]> SCRATCH=ThreadLocal.withInitial(()->new int[28]);
    public static boolean tryEmit(GameRenderer owner,BufferBuilder b,boolean snow,int x,int z,int lo,int hi,
            double dx,double dz,double phase,double su,double sv,float alpha,int lightHigh,int lightLow){
        if(!ADMITTED||!Double.isFinite(dx)||!Double.isFinite(dz)||!Double.isFinite(phase)
                ||!Double.isFinite(su)||!Double.isFinite(sv)||!Float.isFinite(alpha)
                ||owner==null||owner.getClass()!=GameRenderer.class
                ||b==null||b.getClass()!=BufferBuilder.class||!(b instanceof ParticleBufferAccess)||!(b instanceof WeatherGeometryBufferAccess))return false;
        ParticleBufferAccess a=(ParticleBufferAccess)b;
        VertexFormat f=b.getFormat();
        if(!a.gore$p05Building()||a.gore$p05Uncolored()||a.gore$p05ElementIndex()!=0||b.getDrawMode()!=7
                ||f!=DefaultVertexFormat.PARTICLE||f.getClass()!=VertexFormat.class||f.getIntSize()!=7||f.getVertexSize()!=28||f.getElementCount()!=4
                ||f.getElement(0)!=DefaultVertexFormat.POSITION_ELEMENT||f.getElement(1)!=DefaultVertexFormat.UV0_ELEMENT
                ||f.getElement(2)!=DefaultVertexFormat.COLOR_ELEMENT||f.getElement(3)!=DefaultVertexFormat.UV1_ELEMENT
                ||f.getOffset(0)!=0||f.getOffset(1)!=12||f.getOffset(2)!=20||f.getOffset(3)!=24
                ||((WeatherGeometryBufferAccess)b).gore$weatherCurrentElement()!=DefaultVertexFormat.POSITION_ELEMENT)return false;
        IntBuffer ints=a.gore$p05Ints();
        ByteBuffer bytes=b.getBuffer();
        int count=b.getVertexCount();
        if(ints==null||bytes==null||!ints.isDirect()||ints.isReadOnly()||!bytes.isDirect()||bytes.isReadOnly()
                ||ints.order()!=ByteOrder.LITTLE_ENDIAN||bytes.order()!=ByteOrder.LITTLE_ENDIAN
                ||count<0||(count&3)!=0||((long)count+5)*7>ints.limit()||((long)count+5)*28>bytes.limit()
                ||ints.remaining()<28||ints.position()>(long)count*7)return false;
        double ox=a.gore$p05OffsetX(),oy=a.gore$p05OffsetY(),oz=a.gore$p05OffsetZ();
        if(!Double.isFinite(ox)||!Double.isFinite(oy)||!Double.isFinite(oz))return false;
        int[] words=SCRATCH.get();
        int x0=bits(((double)x-dx+0.5d)+ox),x1=bits(((double)x+dx+0.5d)+ox);
        int z0=bits(((double)z-dz+0.5d)+oz),z1=bits(((double)z+dz+0.5d)+oz);
        int y0=bits((double)lo+oy),y1=bits((double)hi+oy);
        double v0=(double)lo*0.25d+phase,v1=(double)hi*0.25d+phase;
        int u0=bits(snow?0d+su:0d),u1=bits(snow?1d+su:1d);
        int low=bits(snow?v0+sv:v0),high=bits(snow?v1+sv:v1);
        int rgba=0x00ffffff|(((int)(alpha*255f)&255)<<24);
        int light=((lightHigh&65535)<<16)|(lightLow&65535);
        put(words,0,x0,y0,z0,u0,low,rgba,light);put(words,7,x1,y0,z1,u1,low,rgba,light);
        put(words,14,x1,y1,z1,u1,high,rgba,light);put(words,21,x0,y1,z0,u0,high,rgba,light);
        int position=ints.position();
        b.vertices(words);
        ints.position(position);
        return true;
    }
    private static int bits(double v){return Float.floatToRawIntBits((float)v);}
    private static void put(int[] w,int i,int x,int y,int z,int u,int v,int rgba,int light){
        w[i]=x;w[i+1]=y;w[i+2]=z;w[i+3]=u;w[i+4]=v;w[i+5]=rgba;w[i+6]=light;
    }
}
