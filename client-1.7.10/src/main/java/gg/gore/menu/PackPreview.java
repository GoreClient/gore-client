package gg.gore.menu;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

/** One picture of what a resource pack looks like: blocks, items, hearts and the hotbar. What a pack leaves out comes from the game, as it does while playing. */
public final class PackPreview {
    public static final int W=576,H=404;
    private static final int CELL=64;
    private static final String[] BLOCKS={
        "grass_side","dirt","stone","cobblestone","planks_oak","log_oak","wool_colored_red","sandstone_normal","obsidian",
        "diamond_ore","iron_ore","gold_ore","tnt_side","glowstone","brick","glass","ice","gold_block"};
    private static final String[] ITEMS={
        "diamond_sword","bow_standby","fishing_rod_uncast","ender_pearl","apple_golden","potion_bottle_splash","diamond_pickaxe","flint_and_steel","beef_cooked",
        "iron_sword","stone_sword","diamond_helmet","diamond_chestplate","diamond_leggings","diamond_boots","arrow","snowball","bucket_water"};
    private static final Map<String,PackPreview> LAST=new LinkedHashMap<String,PackPreview>(16,.75f,true){
        @Override protected boolean removeEldestEntry(Map.Entry<String,PackPreview> old){return size()>24;}
    };
    /** W x H, 0xAARRGGBB. Null while it is being made. */
    public volatile int[] pixels;
    /** It could not be read. */
    public volatile boolean broken;
    private PackPreview(){}

    /** Starts making it when it is not there yet. */
    public static synchronized PackPreview of(File pack){
        String key=pack.getPath()+"|"+pack.lastModified();
        PackPreview made=LAST.get(key);
        if(made!=null)return made;
        PackPreview now=new PackPreview();
        LAST.put(key,now);
        Thread work=new Thread(()->{
            try{now.pixels=draw(pack);}
            catch(IOException|RuntimeException|OutOfMemoryError wrong){now.broken=true;}
        },"Gore pack preview");
        work.setDaemon(true);work.start();
        return now;
    }
    /** RGBA, for {@link Iron#picture}. */
    public static byte[] rgba(int[] argb){
        byte[] all=new byte[argb.length*4];
        for(int i=0;i<argb.length;i++){
            all[i*4]=(byte)(argb[i]>>16);all[i*4+1]=(byte)(argb[i]>>8);all[i*4+2]=(byte)argb[i];all[i*4+3]=(byte)(argb[i]>>24);
        }
        return all;
    }
    private interface Source{InputStream open(String name)throws IOException;}

    private static int[] draw(File pack)throws IOException{
        if(pack.isDirectory())return draw(name->{
            File one=new File(pack,name);
            return one.isFile()&&one.length()<32<<20?Files.newInputStream(one.toPath()):null;
        });
        try(ZipFile zip=new ZipFile(pack)){
            return draw(name->{ZipEntry one=zip.getEntry(name);return one==null||one.getSize()>32<<20?null:zip.getInputStream(one);});
        }
    }
    private static int[] draw(Source pack){
        BufferedImage all=new BufferedImage(W,H,BufferedImage.TYPE_INT_ARGB);
        Graphics2D g=all.createGraphics();
        for(int i=0;i<BLOCKS.length;i++)put(g,first(read(pack,"blocks/"+BLOCKS[i])),i%9*CELL,i/9*CELL,CELL,CELL);
        BufferedImage[] items=new BufferedImage[ITEMS.length];
        for(int i=0;i<ITEMS.length;i++){
            items[i]=first(read(pack,"items/"+ITEMS[i]));
            if(ITEMS[i].startsWith("potion"))items[i]=over(tint(first(read(pack,"items/potion_overlay")),new Color(0xF82423)),items[i]);
            put(g,items[i],i%9*CELL+6,2*CELL+16+i/9*CELL,CELL-12,CELL-12);
        }
        BufferedImage icons=read(pack,"gui/icons"),bar=read(pack,"gui/widgets");
        int x=(W-546)/2,y=H-66;
        for(int i=0;i<10;i++){
            part(g,icons,16,0,9,9,x+i*24,y-32,3);part(g,icons,i==9?61:52,0,9,9,x+i*24,y-32,3);
            int fx=x+546-27-i*24;
            part(g,icons,16,27,9,9,fx,y-32,3);part(g,icons,i==9?61:52,27,9,9,fx,y-32,3);
        }
        part(g,bar,0,0,182,22,x,y,3);
        for(int i=0;i<9;i++)put(g,items[i],x+9+i*60,y+9,48,48);
        part(g,bar,0,22,24,22,x-3,y,3);
        g.dispose();
        return all.getRGB(0,0,W,H,null,0,W);
    }
    private static BufferedImage read(Source pack,String name){
        String path="assets/minecraft/textures/"+name+".png";
        try(InputStream in=pack.open(path)){
            BufferedImage one=in==null?null:ImageIO.read(in);
            if(one!=null)return one;
        }catch(IOException|RuntimeException broken){/* then the game's own */}
        try(InputStream in=net.minecraft.client.Minecraft.class.getResourceAsStream("/"+path)){return in==null?null:ImageIO.read(in);}
        catch(IOException|RuntimeException none){return null;}
    }
    /** Moving textures have their pictures below each other. */
    private static BufferedImage first(BufferedImage all){
        return all==null||all.getHeight()<=all.getWidth()?all:all.getSubimage(0,0,all.getWidth(),all.getWidth());
    }
    private static BufferedImage tint(BufferedImage from,Color by){
        if(from==null)return null;
        BufferedImage to=new BufferedImage(from.getWidth(),from.getHeight(),BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<to.getHeight();y++)for(int x=0;x<to.getWidth();x++){
            int c=from.getRGB(x,y);
            to.setRGB(x,y,c&0xFF000000|(c>>16&255)*by.getRed()/255<<16|(c>>8&255)*by.getGreen()/255<<8|(c&255)*by.getBlue()/255);
        }
        return to;
    }
    private static BufferedImage over(BufferedImage below,BufferedImage above){
        if(below==null||above==null)return above;
        BufferedImage to=new BufferedImage(above.getWidth(),above.getHeight(),BufferedImage.TYPE_INT_ARGB);
        Graphics2D g=to.createGraphics();
        put(g,below,0,0,to.getWidth(),to.getHeight());put(g,above,0,0,to.getWidth(),to.getHeight());
        g.dispose();
        return to;
    }
    private static void put(Graphics2D g,BufferedImage one,int x,int y,int w,int h){
        if(one==null)return;
        // Halving first keeps big textures smooth.
        while(one.getWidth()>=w*2){
            BufferedImage half=new BufferedImage(one.getWidth()/2,Math.max(1,one.getHeight()/2),BufferedImage.TYPE_INT_ARGB);
            Graphics2D small=half.createGraphics();
            small.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            small.drawImage(one,0,0,half.getWidth(),half.getHeight(),null);small.dispose();
            one=half;
        }
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,one.getWidth()>w?RenderingHints.VALUE_INTERPOLATION_BILINEAR:RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.drawImage(one,x,y,w,h,null);
    }
    /** A piece of one of the game's 256 x 256 sheets, whatever size the pack made it. */
    private static void part(Graphics2D g,BufferedImage sheet,int u,int v,int w,int h,int x,int y,int big){
        if(sheet==null)return;
        float s=sheet.getWidth()/256f;
        int a=Math.round(u*s),b=Math.round(v*s),c=Math.round(w*s),d=Math.round(h*s);
        if(c<1||d<1||a+c>sheet.getWidth()||b+d>sheet.getHeight())return;
        put(g,sheet.getSubimage(a,b,c,d),x,y,w*big,h*big);
    }
}
