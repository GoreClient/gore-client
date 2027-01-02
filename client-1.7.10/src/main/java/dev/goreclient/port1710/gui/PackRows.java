package dev.goreclient.port1710.gui;

import gg.gore.menu.PackFolders;
import gg.gore.menu.PackPreview;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.gui.screen.menu.resourcepacks.ResourcePacksScreen;
import net.minecraft.client.gui.screen.menu.resourcepacks.CustomResourcePackEntry;
import net.minecraft.client.gui.screen.menu.resourcepacks.ResourcePackEntry;
import net.minecraft.client.gui.screen.menu.resourcepacks.ResourcePackListWidget;
import net.minecraft.client.render.texture.DynamicTexture;
import net.minecraft.client.resource.Identifier;

/** Folders and the packs of other clients as rows in Minecraft's own list of resource packs, and a closer look at the pack below the mouse. */
public final class PackRows {
    private static final int NONE=0,OTHERS=1,INSIDE=2;
    private static Identifier folder,back,unknown;
    private final Minecraft game=Minecraft.getInstance();
    private final ResourcePacksScreen screen;
    /** The left list, the right list, and the left one as it is outside of every folder. */
    private List<ResourcePackEntry> shown,used;
    private final List<ResourcePackEntry> own=new ArrayList<>();
    private ResourcePackListWidget left,right;
    private int view;
    private PackFolders.Client inside;
    private List<PackFolders.Client> drawn;
    private boolean waited;
    private final Queue<String> came=new ConcurrentLinkedQueue<>();
    private final List<String> coming=new ArrayList<>();
    private final List<Identifier> pictures=new ArrayList<>();
    private File over;
    private long since;
    private PackPreview preview;
    private Identifier picture;

    public PackRows(ResourcePacksScreen screen){this.screen=screen;PackFolders.start(directory(),7);}
    private File directory(){return game.getResourcePacks().getDirectory();}

    /** A row that is not one of the game's own. */
    private final class Row extends ResourcePackEntry {
        final String name;
        final Supplier<String> help;
        final Runnable run;
        final boolean leads;
        final File file;
        final byte[] small;
        Identifier icon;
        Row(String name,Supplier<String> help,Identifier icon,boolean leads,Runnable run){this(name,help,icon,leads,run,null,null);}
        Row(String name,Supplier<String> help,Identifier icon,boolean leads,Runnable run,File file,byte[] small){
            super(PackRows.this.screen);
            this.name=name;this.help=help;this.icon=icon;this.leads=leads;this.run=run;this.file=file;this.small=small;
        }
        
        @Override protected String getDescription(){return help.get();}
        @Override protected String getName(){return name;}
        @Override protected void bindIcon(){
            if(icon==null)icon=small==null?unknown():register(picture(small));
            game.getTextureManager().bind(icon);
        }
        @Override protected boolean canMoveRight(){return leads;}
        @Override protected boolean canMoveLeft(){return !leads;}
        @Override protected boolean canMoveUp(){return false;}
        @Override protected boolean canMoveDown(){return false;}
        @Override public boolean mouseClicked(int index,int mouseX,int mouseY,int button,int x,int y){
            if(button!=0)return false;
            // On letting go, so that the list can be dragged by its rows too.
            pressed=run;pressedAt=org.lwjgl.input.Mouse.getY();return false;
        }
    }

    /** The screen made its lists again. */
    @SuppressWarnings("unchecked")
    public void lists(List<?> available,List<?> applied,ResourcePackListWidget left,ResourcePackListWidget right){
        boolean same=available==shown;
        gather();
        shown=(List<ResourcePackEntry>)available;used=(List<ResourcePackEntry>)applied;this.left=left;this.right=right;
        if(!same){own.clear();view=NONE;inside=null;gather();}
        fill();
    }
    /** Packs of the game's own that are in the left list go to where they belong. Returns whether there were some that did not. */
    private boolean gather(){
        if(shown==null)return false;
        List<ResourcePackEntry> real=new ArrayList<>();
        boolean ours=false,mixed=false;
        for(ResourcePackEntry one:shown)if(one instanceof Row)ours=true;else{real.add(one);mixed|=!ours;}
        if(view==NONE){own.clear();own.addAll(real);return mixed;}
        own.addAll(0,real);
        return !real.isEmpty();
    }
    private void go(int view,PackFolders.Client inside){
        gather();
        this.view=view;this.inside=inside;
        fill();
        left.scroll(-1000000);
    }
    private void fill(){
        shown.clear();
        drawn=PackFolders.clients();waited=PackFolders.waiting();
        if(view==NONE){
            shown.add(new Row("Other clients",()->PackFolders.waiting()&&PackFolders.clients().isEmpty()?"Looking for them...":PackFolders.clients().isEmpty()?"None were found on this PC":names(),folder(),true,()->go(OTHERS,null)));
            for(String name:PackFolders.sorted(directory()))shown.add(new Row(name,()->{
                PackFolders.Client one=PackFolders.mine(name);
                return one==null?"Reading...":PackFolders.holds(one);
            },folder(),true,()->{
                PackFolders.Client one=PackFolders.mine(name);
                if(one!=null)go(INSIDE,one);
            }));
            shown.addAll(own);
            return;
        }
        if(view==OTHERS){
            shown.add(new Row("Back",()->PackFolders.waiting()?"Looking for other clients...":drawn.isEmpty()?"No other client was found on this PC":"To your own packs",back(),false,()->go(NONE,null)));
            for(PackFolders.Client one:drawn)add(one);
            return;
        }
        PackFolders.Client up=inside.parent;
        boolean mine=up!=null&&up.name.isEmpty();
        shown.add(new Row("Back",()->"You are in "+inside.name,back(),false,()->{
            if(mine)go(NONE,null);else if(up==null)go(OTHERS,null);else go(INSIDE,up);
        }));
        for(PackFolders.Client one:inside.inside)add(one);
        for(PackFolders.Pack pack:inside.packs)
            shown.add(new Row(plain(pack.name),()->coming.contains(pack.name)?"Copying...":chosen(pack.name)?"In use":pack.help,null,true,()->take(pack),pack.file,pack.picture));
    }
    private void add(PackFolders.Client one){shown.add(new Row(one.name,()->PackFolders.holds(one),folder(),true,()->go(INSIDE,one)));}
    private static String names(){
        StringBuilder s=new StringBuilder();
        for(PackFolders.Client one:PackFolders.clients())s.append(s.length()==0?"":", ").append(one.name);
        return s.toString();
    }
    private static String plain(String name){return name.toLowerCase(java.util.Locale.ROOT).endsWith(".zip")?name.substring(0,name.length()-4):name;}
    private static String name(ResourcePackEntry one){return one instanceof CustomResourcePackEntry?((CustomResourcePackEntry)one).getPack().getName():"";}
    private boolean chosen(String name){
        for(ResourcePackEntry one:used)if(name(one).equals(name))return true;
        return false;
    }
    /** Copies a pack into Gore's folder and puts it in the right list, as a click on one of the game's own packs does. */
    private void take(PackFolders.Pack pack){
        // The closer look makes room for the list the pack goes to.
        away();since=Long.MAX_VALUE/2;
        if(chosen(pack.name)||coming.contains(pack.name)||use(pack.name))return;
        coming.add(pack.name);
        File into=directory();
        Thread copy=new Thread(()->{
            try{PackFolders.copy(pack,into);}catch(java.io.IOException|RuntimeException wrong){/* it stays where it is */}
            came.add(pack.name);
        },"Gore pack copy");
        copy.setDaemon(true);copy.start();
    }
    private boolean use(String name){
        gather();
        for(ResourcePackEntry one:own)if(name(one).equals(name)){
            own.remove(one);used.add(0,one);
            return true;
        }
        return false;
    }
    private Runnable pressed;
    private int pressedAt;
    /** Minecraft stops the lists from being dragged after a click on a pack and never allows it again. */
    private void drag(){
        if(pressed!=null&&Math.abs(org.lwjgl.input.Mouse.getY()-pressedAt)>8)pressed=null;
        if(org.lwjgl.input.Mouse.isButtonDown(0))return;
        Runnable run=pressed;
        pressed=null;
        if(run!=null)run.run();
        left.setScrolling(true);right.setScrolling(true);
    }
    /** Before every picture. */
    public void update(){
        if(shown==null)return;
        drag();
        boolean stray=gather();
        for(String name;(name=came.poll())!=null;){
            coming.remove(name);
            game.getResourcePacks().reload();
            boolean known=chosen(name);
            for(ResourcePackEntry one:own)known|=name(one).equals(name);
            if(!known)for(Object one:game.getResourcePacks().getAvailablePacks())if(((net.minecraft.client.resource.pack.ResourcePacks__UnopenedPack)one).getName().equals(name)){
                own.add(new CustomResourcePackEntry(screen,(net.minecraft.client.resource.pack.ResourcePacks__UnopenedPack)one));
                use(name);stray=true;
                break;
            }
        }
        // While others are being found, only their own page changes. Nothing moves below the mouse on the first one.
        if(stray||view==OTHERS&&(drawn!=PackFolders.clients()||waited!=PackFolders.waiting()))fill();
    }

    // ---- a closer look

    public void look(int mouseX,int mouseY,int width,int height,Frame frame){
        ResourcePackListWidget list=mouseX<width/2?left:right;
        int at=list==null||!list.isMouseInList(mouseY)?-1:list.getEntryAt(mouseX,mouseY);
        ResourcePackEntry one=at<0||at>=list.getPacks().size()?null:(ResourcePackEntry)list.getPacks().get(at);
        File file=one instanceof Row?((Row)one).file:one instanceof CustomResourcePackEntry?new File(directory(),name(one)):null;
        long now=System.nanoTime();
        if(file==null?over!=null:!file.equals(over)){over=file;since=now;away();}
        if(file==null||now-since<350_000_000L)return;
        if(preview==null)preview=PackPreview.of(file);
        if(preview.pixels==null)return;
        if(picture==null){
            BufferedImage image=new BufferedImage(PackPreview.W,PackPreview.H,BufferedImage.TYPE_INT_ARGB);
            image.setRGB(0,0,PackPreview.W,PackPreview.H,preview.pixels,0,PackPreview.W);
            picture=game.getTextureManager().register("gore_pack_look",new DynamicTexture(image));
        }
        // On the other side, so it is never in the way of the mouse.
        int w=Math.min(PackPreview.W/3,width/2-24),h=w*PackPreview.H/PackPreview.W;
        int x=list==left?width/2+12:width/2-12-w,y=Math.max(8,Math.min(height-h-8,mouseY-h/2));
        frame.draw(x,y,w,h);
        org.lwjgl.opengl.GL11.glColor4f(1,1,1,1);
        org.lwjgl.opengl.GL11.glEnable(org.lwjgl.opengl.GL11.GL_BLEND);
        game.getTextureManager().bind(picture);
        GuiElement.drawTexture(x,y,0,0,w,h,w,h);
    }
    /** Draws the box behind it. */
    public interface Frame{void draw(int x,int y,int w,int h);}
    private void away(){
        preview=null;
        if(picture!=null)game.getTextureManager().close(picture);
        picture=null;
    }
    public void close(){
        away();
        for(Identifier one:pictures)game.getTextureManager().close(one);
        pictures.clear();
        for(ResourcePackEntry one:shown==null?new ArrayList<ResourcePackEntry>():shown)if(one instanceof Row&&((Row)one).small!=null)((Row)one).icon=null;
    }

    private Identifier register(BufferedImage image){
        if(image==null)return unknown();
        Identifier id=game.getTextureManager().register("gore_pack",new DynamicTexture(image));
        pictures.add(id);
        return id;
    }
    private static BufferedImage picture(byte[] rgba){
        int side=(int)Math.sqrt(rgba.length/4);
        BufferedImage image=new BufferedImage(side,side,BufferedImage.TYPE_INT_ARGB);
        for(int i=0;i<side*side;i++)image.setRGB(i%side,i/side,(rgba[i*4+3]&255)<<24|(rgba[i*4]&255)<<16|(rgba[i*4+1]&255)<<8|rgba[i*4+2]&255);
        return image;
    }
    private static Identifier unknown(){return unknown==null?unknown=new Identifier("textures/misc/unknown_pack.png"):unknown;}
    private Identifier folder(){return folder==null?folder=ours("folder"):folder;}
    private Identifier back(){return back==null?back=ours("folder-back"):back;}
    private Identifier ours(String name){
        try(InputStream in=PackRows.class.getResourceAsStream("/assets/gore/menu/"+name+".png")){
            return game.getTextureManager().register("gore_"+name.replace('-','_'),new DynamicTexture(javax.imageio.ImageIO.read(in)));
        }catch(java.io.IOException|RuntimeException missing){return unknown();}
    }
}
