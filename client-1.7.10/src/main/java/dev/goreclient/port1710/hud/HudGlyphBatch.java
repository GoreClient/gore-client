package dev.goreclient.port1710.hud;

import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.texture.TextureManager;
import net.minecraft.client.resource.Identifier;
import org.lwjgl.opengl.GL11;

/** Only active inside draw() for an ordinary ASCII line in our own HUD. */
public final class HudGlyphBatch {
    private static final GlyphPlan plan=new GlyphPlan();
    private static final GlyphPlan.Draw gl=new GlyphPlan.Draw(){
        public void color(float r,float g,float b,float a){GL11.glColor4f(r,g,b,a);}
        public void vertex(float x,float y,float u,float v){
            GL11.glTexCoord2f(u,v);GL11.glVertex3f(x,y,0);
        }
    };
    private static TextRenderer active;
    private static TextureManager manager;
    private static Identifier font;
    private static boolean drawing;
    private static final boolean DISABLED=Boolean.getBoolean("gore1710.disableHudBatch");
    private static final boolean LAYERS=!Boolean.getBoolean("gore1710.disableTextLayers");
    private static TextRenderer layer;
    private static float layerRed,layerGreen,layerBlue,layerAlpha;
    private HudGlyphBatch(){}

    /**
     * One pass of any line of text, colour codes included, as one draw instead of one per letter.
     * Lines with strike-through or underline stay vanilla: those draw with their own buffer in the middle of the line.
     */
    public static boolean beginLayer(TextRenderer text,String line,float r,float g,float b,float a){
        if(!LAYERS||DISABLED||drawing||layer!=null||line.length()<2||text.getClass()!=TextRenderer.class||text.getUnicode()
                ||GlyphPlan.ruled(line)||!dev.goreclient.port1710.performance.RenderOptions.Feature.HUD.enabled())return false;
        layer=text;
        layerColor(r,g,b,a);
        return true;
    }
    public static boolean isLayer(TextRenderer text){return layer==text;}
    /** The text renderer sends a colour code straight to GL and keeps no copy, so remember it here. */
    public static void layerColor(float r,float g,float b,float a){layerRed=r;layerGreen=g;layerBlue=b;layerAlpha=a;}
    public static void layerGlyph(TextureManager textures,Identifier atlas,int id,int advance,float x,float y){
        queue(textures,atlas,id,advance,x,y,layerRed,layerGreen,layerBlue,layerAlpha);
    }
    /** Draws what is waiting and hands the current colour to GL, for a letter that vanilla draws itself. */
    public static void breakLayer(){
        flush();
        GL11.glColor4f(layerRed,layerGreen,layerBlue,layerAlpha);
    }
    public static void endLayer(){
        try{breakLayer();}finally{layer=null;manager=null;font=null;plan.clear();}
    }

    static void draw(TextRenderer text,String line,int x,int y,int color,boolean shadow){
        if(dev.goreclient.port1710.performance.TextLines.ON||drawing||text.getClass()!=TextRenderer.class||text.getUnicode()||text.isBidirectional()
                ||!GlyphPlan.supported(line)||DISABLED
                ||!dev.goreclient.port1710.performance.RenderOptions.Feature.HUD.enabled()){
            if(shadow)text.drawWithShadow(line,x,y,color);else text.draw(line,x,y,color);
            return;
        }
        drawing=true;
        active=text;
        try {
            if(shadow)text.drawWithShadow(line,x,y,color);else text.draw(line,x,y,color);
            active=null;
            flush();
        } finally {
            active=null;manager=null;font=null;plan.clear();drawing=false;
        }
    }
    public static boolean active(TextRenderer text){return active==text;}
    public static void queue(TextureManager textures,Identifier atlas,int id,int advance,
                              float x,float y,float r,float g,float b,float a){
        if(plan.full()||(!plan.empty()&&(manager!=textures||font!=atlas)))flush();
        manager=textures;font=atlas;
        plan.add(id,advance,x,y,r,g,b,a);
    }
    private static void flush(){
        if(plan.empty())return;
        TextRenderer previous=active;
        active=null;
        try{
            manager.bind(font);
            GL11.glBegin(GL11.GL_QUADS);
            try{plan.render(gl);}finally{GL11.glEnd();}
        }finally{plan.clear();active=previous;}
    }
}
