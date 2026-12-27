package dev.goreclient.port1710.hud;

/** Exact geometry of the stock LWJGL2 basic glyph. One bounded line, including
 * shadow. Emit with TR / TL / BL / BR order: same winding and final texture coord. */
final class GlyphPlan {
    private static final int LIMIT=128;
    interface Draw {
        void color(float r,float g,float b,float a);
        void vertex(float x,float y,float u,float v);
    }
    private final int[] ids=new int[LIMIT*2],advances=new int[LIMIT*2];
    private final float[] data=new float[LIMIT*2*6];
    private int count;
    static boolean supported(String line) {
        if(line==null || line.length()<2 || line.length()>LIMIT)return false;
        for(int i=0;i<line.length();i++) {
            char c=line.charAt(i);
            if(c<' '||c>'~')return false;
        }
        return true;
    }
    static boolean ruled(String line) {
        for(int i=line.indexOf('\u00a7');i>=0&&i+1<line.length();i=line.indexOf('\u00a7',i+1)) {
            char code=line.charAt(i+1);
            if(code=='m'||code=='n'||code=='M'||code=='N')return true;
        }
        return false;
    }
    void clear(){count=0;}
    boolean empty(){return count==0;}
    boolean full(){return count==ids.length;}
    void add(int id,int advance,float x,float y,float r,float g,float b,float a){
        ids[count]=id;
        advances[count]=advance;
        int o=count++*6;
        data[o]=x;data[o+1]=y;data[o+2]=r;data[o+3]=g;data[o+4]=b;data[o+5]=a;
    }
    void render(Draw target) {
        for(int i=0;i<count;i++){
            int o=i*6,id=ids[i];
            float x=data[o],y=data[o+1],w=advances[i]-.01f;
            float u=id%16*8,v=id/16*8;
            float left=u/128f,top=v/128f,right=(u+w-1f)/128f,bottom=(v+7.99f)/128f;
            if(i==0 || data[o+2]!=data[o-4] || data[o+3]!=data[o-3]
                    || data[o+4]!=data[o-2] || data[o+5]!=data[o-1]) {
                target.color(data[o+2],data[o+3],data[o+4],data[o+5]);
            }
            target.vertex(x+w-1f,y,right,top);
            target.vertex(x,y,left,top);
            target.vertex(x,y+7.99f,left,bottom);
            target.vertex(x+w-1f,y+7.99f,right,bottom);
        }
    }
}
