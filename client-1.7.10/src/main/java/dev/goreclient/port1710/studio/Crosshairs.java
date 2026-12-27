package dev.goreclient.port1710.studio;

import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL11;

public final class Crosshairs {
    // Persisted V13 ids are not menu rows. Keep the old shape equations for
    // existing profiles, but only offer common forms and the saved pixel grid.
    private static final int[] PRESETS={22,0,5,1,2,6,15,21};
    public static final String[] NAMES={"Classic plus","Open cross","Small cross","Dot","Circle","T shape","Circle + dot","Custom pixels"};
    public static int presetRow(int id){
        for(int i=0;i<PRESETS.length;i++)if(PRESETS[i]==id)return i;
        return -1;
    }
    public static int presetId(int row){return PRESETS[row];}
    public static String presetName(int id){
        int row=presetRow(id);
        return row<0?"Saved pattern":NAMES[row];
    }
    private static final int R=22,W=2*R+1;
    private static final Pattern standard=new Pattern(),custom=new Pattern();

    /** One pixel of a preset as it looks in the menu, x and y from -7 to 7. */
    public static boolean sample(int row,int x,int y){
        int id=PRESETS[row];
        return pixel(id,x,y,id==0||id==22?7:6,id==1?2:1,id==22?0:2);
    }
    private static boolean pixel(int type,int x,int y,int n,int thick,int blank){
        int a=Math.abs(x),b=Math.abs(y),r=a*a+b*b;
        boolean plus=(a>=blank && a<=n && b<thick || b>=blank && b<=n && a<thick);
        boolean circle=r<=n*n && r>=Math.max(0,n-thick)*Math.max(0,n-thick);
        boolean square=Math.max(a,b)<=n && Math.max(a,b)>n-thick;
        switch(type){
            case 1:return a<thick && b<thick;
            case 2:return circle;
            case 3:return square;
            case 4:return y>=-n/2 && y<=n && Math.abs(y-a+blank)<thick;
            case 5:return plus && Math.max(a,b)<=Math.max(blank+1,n/2);
            case 6:return plus && (y>=0 || b<thick);
            case 7:return a<=n && b<=n && a>=blank && Math.abs(a-b)<thick;
            case 8:return a+b<=n && a+b>n-thick;
            case 9:return square && Math.min(a,b)>=n/2;
            case 10:return a<=n && a>=blank && b<thick;
            case 11:return b<=n && b>=blank && a<thick;
            case 12:return a<thick && y>=0 && y<=n || a<=thick+1 && b<=thick;
            case 13:return circle && Math.min(a,b)>blank/2;
            case 14:return plus && (a+b+1)%4!=0;
            case 15:return circle || r<=thick;
            case 16:return circle || plus && Math.max(a,b)>n-3;
            case 17:return plus && Math.max(a,b)>=Math.max(blank,n/3);
            case 18:return square || r<=thick;
            case 19:return plus || Math.max(a,b)<=n && Math.min(a,b)>=Math.max(1,n/2) && Math.abs(a-b)<thick;
            case 20:return y>=-n && y<=n && (Math.abs(y-2*a+n)<thick || y>=n-thick && a<=n);
            case 22:return a<=n&&b<thick||b<=n&&a<thick;
            case 21:return a<=7 && b<=7 && StudioConfig.pixels[(y+7)*15+x+7];
            default:return plus;
        }
    }
    private static void quad(float x,float y){
        GL11.glVertex2f(x,y);GL11.glVertex2f(x,y+1);GL11.glVertex2f(x+1,y+1);GL11.glVertex2f(x+1,y);
    }
    public static void draw(int cx,int cy){
        draw(cx,cy,StudioConfig.Mod.CROSSHAIR.get(0),5);
    }
    public static void previewCustom(int cx,int cy){
        draw(cx,cy,21,5);
    }
    public static void gameplay(net.minecraft.client.Minecraft game,int cx,int cy){
        StudioConfig.Mod config=StudioConfig.Mod.CROSSHAIR;
        if(config.get(16)!=0&&game.options.perspective!=0||config.get(17)!=0&&game.options.debugEnabled)return;
        if(config.get(18)!=0&&game.player!=null){
            net.minecraft.item.ItemStack item=game.player.getItemInHand();
            if(item!=null&&item.getItem() instanceof net.minecraft.item.BowItem)return;
        }
        int ink=5;
        net.minecraft.world.HitResult hit=game.crosshairTarget;
        if(config.get(12)!=0&&hit!=null){
            if(hit.type==net.minecraft.world.HitResult__Type.BLOCK)ink=15;
            else if(hit.type==net.minecraft.world.HitResult__Type.ENTITY&&hit.entity!=null)
                ink=hit.entity instanceof net.minecraft.entity.living.player.PlayerEntity?13:14;
        }
        draw(cx,cy,config.get(0),ink);
    }
    private static void draw(int cx,int cy,int p,int ink){
        StudioConfig.Mod config=StudioConfig.Mod.CROSSHAIR;
        int n=config.get(1),t=config.get(2),g=config.get(3),d=config.get(7);
        int border=config.get(10);
        int radius=p==21?7+border:Math.min(R,Math.max(n,g+1)+border+1);
        // The pixel editor can preview a custom design while gameplay uses a
        // preset. Separate caches keep this from recompiling lists every frame.
        Pattern design=p==21?custom:standard;
        design.prepare(p,n,t,g,d,radius,border);
        float alpha=config.get(4)/100f;
        int color=StudioColors.argb(config.get(ink));
        // Keep this entirely outside GlStateManager: mixing cached setters and
        // raw attribute restoration can leave later icons, text and HUD tinted.
        GL11.glPushAttrib(GL11.GL_COLOR_BUFFER_BIT|GL11.GL_ENABLE_BIT|GL11.GL_CURRENT_BIT|GL11.GL_TEXTURE_BIT|GL11.GL_LIGHTING_BIT);
        try{
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glEnable(GL11.GL_BLEND);
            GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA,GL11.GL_ONE_MINUS_SRC_ALPHA,GL11.GL_ONE,GL11.GL_ZERO);
            GL11.glPushMatrix();
            try{
                GL11.glTranslatef(cx,cy,0);
                if(config.get(6)==1){
                    int outline=StudioColors.argb(config.get(9));
                    GL11.glColor4f((outline>>16&255)/255f,(outline>>8&255)/255f,(outline&255)/255f,alpha*config.get(11)/100f);
                    design.paint(true,radius);
                }
                if(config.get(8)==1&&ink==5){
                    // GameGui.render(F)V: 775,769,1,0. These RGB factors
                    // ignore source alpha: white at full strength yields 1-D;
                    // neutral grey at strength a yields (1-a)D + a(1-D).
                    GL14.glBlendFuncSeparate(GL11.GL_ONE_MINUS_DST_COLOR,GL11.GL_ONE_MINUS_SRC_COLOR,GL11.GL_ONE,GL11.GL_ZERO);
                    GL11.glColor4f(alpha,alpha,alpha,1);
                }else GL11.glColor4f(((color>>16)&255)/255f,((color>>8)&255)/255f,(color&255)/255f,alpha);
                design.paint(false,radius);
            }finally{GL11.glPopMatrix();}
        }finally{GL11.glPopAttrib();}
    }

    private static final class Pattern {
        private final boolean[] mask=new boolean[W*W];
        private final boolean[] savedPixels=new boolean[225];
        private int pattern=-1,size,thickness,gap,dot,outlineList,inkList,border;
        private void prepare(int p,int n,int t,int g,int d,int radius,int width){
            if(width==border&&p==pattern&&n==size&&t==thickness&&g==gap&&d==dot
                    &&(p!=21||java.util.Arrays.equals(savedPixels,StudioConfig.pixels)))return;
            border=width;pattern=p;size=n;thickness=t;gap=g;dot=d;
            if(p==21)System.arraycopy(StudioConfig.pixels,0,savedPixels,0,savedPixels.length);
            for(int y=-R;y<=R;y++)for(int x=-R;x<=R;x++)
                mask[(y+R)*W+x+R]=pixel(p,x,y,n,t,g)||d==1&&x==0&&y==0;
            if(inkList==0)inkList=GL11.glGenLists(1);
            if(outlineList==0)outlineList=GL11.glGenLists(1);
            compile(inkList,radius,false);
            compile(outlineList,radius,true);
        }
        private void paint(boolean outline,int radius){
            int list=outline?outlineList:inkList;
            if(list!=0)GL11.glCallList(list);else drawMask(radius,outline);
        }
        private boolean at(int x,int y){
            return x>=-R&&x<=R&&y>=-R&&y<=R&&mask[(y+R)*W+x+R];
        }
        private void compile(int list,int radius,boolean outline){
            if(list==0)return;
            GL11.glNewList(list,GL11.GL_COMPILE);
            try{drawMask(radius,outline);}finally{GL11.glEndList();}
        }
        private boolean nearInk(int x,int y){
            for(int row=-border;row<=border;row++){
                int span=border-Math.abs(row);
                for(int dx=-span;dx<=span;dx++)if(at(x+dx,y+row))return true;
            }
            return false;
        }
        private void drawMask(int radius,boolean outline){
            GL11.glBegin(GL11.GL_QUADS);
            for(int y=-radius;y<=radius;y++)for(int x=-radius;x<=radius;x++){
                boolean visible=at(x,y);
                if(outline)visible=!visible&&nearInk(x,y);
                if(visible)quad(x,y);
            }
            GL11.glEnd();
        }
    }
    private Crosshairs(){}
}
