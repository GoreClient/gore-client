package gg.gore.client.studio;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.resource.manager.ResourceManager;
import net.minecraft.client.render.texture.AbstractTexture;
import net.minecraft.client.render.texture.TextureUtil;
import net.minecraft.client.render.texture.DynamicTexture;
import net.minecraft.client.render.texture.TextureManager;
import net.minecraft.resource.Identifier;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.opengl.GL11;

/** Exact finite wardrobe assets from our mod root, not from external resource packs or a URL. */
enum GoreBundledTexture {
    BADGE("gui/gore-logo.png", "gore_peer_badge", 96, 96),
    BLOODLINE("capes/bloodline.png", "gore_cape_bloodline", 64, 32),
    EMBER("capes/ember.png", "gore_cape_ember", 64, 32),
    ASH("capes/ash.png", "gore_cape_ash", 64, 32),
    CLASSIC("capes/classic.png", "gore_cape_classic", 64, 32),
    KETCHUP("capes/ketchup.png", "gore_cape_ketchup", 2048, 1024),
    COACH("capes/coach.png", "gore_cape_coach", 2048, 1024),
    FREEWAVE("capes/freewave.png", "gore_cape_freewave", 2048, 1024),
    GRAPES("capes/grapes.png", "gore_cape_grapes", 2048, 1024),
    BLEOOD("capes/bleood.png", "gore_cape_bleood", 2048, 1024);

    private static final Logger LOG=LogManager.getLogger("GoreCosmetics");
    private static final String MOD_ID="gore_client";
    private static final String TEXTURE_ROOT="assets/gore/textures/";
    private static final int MAX_PNG_BYTES=8192;
    private final String asset;
    private final String key;
    private final int width;
    private final int height;

    // Client-render-thread-only. Reload retains registered texture entries in the
    // same TextureManager; a different manager owns a new registration on first use.
    private java.lang.ref.WeakReference<TextureManager> owner=new java.lang.ref.WeakReference<>(null);
    private Identifier registered;

    GoreBundledTexture(String asset,String key,int width,int height){
        this.asset=asset;this.key=key;this.width=width;this.height=height;
    }

    /** Capes made from a picture use a large sheet. */
    private boolean photo(){return width==2048;}

    Identifier texture(Minecraft game){
        if(game==null||!game.isOnSameThread())return null;
        TextureManager manager=game.getTextureManager();
        if(manager==null)return null;
        if(owner.get()==manager)return registered;
        owner=new java.lang.ref.WeakReference<>(manager);
        registered=null;
        try{
            Path bundled=FabricLoader.getInstance().getModContainer(MOD_ID)
                .flatMap(mod->mod.findPath(TEXTURE_ROOT+asset))
                .orElseThrow(()->new IOException("Missing packaged cosmetic"));
            registered=upload(manager,readPng(bundled));
        }catch(IOException|RuntimeException unavailable){
            // One diagnostic per asset and manager; do not draw a missing-texture badge.
            LOG.warn("Gore bundled cosmetic is unavailable: {}",asset);
        }
        return registered;
    }

    private BufferedImage readPng(Path path)throws IOException{
        byte[] png;
        try(InputStream input=Files.newInputStream(path)){
            ByteArrayOutputStream bounded=new ByteArrayOutputStream(4096);
            byte[] chunk=new byte[1024];
            for(int count;(count=input.read(chunk))!=-1;){
                if(bounded.size()+count>(photo()?1048576:MAX_PNG_BYTES))throw new IOException("Cosmetic asset too large");
                bounded.write(chunk,0,count);
            }
            png=bounded.toByteArray();
        }
        if(png.length<33)throw new IOException("Invalid PNG header");
        try(DataInputStream header=new DataInputStream(new ByteArrayInputStream(png))){
            if(header.readLong()!=0x89504E470D0A1A0AL||header.readInt()!=13
                    ||header.readInt()!=0x49484452||header.readInt()!=width||header.readInt()!=height)
                throw new IOException("Unexpected packaged cosmetic dimensions");
        }
        BufferedImage image=ImageIO.read(new ByteArrayInputStream(png));
        if(image==null||image.getWidth()!=width||image.getHeight()!=height||!image.getColorModel().hasAlpha())
            throw new IOException("Invalid packaged cosmetic alpha");
        return image;
    }

    private Identifier upload(TextureManager manager,BufferedImage image){
        int previous=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        // Vanilla DynamicTexture loads straight ARGB. Scope unpack state and restore binding
        // through GlStateManager so its texture-cache state also remains accurate.
        GL11.glPushClientAttrib(GL11.GL_CLIENT_PIXEL_STORE_BIT);
        try{
            GL11.glPixelStorei(GL11.GL_UNPACK_SWAP_BYTES,GL11.GL_FALSE);
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH,0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS,0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS,0);
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT,4);
            if(photo()){
                Identifier fixed=new Identifier("goreclient","bundled/"+name().toLowerCase(java.util.Locale.ROOT));
                // Do not replace an existing registration from a pack or another mod.
                if(manager.get(fixed)==null){
                    ImmutableCape.install(manager,fixed,image);
                    return fixed;
                }
            }
            return manager.register(key,new DynamicTexture(image));
        }finally{
            try{GL11.glPopClientAttrib();}
            finally{GlStateManager.bindTexture(previous);}
        }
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
