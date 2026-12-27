package gg.gore.client.performance;

import java.lang.ref.WeakReference;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import com.google.common.collect.ImmutableList;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.VertexFormat;
import net.minecraft.client.resource.model.BakedQuad;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Direction;

/** Render-owner bounded CPU cache for one ordered ItemRenderer.renderQuads call. */
public final class RetainedItemRun {
    private static final int SLOTS=256, MIN_QUADS=6, MAX_QUADS=64, WORDS=28, STRIDE=7;
    private static final Class<?> GUAVA_SINGLE=ImmutableList.of(0).getClass();
    private static final Class<?> GUAVA_REGULAR=ImmutableList.of(0,1).getClass();
    private final Entry[] entries=new Entry[SLOTS];
    private long hits, misses, fallback;

    public long hits(){return hits;}
    public long misses(){return misses;}
    public long fallback(){return fallback;}
    public void clear(){Arrays.fill(entries,null);}
    public int retainedPayloadBytes(){
        int bytes=0;
        for(Entry e:entries)if(e!=null)bytes+=e.packed.length*Integer.BYTES;
        return bytes;
    }

    /**
     * Owner supplies current BufferBuilder accessor state. Only call synchronously from
     * the original renderQuads invocation, after model/list selection. No mutation on false.
     */
    public boolean append(BufferBuilder buffer, List<BakedQuad> quads, int color, ItemStack stack,
                          boolean building, boolean uncolored, int elementIndex, IntBuffer ints) {
        if(ByteOrder.nativeOrder()!=ByteOrder.LITTLE_ENDIAN || buffer.getClass()!=BufferBuilder.class
                || !building || uncolored || elementIndex!=0 || ints==null || !compatible(buffer)
                || !supported(quads))return reject();
        int count=quads.size();
        if(count<MIN_QUADS || count>MAX_QUADS)return reject();
        int words=count*WORDS;
        // The original bulk calls advance the integer view; one combined append leaves
        // the same final position. Do not replace or grow the original backing storage.
        long base=(long)buffer.getVertexCount()*STRIDE;
        if(buffer.getVertexCount()<0 || base+words>ints.limit() || ints.remaining()<words)return reject();
        int index=System.identityHashCode(quads)&(SLOTS-1);
        Entry e=entries[index];
        int packedColor=abgr(color);
        boolean resolveTint=color==-1 && stack!=null;
        if(e!=null && e.key.get()==quads && e.packed.length==words && e.color==packedColor
                && matches(e.packed,quads,resolveTint)) {
            hits++;
            buffer.vertices(e.packed);
            return true;
        }
        // Only the completely validated list is published. On rejection, vanilla still
        // owns the entire list, including any dynamic tint calls and exceptional behavior.
        for(int q=0;q<count;q++)if(!supported(quads.get(q),resolveTint))return reject();
        int[] packed=new int[words];
        for(int q=0;q<count;q++) {
            BakedQuad quad=quads.get(q);
            int[] data=quad.getVertices();
            int normal=normal(quad.getFace());
            for(int v=0;v<WORDS;v+=STRIDE) {
                int p=q*WORDS+v;
                packed[p]=data[v]; packed[p+1]=data[v+1]; packed[p+2]=data[v+2];
                packed[p+3]=packedColor; packed[p+4]=data[v+4]; packed[p+5]=data[v+5]; packed[p+6]=normal;
            }
        }
        misses++;
        entries[index]=new Entry(quads,packed,packedColor);
        buffer.vertices(packed);
        return true;
    }
    private boolean reject(){fallback++;return false;}
    private static boolean supported(List<BakedQuad> q) {
        if(q==null)return false;
        Class<?> kind=q.getClass();
        return kind==ArrayList.class || kind==GUAVA_SINGLE || kind==GUAVA_REGULAR;
    }
    private static boolean supported(BakedQuad q,boolean resolveTint) {
        return q!=null && q.getClass()==BakedQuad.class && (!resolveTint || !q.hasTint())
                && q.getVertices()!=null && q.getVertices().length==WORDS && q.getFace()!=null;
    }
    private static boolean matches(int[] packed,List<BakedQuad> quads,boolean resolveTint) {
        for(int q=0;q<quads.size();q++){
            BakedQuad quad=quads.get(q);
            if(!supported(quad,resolveTint))return false;
            int[] data=quad.getVertices();int normal=normal(quad.getFace());
            for(int v=0;v<WORDS;v+=STRIDE){
                int p=q*WORDS+v;
                // Source color and packed normal are intentionally ignored: mapped
                // renderQuad overwrites BOTH words, including the high padding byte.
                if(packed[p]!=data[v] || packed[p+1]!=data[v+1] || packed[p+2]!=data[v+2]
                        || packed[p+4]!=data[v+4] || packed[p+5]!=data[v+5] || packed[p+6]!=normal)return false;
            }
        }
        return true;
    }
    private static boolean compatible(BufferBuilder buffer){
        VertexFormat f=buffer.getFormat();
        return f==DefaultVertexFormat.BLOCK_NORMALS && f.getIntSize()==STRIDE && f.getElementCount()==5
                && f.getElement(0)==DefaultVertexFormat.POSITION_ELEMENT && f.getElement(1)==DefaultVertexFormat.COLOR_ELEMENT
                && f.getElement(2)==DefaultVertexFormat.UV0_ELEMENT && f.getElement(3)==DefaultVertexFormat.NORMAL_ELEMENT
                && f.getElement(4)==DefaultVertexFormat.PADDING_ELEMENT && buffer.getDrawMode()==7;
    }
    private static int abgr(int color){return (color&0xff00ff00)|(color&255)<<16|(color>>>16&255);}
    private static int normal(Direction face){
        return (face.getOffsetX()*127&255)|(face.getOffsetY()*127&255)<<8|(face.getOffsetZ()*127&255)<<16;
    }
    private static final class Entry{
        final WeakReference<List<BakedQuad>> key;
        final int[] packed;
        final int color;
        Entry(List<BakedQuad> key,int[] packed,int color){this.key=new WeakReference<>(key);this.packed=packed;this.color=color;}
    }
}
