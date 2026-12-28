package gg.gore.menu;

import static gg.gore.menu.TitleArt.*;
import static gg.gore.menu.WoodLayout.*;
import static org.lwjgl.opengl.GL11.*;

import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import dev.goreclient.port1710.gui.AccountScreen;
import dev.goreclient.port1710.gui.StudioScreen;
import dev.goreclient.port1710.studio.StudioConfig;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Session;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.render.texture.Texture;
import net.minecraft.client.resource.skin.SkinManager;
import net.minecraft.client.resource.Identifier;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/** Gore's main menu: iron buttons over the wood at night. The game's own buttons still do the work. */
public final class GoreTitle {
    private static final String VERSION="1.7.10";
    private static final Identifier STEVE=SkinManager.STEVE_LOCATION;

    private static final float SKIN_HEIGHT=32;

    private static final Wood WOOD=new Wood();
    private static WoodLayout place;
    private static Session requestedFace;
    private static volatile Identifier face=STEVE;
    private static volatile boolean slim;
    /** The torch follows the mouse only after it has moved once. */
    private static boolean moved;
    private static int lastX=Integer.MIN_VALUE,lastY=Integer.MIN_VALUE;

    private final Minecraft game;
    private final Screen parent;
    private final ButtonWidget[] buttons;
    private final String[] text=new String[ITEMS];
    private final String release;
    private final Forge forge=new Forge();
    private int focus=NONE;
    private boolean keyboard;

    /** Reads the pictures while the game still starts. */
    public static void prepare(){WoodArt.prepare();Iron.prepare();}
    /** Frees everything once a world is there. Called each tick; costs nothing when nothing is loaded. */
    static void leave(){WoodArt.release();}
    /** The menu moves, so it gets more than the 30 FPS the game allows without a world. 0 = the game decides. */
    public static int frames(Minecraft game){
        if(game.world!=null||WOOD.drawn()==0||System.nanoTime()-WOOD.drawn()>250_000_000L)return 0;
        // Nothing moves on the meadow while another window is in front.
        if(Look.calm&&!org.lwjgl.opengl.Display.isActive())return 0;
        int cap=game.options.fpsLimit;
        return cap<=0||cap>=120?120:Math.max(30,cap);
    }

    public static GoreTitle create(Minecraft game,Screen parent,List<?> vanilla){
        ButtonWidget[] found=new ButtonWidget[ITEMS];
        for(Object item:vanilla){
            if(!(item instanceof ButtonWidget))continue;
            ButtonWidget b=(ButtonWidget)item;
            if(!b.visible)continue;
            switch(b.id){
                case 1:found[SINGLE]=b;break;
                case 2:found[MULTI]=b;break;
                case 0:found[OPTIONS]=b;break;
                case 5:found[LANGUAGE]=b;break;
                case 4:found[QUIT]=b;break;
                default:break;
            }
        }
        for(int need:new int[]{SINGLE,MULTI,OPTIONS,LANGUAGE,QUIT})if(found[need]==null)return null;
        if(!WoodArt.usable()||game.width<480||game.height<320)return null;
        WoodArt.prepare();
        return new GoreTitle(game,parent,found);
    }
    private GoreTitle(Minecraft game,Screen parent,ButtonWidget[] buttons){
        this.game=game;this.parent=parent;this.buttons=buttons;
        text[SINGLE]=label(buttons[SINGLE].message,"Singleplayer","Singleplayer");
        text[MULTI]=label(buttons[MULTI].message,"Multiplayer","Multiplayer");
        text[GORE]="Gore settings";
        text[COSMETICS]="Cosmetics";
        text[OPTIONS]=label(buttons[OPTIONS].message,"Options","Options");
        text[LANGUAGE]="Language";
        text[QUIT]=label(buttons[QUIT].message,"Quit","Quit Game");
        text[ACCOUNT]="Switch account";
        String number=System.getProperty("gore.release","");
        release=number.matches("[0-9.]{1,12}")?"Gore Client Beta "+number:"Gore Client Beta";
        updateFace(game);
    }

    /** The skin of whoever plays, also without a world. */
    public static Identifier face(){return face;}
    public static boolean slim(){return slim;}
    public static void updateFace(Minecraft game){
        final Session owner=game.getSession();
        if(requestedFace==owner)return;
        requestedFace=owner;
        face=STEVE;slim=false;
        try{
            game.getSkinManager().register(owner.getProfile(),(type,location)->{
                if(requestedFace==owner&&type==MinecraftProfileTexture.Type.SKIN&&location!=null)face=location;
            },true);
        }catch(RuntimeException ignored){ /* Offline skin; the session is never touched. */ }
    }

    // ---- input

    private float screenScale(){return (float)game.width/Math.max(1,parent.width);}
    /** The mouse in real pixels. The game only hands over its own coarse units, which would make the torch jerk. */
    private double mouseX(int x){
        double exact=Mouse.getX(),coarse=x*screenScale();
        return Math.abs(exact-coarse)<=screenScale()*1.5?exact:coarse+screenScale()/2;
    }
    private double mouseY(int y){
        double exact=game.height-1-Mouse.getY(),coarse=y*screenScale();
        return Math.abs(exact-coarse)<=screenScale()*1.5?exact:coarse+screenScale()/2;
    }
    private boolean enabled(int item){
        return item!=NONE&&(buttons[item]==null||buttons[item].active&&buttons[item].visible);
    }
    /** Returns the game's own button when it has to act at once. */
    public ButtonWidget click(int x,int y){
        if(WOOD.scene()!=NONE)return finish(WOOD.scene());
        double px=mouseX(x),py=mouseY(y);
        WoodLayout l=layout(game);
        keyboard=false;focus=NONE;
        forge.tap((float)px/l.u,(float)py/l.u);
        int item=l.hit(px,py);
        if(item==NONE)torch();else press(item);
        return null;
    }
    public ButtonWidget key(int key){
        boolean enter=key==Keyboard.KEY_RETURN||key==Keyboard.KEY_NUMPADENTER||key==Keyboard.KEY_SPACE;
        if(WOOD.scene()!=NONE)return enter||key==Keyboard.KEY_ESCAPE?finish(WOOD.scene()):null;
        boolean back=Keyboard.isKeyDown(Keyboard.KEY_LSHIFT)||Keyboard.isKeyDown(Keyboard.KEY_RSHIFT);
        if(enter){if(keyboard)press(focus);return null;}
        int next;
        int from=focus;
        switch(key){
            case Keyboard.KEY_TAB:next=tab(from,back?-1:1);break;
            case Keyboard.KEY_LEFT:next=arrow(from,0);break;
            case Keyboard.KEY_RIGHT:next=arrow(from,1);break;
            case Keyboard.KEY_UP:next=arrow(from,2);break;
            case Keyboard.KEY_DOWN:next=arrow(from,3);break;
            case Keyboard.KEY_F:torch();return null;
            default:return null;
        }
        keyboard=true;focus=next;
        return null;
    }
    /** A click beside the buttons, or F, switches the torch off and on. */
    private void torch(){
        if(Look.calm){WOOD.blink();return;}
        buttons[OPTIONS].playClickSound(game.getSoundManager());
        WOOD.flick();
    }
    private void press(int item){
        if(!enabled(item))return;
        buttons[buttons[item]==null?OPTIONS:item].playClickSound(game.getSoundManager());
        if(item!=ACCOUNT){WOOD.press(item);return;}
        game.openScreen(new AccountScreen(parent));
    }
    /** The scene of an item is over, or was skipped. */
    private ButtonWidget finish(int item){
        WOOD.endScene();
        if(item==GORE||item==COSMETICS)game.openScreen(StudioScreen.fromTitle(parent,item==COSMETICS));
        return buttons[item];
    }

    // ---- picture

    private static WoodLayout layout(Minecraft game){
        int w=Math.max(1,game.width),h=Math.max(1,game.height);
        if(place==null||place.w!=w||place.h!=h)place=new WoodLayout(w,h);
        return place;
    }

    /** Own coordinates in real pixels, top left at 0,0. Everything the game had set comes back in {@link #close}. */
    private static void open(int w,int h){
        glMatrixMode(GL_TEXTURE);glPushMatrix();glLoadIdentity();
        glMatrixMode(GL_PROJECTION);glPushMatrix();glLoadIdentity();glOrtho(0,w,h,0,-1,1);
        glMatrixMode(GL_MODELVIEW);glPushMatrix();glLoadIdentity();
    }
    private static void close(){
        glMatrixMode(GL_TEXTURE);glPopMatrix();
        glMatrixMode(GL_PROJECTION);glPopMatrix();
        glMatrixMode(GL_MODELVIEW);glPopMatrix();
    }

    /** Only the wood, never the buttons, behind the wardrobe and the settings. */
    public static void backdrop(Minecraft game){
        int w=game.width,h=game.height;
        if(!WoodArt.usable()||w<=0||h<=0)return;
        WoodLayout l=layout(game);
        WoodArt.prepare();
        WOOD.step(l,NONE,0,0,false,false,StudioConfig.reducedMotion);
        open(w,h);
        begin();
        try{WoodArt.step();WOOD.film(l,true);}
        finally{end();close();}
    }

    /** False when this computer cannot show the menu; the game's own menu takes over then. */
    public boolean usable(){return WoodArt.usable();}

    /** Draws everything. Returns the game's own button once the scene after a click is over. */
    public ButtonWidget render(int x,int y){
        updateFace(game);
        WoodLayout l=layout(game);
        if(x!=lastX||y!=lastY){
            if(lastX!=Integer.MIN_VALUE){moved=true;keyboard=false;focus=NONE;}
            lastX=x;lastY=y;
        }
        double px=mouseX(x),py=mouseY(y);
        int hot=keyboard?focus:l.hit(px,py);
        if(!enabled(hot))hot=NONE;
        WOOD.step(l,hot,px,py,moved,keyboard,StudioConfig.reducedMotion);
        open(l.w,l.h);
        try{
            begin();
            try{
                WoodArt.step();
                WOOD.film(l,false);
                WoodArt.dot();
                WOOD.sparks(l);
            }finally{end();}
        }finally{close();}
        float seen=WOOD.buttons();
        if(seen>0){
            // Looked up before the menu draws: the game remembers what it bound last.
            game.getTextureManager().bind(face);
            Texture skin=game.getTextureManager().get(face);
            forge.frame(System.nanoTime(),(float)px/l.u,(float)py/l.u,Mouse.isButtonDown(0),StudioConfig.reducedMotion);
            Iron.begin(l.w,l.h,l.u,l.u,0,0,seen);
            try{buttons(l,WOOD.scene()!=NONE?WOOD.scene():hot,skin==null?0:skin.getGlId());}
            finally{Iron.end();}
        }
        int done=WOOD.done();
        return done==NONE?null:finish(done);
    }
    private void buttons(WoodLayout l,int hot,int skin){
        forge.metal=Iron.SMOKE;
        for(int i=SINGLE;i<=QUIT;i++){
            float[] b=l.box[i];
            boolean big=i<=MULTI,on=big&&hot==i;
            String word=text[i];
            float most=big?32:22,size=Math.min(most,most*(b[2]-28)/Math.max(1,Iron.width(word,most,Iron.BOLD)));
            size=Math.min(size,b[3]*.58f);
            if(size<15){size=15;word=Iron.fit(word,b[2]-20,size,Iron.BOLD);}
            // The blood runs into the big ones while their fire burns.
            forge.key("title"+i,word,b[0],b[1],b[2],b[3],size,on,hot==i);
        }
        float[] a=l.box[ACCOUNT];
        forge.plate("account",a[0],a[1],a[2],a[3],14,true,3,0,false,hot==ACCOUNT);
        if(skin!=0){
            float h=SKIN_HEIGHT;
            Iron.image(skin,a[0]+16,a[1]+14,48,48,8/64f,8/h,16/64f,16/h,true);
            Iron.image(skin,a[0]+16,a[1]+14,48,48,40/64f,8/h,48/64f,16/h,true);
        }
        float room=a[2]-80-20;
        Iron.text(Iron.fit(game.getSession().getUsername(),room,23,Iron.BOLD),a[0]+80,a[1]+27,23,Iron.BOLD,hot==ACCOUNT?Iron.LIT:Iron.INK);
        Iron.text(Iron.fit(text[ACCOUNT],room,19,Iron.THIN),a[0]+80,a[1]+52,19,Iron.THIN,hot==ACCOUNT?Iron.INK:Iron.MUTED);
        line(release,l.W-EDGE,l.H-EDGE-36);
        line("Minecraft "+VERSION,l.W-EDGE,l.H-EDGE-10);
        if(keyboard&&focus!=NONE){float[] b=l.box[focus];forge.ring(b[0],b[1],b[2],b[3],14,true);}
        forge.done();
    }
    /** A small line that stays readable on the leaves. */
    private static void line(String s,float right,float y){
        Iron.right(s,right+1.5f,y+1.5f,20,Iron.THIN,0xff000000);
        Iron.right(s,right,y,20,Iron.THIN,Iron.INK);
    }
}
