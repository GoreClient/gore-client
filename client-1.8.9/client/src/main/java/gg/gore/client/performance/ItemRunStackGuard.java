package gg.gore.client.performance;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipFile;
import java.util.zip.ZipEntry;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.CustomValue;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.minecraft.client.render.vertex.BufferBuilder;

/** Exact audited package roots and selected nested modules. An unknown origin fails closed. */
public final class ItemRunStackGuard {
    private static final String[][] ROWS={
        {"minecraft","1.8.9","-"},
        {"fabricloader","0.19.5","-"},
        {"mixinextras","0.5.5","fabricloader"},
        {"gore_client","0.1.7","-"},
        {"celeritas","2.6.0-dev","-"},
        {"pylon","0.2.8","-"},
        {"asynclogger","2.2.3+1.8.9-ornithe","-"},
        {"dynamic_fps","1.0.0","-"},
        {"net_lostluma_battery","2.1.0","dynamic_fps"},
        {"osl","0.22.2","-"},
        {"sarcio","1.2.0-beta.1","-"},
        {"net_ornithemc_conditional-mixin","1.0.0","osl-core"},
        {"org_quiltmc_parsers_json","0.2.1","osl-core"},
        {"osl-biomes","0.1.0+mc1.8.2-pre5-mc15w51b","osl"},
        {"osl-blockentities","0.1.0+mca1.0.1_01-mc1.10.2","osl"},
        {"osl-blockentities-rendering","0.1.0+mca1.0.1_01-mc1.14.4","osl"},
        {"osl-blocks","0.3.0+mc14w27a-mc15w35a","osl"},
        {"osl-blockstates","0.1.1+mc14w32c-mc1.8.9","osl"},
        {"osl-branding","0.4.3+mc14w30a-mc16w05a","osl"},
        {"osl-config","0.6.2+mc14w27a-mc15w39c","osl"},
        {"osl-core","0.11.0+mc14w27a-mc1.14.4","osl"},
        {"osl-entities","0.1.1+mc1.8.2-pre5-mc1.10.2","osl"},
        {"osl-entities-rendering","0.1.0+mc14w05a-mc1.14.4","osl"},
        {"osl-entrypoints","0.6.1+mc13w16a-mc1.14.4","osl"},
        {"osl-executors","0.1.0+mc14w21a-mc1.13.2","osl"},
        {"osl-items","0.3.1+mc14w26a-mc17w46a","osl"},
        {"osl-keybinds","0.3.0+mc13w36a-mc17w15a","osl"},
        {"osl-lifecycle-events","0.6.1+mc13w36a-mc19w07a","osl"},
        {"osl-localization","0.1.3+mc13w26a-mc18w01a","osl"},
        {"osl-networking","0.10.1+mc13w41a-mc18w30b","osl"},
        {"osl-networking-impl","0.2.1+mc14w31a-mc1.13-pre2","osl"},
        {"osl-registries","0.2.0+mc14w27a-mc17w46a","osl"},
        {"osl-resource-loader","0.8.1+mc1.8.2-pre5-mc1.12.2","osl"},
        {"osl-text-components","0.1.0-alpha.6+mc13w36a-mc1.14.4","osl"},
        {"io_netty_netty-buffer","4.2.18","sarcio"},
        {"io_netty_netty-codec-base","4.2.18","sarcio"},
        {"io_netty_netty-codec-dns","4.2.18","sarcio"},
        {"io_netty_netty-common","4.2.18","sarcio"},
        {"io_netty_netty-handler","4.2.18","sarcio"},
        {"io_netty_netty-resolver","4.2.18","sarcio"},
        {"io_netty_netty-resolver-dns","4.2.18","sarcio"},
        {"io_netty_netty-resolver-dns-classes-macos","4.2.18","sarcio"},
        {"io_netty_netty-resolver-dns-native-macos_osx-aarch_64","4.2.18","sarcio"},
        {"io_netty_netty-resolver-dns-native-macos_osx-x86_64","4.2.18","sarcio"},
        {"io_netty_netty-transport","4.2.18","sarcio"},
        {"io_netty_netty-transport-classes-epoll","4.2.18","sarcio"},
        {"io_netty_netty-transport-native-epoll_linux-aarch_64","4.2.18","sarcio"},
        {"io_netty_netty-transport-native-epoll_linux-riscv64","4.2.18","sarcio"},
        {"io_netty_netty-transport-native-epoll_linux-x86_64","4.2.18","sarcio"},
        {"io_netty_netty-transport-native-unix-common","4.2.18","sarcio"}
    };
    private static final String[][] PINS={
        {"fabricloader","93044e4dd46de5d8136701292f05e868da096d2c9fddb4793e4fdbcc63efc695"},
        // Checkpoint 02, verified against the 33-method transformed boundary of 01.
        {"celeritas","fddc28bc485f2cbf97eaedc763791360b7f9a9a5bbc036987a96c6b9b8e67db0"},
        {"pylon","7bd7040f1e190c5c4abade7b7866330b29ee5ab8f3e3e98b6b5f8009e413ee41"},
        {"asynclogger","227847e9446f16fa1757070b8059f43c9a4e7106eeedad6d6d105e838dbb46b6"},
        {"dynamic_fps","525822f3965dd687b859631efe3a5ec0cefa128fc40e649aa0ff42bfddc49241"},
        {"osl","02d55f63cd767be27c35682de3271b25aeb0af701b8b3b23d0f03a0ac9ed619f"},
        {"sarcio","c03c4d3212b82a7251db3509e0b38df185feedc9254536ef6ab403bfb556c5f4"}
    };
    // 03 archive differs from 02 only in 17 terrain compile/section classes.
    // The item/model/buffer mixin classes and configuration are byte-identical.
    private static final String CELERITAS_04 = "0bdaa58799a527e6fd7d6bb7c8f9c636fab025e09d2e53817a1cb8cf2fdd93ad";
    private static final String CELERITAS_03 =
        "1d8ca57afc298c2cb0644a7e4d914f40b96ea0686a1bfea0e68e076ef7f64ff1";
    // Fabric exposes a newly generated intermediary JAR, whose ZIP hash varies.
    // These entry hashes were identical in five independent remap caches.
    private static final String[][] GAME_CLASSES={
        {"C_84615110","e1f2ef3d6839a6a75e298f595b106ad5a2ceb48f0e74114b2e804c6d01ebf0ed"},
        {"C_93396801","3b3a7983bcc0be0d553f09b616316215b3f2d6ec698fb377307a3cf073a0092b"},
        {"C_85259637","86b7f9beb44663f4a3098b136fea1e94327f2ff9b9baf05364c39280194e1c14"},
        {"C_26773790","3ee7d21e071e21c8c0440990afe159b2fed56794875d6d057b742edae0d8a14e"},
        {"C_90362304","0456533d7d0058cf2b3aedac1485b192d7b01578b981885cb64b9c083f7ebb07"},
        {"C_02954055","7ca9e02d2759aa4dca16f33f90a691585acf653f7257ddbeb57f196963c744c1"},
        {"C_97645581","fc6f1134d3d904102d58234c75aa7ceb7eac443e9a626baf01ada12c0a03f674"},
        {"C_97645581$C_40495590","8b7ca9204d8cb7ea44a4f20151e4c5e04d006dd14e65818216f796681556e70c"},
        {"C_22168528","95cd927b92d900e4e61a91350b046d32955278a35be68ff20c234ac736412828"}
    };

    private ItemRunStackGuard() {}

    // Deferred until an independently enabled experiment actually needs it.
    private static final class Result {
        static final boolean ALLOWED = inspect();
    }

    public static boolean allowed() {
        return Result.ALLOWED;
    }

    private static boolean inspect() {
        try {
            Map<String,ModContainer> active=new HashMap<>();
            for(ModContainer mod:FabricLoader.getInstance().getAllMods()){
                String id=mod.getMetadata().getId();
                if(active.put(id,mod)!=null)return false;
                if("java".equals(id))continue;
                String[] expected=row(id);
                if(expected==null || !expected[1].equals(mod.getMetadata().getVersion().getFriendlyString()))return false;
                ModOrigin origin=mod.getOrigin();
                if("-".equals(expected[2])){
                    if(origin.getKind()!=ModOrigin.Kind.PATH || mod.getContainingMod().isPresent())return false;
                    String pin=pin(id);
                    if(pin!=null && !pinned(origin,pin,"celeritas".equals(id) ? CELERITAS_03 : null) && !("celeritas".equals(id) && pinned(origin,CELERITAS_04,null)))return false;
                    // Own client is rebuilt frequently, and its exact relevant mixin state is checked below.
                    if("minecraft".equals(id)){
                        if(!pinnedGame(origin))return false;
                    }else if(pin==null && !"gore_client".equals(id))return false;
                }else if(origin.getKind()!=ModOrigin.Kind.NESTED || !expected[2].equals(origin.getParentModId())
                        || !mod.getContainingMod().isPresent()
                        || !expected[2].equals(mod.getContainingMod().get().getMetadata().getId()))return false;
            }
            for(String id:new String[]{"java","minecraft","fabricloader","mixinextras","gore_client"})if(!active.containsKey(id))return false;
            // A selected audited family must contain every one of its resolved children.
            for(String[] entry:ROWS)if(!"-".equals(entry[2]) && active.containsKey(entry[2]) && !active.containsKey(entry[0]))return false;
            if(active.containsKey("celeritas")&&!active.containsKey("pylon"))return false;
            if(active.containsKey("dynamic_fps")&&!active.containsKey("osl"))return false;
            if(active.containsKey("sarcio") && !bufferGrowthDisabled(active.get("gore_client")))return false;
            return bufferBoundaryClear(BufferBuilder.class);
        }catch(Exception | LinkageError unavailable){return false;}
    }

    private static boolean bufferGrowthDisabled(ModContainer client) {
        CustomValue value=client.getMetadata().getCustomValue("sarcio:disable");
        if(value==null || value.getType()!=CustomValue.CvType.ARRAY)return false;
        for(CustomValue entry:value.getAsArray()){
            if(entry.getType()==CustomValue.CvType.STRING && "bugfix.render.buffer_growth".equals(entry.getAsString()))return true;
        }
        return false;
    }

    // The actual Sarcio buffer-growth injection changes the bulk call semantics.
    // This check occurs only on first opt-in use, after Fabric transformation.
    static boolean bufferBoundaryClear(Class<?> type){
        for(Method method:type.getDeclaredMethods()){
            String n=method.getName();
            if(n.endsWith("sarcio$syncBufferPosition") || n.endsWith("sarcio$buildBuffer"))return false;
        }
        return true;
    }

    private static String[] row(String id){for(String[] r:ROWS)if(r[0].equals(id))return r;return null;}
    private static String pin(String id){for(String[] p:PINS)if(p[0].equals(id))return p[1];return null;}
    private static boolean pinned(ModOrigin origin,String expected,String alternative)throws Exception{
        if(origin.getPaths().size()!=1)return false;
        Path p=origin.getPaths().get(0);
        if(!Files.isRegularFile(p))return false;
        try(InputStream in=Files.newInputStream(p)){
            String actual=digest(in);
            return expected.equals(actual) || actual.equals(alternative);
        }
    }
    private static boolean pinnedGame(ModOrigin origin)throws Exception{
        if(origin.getPaths().size()!=1||!Files.isRegularFile(origin.getPaths().get(0)))return false;
        try(ZipFile zip=new ZipFile(origin.getPaths().get(0).toFile())){
            for(String[] pin:GAME_CLASSES){
                ZipEntry e=zip.getEntry("net/minecraft/unmapped/"+pin[0]+".class");
                if(e==null)return false;
                try(InputStream in=zip.getInputStream(e)){if(!pin[1].equals(digest(in)))return false;}
            }
        }
        return true;
    }
    private static String digest(InputStream in)throws Exception{
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        byte[] buf=new byte[32768];int n;while((n=in.read(buf))!=-1)digest.update(buf,0,n);
        StringBuilder actual=new StringBuilder(64);
        for(byte b:digest.digest())actual.append(Character.forDigit((b&255)>>>4,16)).append(Character.forDigit(b&15,16));
        return actual.toString();
    }
}
