package gg.gore.client.performance.cloud;

import gg.gore.client.mixin.ParticleBufferAccess;
import java.nio.*;
import net.minecraft.client.render.vertex.*;
import net.minecraft.client.render.world.WorldRenderer;

/**
 * The first 64 draws are original. Capture only their built vertex words.
 * The second 64 use the original begin, color mask, upload, draw and teardown.
 * A new or nested call retires the old token, including when it is rejected.
 */
public final class FancyTileReplay {
    private static final int WORDS=7, MAX=5632*WORDS;
    private static final ThreadLocal<FancyTileReplay> LOCAL=ThreadLocal.withInitial(FancyTileReplay::new);
    private final int[] words=new int[MAX];
    private int captured, consumed, written, cursor, height;
    private long serial, ox, oy, oz;
    private boolean valid;
    private FancyTileReplay() {}

    public static long open(WorldRenderer owner) {
        FancyTileReplay s=LOCAL.get();
        s.valid=false;
        if (!CloudReplayGate.active() || owner==null || owner.getClass()!=WorldRenderer.class) return 0L;
        if (++s.serial==0) ++s.serial;
        s.captured=s.consumed=s.written=s.cursor=0;
        s.valid=true;
        return s.serial;
    }
    private static int index(int x, int z) {
        return x< -3 || x>4 || z< -3 || z>4 ? -1 : (x+3)*8+z+3;
    }
    static int count(int x, int z, float h) {
        return 4 * ((h > -5f ? 1 : 0) + (h <= 5f ? 1 : 0)
                + 8 * ((x > -1 ? 1 : 0) + (x <= 1 ? 1 : 0)
                     + (z > -1 ? 1 : 0) + (z <= 1 ? 1 : 0)));
    }
    private IntBuffer checked(Tesselator t, BufferBuilder b, int vertices, float h, boolean replay) {
        if (b==null || t==null || t.getClass()!=Tesselator.class || t!=Tesselator.getInstance()
                || b.getClass()!=BufferBuilder.class || t.getBuffer()!=b || !(b instanceof ParticleBufferAccess)
                || !Float.isFinite(h) || b.getDrawMode()!=7 || b.getVertexCount()!=(replay?0:vertices)) return null;
        ParticleBufferAccess a=(ParticleBufferAccess)b;
        if (!a.gore$p05Building() || a.gore$p05Uncolored() || a.gore$p05ElementIndex()!=0) return null;
        VertexFormat f=b.getFormat();
        if (f!=DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL || f.getIntSize()!=WORDS || f.getElementCount()!=5
                || f.getElement(0)!=DefaultVertexFormat.POSITION_ELEMENT || f.getElement(1)!=DefaultVertexFormat.UV0_ELEMENT
                || f.getElement(2)!=DefaultVertexFormat.COLOR_ELEMENT || f.getElement(3)!=DefaultVertexFormat.NORMAL_ELEMENT
                || f.getElement(4)!=DefaultVertexFormat.PADDING_ELEMENT || f.getOffset(0)!=0 || f.getOffset(1)!=12
                || f.getOffset(2)!=20 || f.getOffset(3)!=24 || f.getOffset(4)!=27) return null;
        IntBuffer ints=a.gore$p05Ints();
        ByteBuffer bytes=b.getBuffer();
        if (ints==null || bytes==null || !ints.isDirect() || ints.isReadOnly() || !bytes.isDirect() || bytes.isReadOnly()
                || bytes.order()!=ByteOrder.LITTLE_ENDIAN || ints.order()!=ByteOrder.LITTLE_ENDIAN
                || bytes.limit()!=bytes.capacity() || ints.limit()!=ints.capacity() || ints.capacity()!=bytes.capacity()/4
                || ints.remaining() < vertices*WORDS+WORDS) return null;
        long x=Double.doubleToRawLongBits(a.gore$p05OffsetX()), y=Double.doubleToRawLongBits(a.gore$p05OffsetY()),
                z=Double.doubleToRawLongBits(a.gore$p05OffsetZ());
        int rawHeight=Float.floatToRawIntBits(h);
        if (captured==0) { ox=x; oy=y; oz=z; height=rawHeight; }
        return x==ox && y==oy && z==oz && rawHeight==height ? ints : null;
    }
    public static void capture(long token, Tesselator t, BufferBuilder b, int layer, int x, int z, float h) {
        if (token==0 || layer!=0) return;
        FancyTileReplay s=LOCAL.get();
        if (!s.valid || token!=s.serial) return;
        int vertices=count(x,z,h), n=vertices*WORDS;
        IntBuffer ints=s.checked(t,b,vertices,h,false);
        if (ints==null || index(x,z)!=s.captured || s.written+n>MAX) { s.valid=false; return; }
        for (int i=0;i<n;i++) s.words[s.written+i]=ints.get(i);
        s.written+=n;
        ++s.captured;
    }
    public static boolean replay(long token, Tesselator t, BufferBuilder b, int layer, int x, int z, float h) {
        if (token==0 || layer!=1) return false;
        FancyTileReplay s=LOCAL.get();
        if (!s.valid || token!=s.serial) return false;
        int vertices=count(x,z,h), n=vertices*WORDS;
        IntBuffer ints=s.checked(t,b,vertices,h,true);
        if (ints==null || s.captured!=64 || index(x,z)!=s.consumed || s.cursor+n>s.written) {
            s.valid=false;
            return false;
        }
        // No mutation until every check passed. Original normal writes leave byte
        // 27 untouched. Preserve that byte from the live buffer, not the cache.
        // Absolute stores retain both views' position, limit and mark. The pinned
        // nextVertex only increments count and checks room (already guaranteed).
        for (int i=0;i<n;i+=WORDS) {
            for (int j=0;j<6;j++) ints.put(i+j,s.words[s.cursor+i+j]);
            ints.put(i+6,(ints.get(i+6)&0xff000000)|(s.words[s.cursor+i+6]&0x00ffffff));
            b.nextVertex();
        }
        s.cursor+=n;
        if (++s.consumed==64) s.valid=false;
        return true;
    }
}
