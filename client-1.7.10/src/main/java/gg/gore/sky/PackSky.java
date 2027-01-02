package gg.gore.sky;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import static org.lwjgl.opengl.GL11.*;

/** Runs only at texture reload and at the existing pre-celestial sky pass. */
public final class PackSky {
    private static final SkyPack PACK=new SkyPack();
    private static final boolean ENABLED=!"false".equalsIgnoreCase(System.getProperty("gore.customSky","true"));

    private PackSky() {}

    public static void reload(final net.minecraft.client.resource.manager.ResourceManager manager) {
        PACK.reload(path -> manager.getResource(new net.minecraft.client.resource.Identifier("minecraft",path)).asStream(),new Textures(),ENABLED);
    }
    public static boolean active() {return PACK.count!=0 && dev.goreclient.port1710.studio.StudioConfig.Mod.CUSTOM_SKY.enabled;}
    private static boolean floor;
    /** Whether the sky that was just drawn goes on below the horizon. */
    public static boolean floor() {return floor;}

    public static boolean draw(net.minecraft.client.world.ClientWorld world,float delta,boolean customTime) {
        long now=world.getTimeOfDay(), day=Math.floorDiv(now,24000L);
        float angle=world.getTimeOfDay(delta), rain=world.getRain(delta), storm=world.getThunder(delta);
        double tick=customTime ? SkyLayer.displayedTick(angle) : Math.floorMod(now,24000L)+(double)delta;
        if(tick>=24000) {tick-=24000;day++;}
        boolean pushed=false;
        floor=false;
        try {
            for(int i=0;i<PACK.count;i++) {
                SkyPack.Entry e=PACK.layers[i];
                SkyLayer layer=e.layer;
                float alpha=layer.opacity(day,tick,rain,storm);
                if(!(alpha>0)) continue;
                if(!pushed) {
                    // Use only matching raw GL calls in this block; vanilla's state cache stays intact.
                    glPushAttrib(GL_TEXTURE_BIT|GL_ENABLE_BIT|GL_COLOR_BUFFER_BIT|GL_CURRENT_BIT);
                    pushed=true;
                    glEnable(GL_TEXTURE_2D);
                    glTexEnvi(GL_TEXTURE_ENV,GL_TEXTURE_ENV_MODE,GL_MODULATE);
                    glDisable(GL_CULL_FACE);
                }
                floor|=e.floor;
                glBindTexture(GL_TEXTURE_2D,e.id);
                blend(layer.blend,alpha);
                glPushMatrix();
                try {
                    if(layer.speed!=0) glRotatef(layer.degrees(day,tick,angle),layer.x,layer.y,layer.z);
                    cube(e.width,e.height);
                } finally { glPopMatrix(); }
            }
        } finally {if(pushed) glPopAttrib();}
        return pushed;
    }

    private static void blend(SkyLayer.Blend mode,float a) {
        if(mode==SkyLayer.Blend.REPLACE) {
            glEnable(GL_ALPHA_TEST); glDisable(GL_BLEND); glColor4f(1,1,1,1); return;
        }
        glDisable(GL_ALPHA_TEST); glEnable(GL_BLEND);
        if(mode==SkyLayer.Blend.ALPHA || mode==SkyLayer.Blend.ADD) glColor4f(1,1,1,a);
        else glColor4f(a,a,a,mode==SkyLayer.Blend.MULTIPLY?a:1);
        switch(mode) {
            case ADD: glBlendFunc(GL_SRC_ALPHA,GL_ONE); break;
            case ALPHA: glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA); break;
            case MULTIPLY: glBlendFunc(GL_DST_COLOR,GL_ONE_MINUS_SRC_ALPHA); break;
            case SCREEN: glBlendFunc(GL_ONE,GL_ONE_MINUS_SRC_COLOR); break;
            case BURN: glBlendFunc(GL_ZERO,GL_ONE_MINUS_SRC_COLOR); break;
            case DODGE: glBlendFunc(GL_ONE,GL_ONE); break;
            case SUBTRACT: glBlendFunc(GL_ONE_MINUS_DST_COLOR,GL_ZERO); break;
            case OVERLAY: glBlendFunc(GL_DST_COLOR,GL_SRC_COLOR); break;
            default: throw new AssertionError();
        }
    }

    // Each row is center, right and down. World +Z is south. Camera-centered, inward facing.
    private static final int[][] BASIS={
        { 0,-1, 0,   1,0, 0,   0, 0, 1},
        { 0, 1, 0,   1,0, 0,   0, 0,-1},
        { 0, 0, 1,  -1,0, 0,   0,-1, 0},
        {-1, 0, 0,   0,0,-1,   0,-1, 0},
        { 0, 0,-1,   1,0, 0,   0,-1, 0},
        { 1, 0, 0,   0,0, 1,   0,-1, 0}
    };

    private static void cube(int w,int h) {
        // Half texel inset prevents bilinear sampling from spilling into a neighboring tile.
        float dx=.5f/w,dy=.5f/h;
        glBegin(GL_QUADS);
        try {
            for(int f=0;f<6;f++) {
                int[] b=BASIS[f];
                for(int v=0;v<4;v++) {
                    int uSign=v<2?-1:1, vSign=(v==1 || v==2)?1:-1;
                    glTexCoord2f((f%3+(uSign+1)*.5f)/3-uSign*dx,(f/3+(vSign+1)*.5f)/2-vSign*dy);
                    // Keep all six faces inside the sky frustum at minimum view distance.
                    glVertex3f(16*(b[0]+uSign*b[3]+vSign*b[6]),16*(b[1]+uSign*b[4]+vSign*b[7]),
                               16*(b[2]+uSign*b[5]+vSign*b[8]));
                }
            }
        } finally {glEnd();}
    }

    private static final class Textures implements SkyPack.Upload {
        private static final int ROWS=32;
        private ByteBuffer pixels;
        private int[] argb;
        public void free(int id) {glDeleteTextures(id);}
        public int put(BufferedImage image) {
            int w=image.getWidth(),h=image.getHeight(),max=glGetInteger(GL_MAX_TEXTURE_SIZE);
            if(w>max || h>max) return 0;
            if(pixels==null || pixels.capacity()<w*ROWS*4) {
                pixels=ByteBuffer.allocateDirect(w*ROWS*4);
                argb=new int[w*ROWS];
            }
            int id=glGenTextures();
            if(id==0) return 0;
            boolean ok=false;
            glPushAttrib(GL_TEXTURE_BIT);
            glPushClientAttrib(GL_CLIENT_PIXEL_STORE_BIT);
            try {
                glPixelStorei(GL_UNPACK_ALIGNMENT,1);
                glPixelStorei(GL_UNPACK_ROW_LENGTH,0);
                glPixelStorei(GL_UNPACK_SKIP_ROWS,0);
                glPixelStorei(GL_UNPACK_SKIP_PIXELS,0);
                glBindTexture(GL_TEXTURE_2D,id);
                glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
                glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
                glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,w,h,0,GL_RGBA,GL_UNSIGNED_BYTE,(ByteBuffer)null);
                if(glGetTexLevelParameteri(GL_TEXTURE_2D,0,GL_TEXTURE_WIDTH)!=w) return 0;
                for(int y=0;y<h;y+=ROWS) {
                    int rows=Math.min(ROWS,h-y);
                    image.getRGB(0,y,w,rows,argb,0,w);
                    ((java.nio.Buffer)pixels).clear();
                    for(int i=0;i<w*rows;i++) {
                        int c=argb[i];
                        pixels.put((byte)(c>>>16)).put((byte)(c>>>8)).put((byte)c).put((byte)(c>>>24));
                    }
                    ((java.nio.Buffer)pixels).flip();
                    glTexSubImage2D(GL_TEXTURE_2D,0,0,y,w,rows,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
                }
                ok=true;
                return id;
            } finally {
                glPopClientAttrib(); glPopAttrib();
                if(!ok) glDeleteTextures(id);
            }
        }
    }
}
