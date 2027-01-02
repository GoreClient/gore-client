package gg.gore.sky;

import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** One owner per render context. No world or pack instances retained across callbacks. */
final class SkyPack {
    interface Resources { InputStream open(String path) throws IOException; }
    interface Upload { int put(BufferedImage image); void free(int id); }
    static final class Entry {
        final SkyLayer layer;
        final int id,width,height;
        /** Something is drawn below the horizon, so the game's own floor stays away. */
        final boolean floor;
        Entry(SkyLayer layer,int id,int w,int h,boolean floor) {this.layer=layer;this.id=id;width=w;height=h;this.floor=floor;}
    }
    private static final String[] ROOTS={"optifine","mcpatcher"};
    private static final int MAX_PIXELS = 32 * 1024 * 1024;
    private static final int MAX_BYTES = 32 * 1024 * 1024;
    private final Map<String,Entry> loaded = new HashMap<>();
    private int left;
    final Entry[] layers = new Entry[16];
    int count;

    void reload(Resources resources, Upload gpu, boolean enabled) {
        count=0;
        Arrays.fill(layers,null);
        for (Entry e : loaded.values()) if(e!=null) gpu.free(e.id);
        loaded.clear();
        left=MAX_PIXELS;
        if (!enabled) return;
        for (String root:ROOTS) {
            for(int i=0; i<=16 && count<layers.length; i++) {
                String name=root+"/sky/world0/sky"+i+".properties";
                byte[] raw;
                try(InputStream input=resources.open(name)) {
                    raw=read(input,16384);
                } catch (IOException|RuntimeException absent) {
                    if (i>=1) break;
                    continue;
                }
                try {
                    Properties p=new Properties();
                    int off=raw.length>=3 && raw[0]==(byte)239 && raw[1]==(byte)187 && raw[2]==(byte)191 ? 3 : 0;
                    p.load(new ByteArrayInputStream(raw,off,raw.length-off));
                    SkyLayer layer=new SkyLayer(root,i,p);
                    Entry shared=loaded.get(layer.source);
                    if(shared!=null) {
                        layers[count++]=new Entry(layer,shared.id,shared.width,shared.height,shared.floor);
                    } else if(!loaded.containsKey(layer.source)) {
                        loaded.put(layer.source,null);
                        BufferedImage image;
                        try(InputStream png=resources.open(layer.source)) { image=decode(read(png,MAX_BYTES)); }
                        try {
                            boolean floor=SkyFloor.ready(image);
                            int id=gpu.put(image);
                            if(id>0) {
                                Entry e=new Entry(layer,id,image.getWidth(),image.getHeight(),floor);
                                loaded.put(layer.source,e);
                                layers[count++]=e;
                            }
                        } finally { image.flush(); }
                    }
                } catch (IOException|RuntimeException invalid) {
                    // Ignore just this layer. A malformed pack must never defeat vanilla sky rendering.
                }
            }
            if(count>0) return; // Dual-format packs must not be drawn twice.
        }
    }

    private static byte[] read(InputStream stream,int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(4096);
        byte[] chunk=new byte[8192];
        for(;;) {
            int n=stream.read(chunk,0,Math.min(chunk.length,limit-out.size()+1));
            if(n<0) return out.toByteArray();
            if(n==0 || n>limit-out.size()) throw new IOException();
            out.write(chunk,0,n);
        }
    }

    private static int number(byte[] b,int off) {
        return (b[off]<<24)|((b[off+1]&255)<<16)|((b[off+2]&255)<<8)|(b[off+3]&255);
    }

    private BufferedImage decode(byte[] b) throws IOException {
        if(b.length<45 || number(b,0)!=0x89504e47 || number(b,4)!=0x0d0a1a0a ||
                number(b,8)!=13 || number(b,12)!=0x49484452) throw new IOException();
        int w=number(b,16), h=number(b,20);
        if(w<3 || h<2 || w>8192 || h>8192 || w*2!=h*3 || (w/2)*(h/2)>left || (b[24]&255)>8) throw new IOException();
        // A pack with several huge skies gets the last ones at half size instead of not at all.
        boolean half=w*h>left;
        left-=half ? (w/2)*(h/2) : w*h;
        // Verify chunk sizes/CRC, then retain only pixel data and palette/transparency.
        // Compressed metadata is not needed and must not be inflated.
        int pos=8,dest=8;
        boolean done=false;
        CRC32 crc=new CRC32();
        for(int chunks=0; chunks<8192 && pos<=b.length-12; chunks++) {
            int n=number(b,pos), type=number(b,pos+4);
            if(n<0 || n>b.length-pos-12) throw new IOException();
            crc.reset(); crc.update(b,pos+4,n+4);
            if((int)crc.getValue()!=number(b,pos+8+n)) throw new IOException();
            if((type==0x49484452 && pos!=8) || (type==0x504c5445 && n>768) ||
                (type==0x74524e53 && n>256)) throw new IOException();
            if(type==0x49484452 || type==0x504c5445 || type==0x74524e53 || type==0x49444154 || type==0x49454e44) {
                System.arraycopy(b,pos,b,dest,n+12);
                dest+=n+12;
            } else if((b[pos+4]&32)==0) throw new IOException();
            pos+=n+12;
            if(type==0x49454e44) {done=n==0;break;}
        }
        if(!done) throw new IOException();
        MemoryCacheImageInputStream stream=new MemoryCacheImageInputStream(new ByteArrayInputStream(b,0,dest));
        try {
            BufferedImage image=ImageIO.read(stream);
            if(image==null || image.getWidth()!=w || image.getHeight()!=h) throw new IOException();
            if(half || image.getColorModel() instanceof java.awt.image.IndexColorModel) {
                BufferedImage plain=SkyFloor.scaled(image,half ? w/2 : w,half ? h/2 : h);
                image.flush();
                return plain;
            }
            return image;
        } finally { try {stream.close();} catch(IOException alreadyClosed) { /* ImageIO closes on success */ } }
    }
}
