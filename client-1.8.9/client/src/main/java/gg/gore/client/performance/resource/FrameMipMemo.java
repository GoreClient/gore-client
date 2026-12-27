package gg.gore.client.performance.resource;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Iterator;
import java.util.Map;

/** Owner-local memo of generated mip levels. Existing source levels retain their vanilla aliases. */
public final class FrameMipMemo {
    public interface Kernel { int[][] generate(int level, int width, int[][] input); }
    private final Thread owner=Thread.currentThread();
    private final Kernel kernel;
    private final long cap;
    private final int entryCap;
    private final LinkedHashMap<Key,Entry> entries=new LinkedHashMap<>(16,0.75f,true);
    public long hits,misses,bypasses,bytes,evictions;
    public FrameMipMemo(Kernel kernel,long cap,int entryCap){
        if(cap<0||entryCap<0)throw new IllegalArgumentException();this.kernel=kernel;this.cap=cap;this.entryCap=entryCap;
    }
    private static final class Key {
        final int level,width,hash;final int[][] input;
        Key(int level,int width,int[][] input){this.level=level;this.width=width;this.input=input;hash=31*(31*level+width)+Arrays.deepHashCode(input);}
        public int hashCode(){return hash;}
        public boolean equals(Object other){if(!(other instanceof Key))return false;Key k=(Key)other;return level==k.level&&width==k.width&&Arrays.deepEquals(input,k.input);}
    }
    private static final class Entry {
        final int[][] generated;final long bytes;
        Entry(int[][] generated,long bytes){this.generated=generated;this.bytes=bytes;}
    }
    private static int[][] copy(int[][] input){int[][] out=input.clone();for(int i=0;i<out.length;i++)if(out[i]!=null)out[i]=out[i].clone();return out;}
    private long eligibleWeight(int level,int width,int[][] input){
        // Only bounded square power-of-two sprite frames. Preserve all other paths, including failures.
        if(level<1||level>8||width<16||width>512||(width&(width-1))!=0||(width>>level)==0||input==null||input.length<=level||input.length>9||input[0]==null)return -1;
        boolean generated=false;long weight=0;
        for(int i=0;i<input.length;i++){
            int w=width>>i;
            if(input[i]!=null){if(w==0||input[i].length!=w*w)return -1;weight+=4L*input[i].length;}
            else if(i<=level){generated=true;weight+=4L*w*w;}
        }
        // Include conservative structural overhead per entry; not a JVM heap bound.
        weight+=256L+32L*input.length;
        return generated&&weight<=cap&&entryCap>0?weight:-1;
    }
    public int[][] generate(int level,int width,int[][] input){
        if(Thread.currentThread()!=owner)throw new IllegalStateException("mipmap cache owner required");
        long weight=eligibleWeight(level,width,input);
        if(weight<0){bypasses++;return kernel.generate(level,width,input);}
        Key probe=new Key(level,width,input);Entry found=entries.get(probe);
        if(found!=null){
            hits++;int[][] result=new int[level+1][];
            for(int i=0;i<=level;i++)result[i]=input[i]!=null?input[i]:found.generated[i].clone();
            return result;
        }
        misses++;int[][] result=kernel.generate(level,width,input);
        // No failed computation is inserted. Cache only missing levels; don't retain owner arrays.
        if(result.length!=level+1)return result;
        int[][] generated=new int[level+1][];
        for(int i=0;i<=level;i++){
            if(input[i]!=null){if(result[i]!=input[i])return result;}
            else {int w=width>>i;if(result[i]==null||result[i].length!=w*w)return result;generated[i]=result[i];}
        }
        while(!entries.isEmpty()&&(entries.size()>=entryCap||bytes>cap-weight)){
            Iterator<Map.Entry<Key,Entry>> it=entries.entrySet().iterator();Map.Entry<Key,Entry> old=it.next();bytes-=old.getValue().bytes;it.remove();evictions++;
        }
        Key owned=new Key(level,width,copy(input));entries.put(owned,new Entry(copy(generated),weight));bytes+=weight;
        return result;
    }
    public int size(){return entries.size();}
    public void clear(){if(Thread.currentThread()!=owner)throw new IllegalStateException("mipmap cache owner required");entries.clear();bytes=0;}
}
