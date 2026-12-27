package dev.goreclient.port1710.studio;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resource.manager.ResourceManager;
import net.minecraft.client.render.texture.AbstractTexture;
import net.minecraft.client.render.texture.TextureUtil;
import net.minecraft.client.render.texture.DynamicTexture;
import net.minecraft.client.render.texture.TextureManager;
import net.minecraft.client.resource.Identifier;

/** Fabric Loader alone does not mount the mod as a 1.7 resource pack.
 * Resolve only our fixed bundled atlas paths. Register on the render thread once. */
public enum PortArt {
    LOGO("gui/gore-logo",96,96),
    BLOODLINE("capes/bloodline",64,32),
    EMBER("capes/ember",64,32),
    ASH("capes/ash",64,32),
    CLASSIC("capes/classic",64,32),
    KETCHUP("capes/ketchup",2048,1024),
    COACH("capes/coach",2048,1024),
    FREEWAVE("capes/freewave",2048,1024),
    GRAPES("capes/grapes",2048,1024),
    BLEOOD("capes/bleood",2048,1024);

    final String path;
    final int width,height;
    private java.lang.ref.WeakReference<TextureManager> owner=new java.lang.ref.WeakReference<>(null);
    private Identifier id;
    private AbstractTexture texture;
    PortArt(String name,int width,int height){
        this.path="assets/gore1710/textures/"+name+".png";this.width=width;this.height=height;
    }
    private int maxSize(){return photo()?1048576:131072;}
    /** Capes made from a picture use a large sheet. */
    private boolean photo(){return width==2048;}
    BufferedImage decode(byte[] bytes) throws IOException {
        if(bytes.length<32||bytes.length>maxSize())throw new IOException("Unexpected asset size");
        java.nio.ByteBuffer header=java.nio.ByteBuffer.wrap(bytes);
        if(header.getLong()!=0x89504e470d0a1a0aL || header.getInt(16)!=width || header.getInt(20)!=height)
            throw new IOException("Unexpected atlas dimensions");
        try(MemoryCacheImageInputStream in=new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))){
            javax.imageio.ImageReader reader=ImageIO.getImageReadersByFormatName("png").next();
            try{
                reader.setInput(in,true,true);
                if(reader.getWidth(0)!=width||reader.getHeight(0)!=height)throw new IOException("Bad atlas");
                return reader.read(0);
            }finally{reader.dispose();}
        }
    }
    public Identifier resolve(){
        TextureManager manager=Minecraft.getInstance().getTextureManager();
        if(manager==null)return null;
        if(owner.get()==manager && (id==null||manager.get(id)==texture))return id;
        owner=new java.lang.ref.WeakReference<>(manager);id=null;texture=null;
        try{
            Path asset=FabricLoader.getInstance().getModContainer("gore_client_1710")
                .flatMap(mod->mod.findPath(path)).orElseThrow(()->new IOException("Missing atlas"));
            if(Files.size(asset)>maxSize())throw new IOException("Oversized atlas");
            BufferedImage image=decode(Files.readAllBytes(asset));
            if(photo()){
                Identifier fixed=new Identifier("goreclient","bundled/"+name().toLowerCase(java.util.Locale.ROOT));
                // Do not replace an existing registration from a pack or another mod.
                if(manager.get(fixed)==null){
                    texture=ImmutableCape.install(manager,fixed,image);
                    id=fixed;
                    return id;
                }
            }
            DynamicTexture dynamic=new DynamicTexture(image);
            texture=dynamic;
            id=manager.register("gore1710_"+name().toLowerCase(java.util.Locale.ROOT),dynamic);
        }catch(IOException|RuntimeException e){
            System.err.println("[Gore 1.7.10] Cannot register "+name()+" ("+e.getClass().getSimpleName()+")");
        }
        return id;
    }

    // This atlas never changes after its first upload. DynamicTexture keeps a second
    // 2048 x 1024 int[] for future edits; here it only needs to live through upload.
    private static final class ImmutableCape extends AbstractTexture {
        void upload(BufferedImage image) {
            int w=image.getWidth(), h=image.getHeight();
            int[] argb=new int[w*h];
            TextureUtil.prepare(getGlId(),w,h);
            image.getRGB(0,0,w,h,argb,0,w);
            TextureUtil.uploadTexture(getGlId(),argb,w,h);
        }

        // Like the vanilla DynamicTexture, resource-pack reload leaves the
        // manager-owned GL object alone. A new manager registers its own image.
        @Override public void load(ResourceManager ignored) {}

        static ImmutableCape install(TextureManager manager,Identifier key,BufferedImage image) {
            ImmutableCape cape=new ImmutableCape();
            try {
                cape.upload(image);
                if (!manager.register(key,cape) || manager.get(key)!=cape)
                    throw new IllegalStateException("Cape registration failed");
                return cape;
            } finally {
                // Never free a GL name now owned by the manager, even on an exception.
                if (manager.get(key)!=cape) cape.clearGlId();
            }
        }
    }
}
