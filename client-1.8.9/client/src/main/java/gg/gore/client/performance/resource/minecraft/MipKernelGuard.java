package gg.gore.client.performance.resource.minecraft;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModOrigin;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipFile;
import java.util.zip.ZipEntry;
import net.minecraft.client.render.texture.TextureAtlas;
import net.minecraft.client.render.texture.TextureAtlasSprite;
import net.minecraft.client.render.texture.TextureUtil;

/** Strict experimental stack gate. Unknown artifacts must use the original kernel. */
public final class MipKernelGuard {
    public static final String KEY = "gore.performance.p06MipMemo";
    private MipKernelGuard() {}
    public static boolean requested() { return Boolean.getBoolean(KEY) && !Boolean.getBoolean(KEY + ".forceOff"); }
    public static boolean allowed() { return requested() && Verified.STACK; }
    private static final class Verified {
        static final boolean STACK = verify();
        private static boolean verify() {
            try { return approvedMods(FabricLoader.getInstance().getAllMods()) && loadedOrigins(); }
            catch (RuntimeException | LinkageError failure) { return false; }
        }
    }

    // The renderer builds this works with. Starlight is not one of them.
    private static final String RENDERER_04 = "0bdaa58799a527e6fd7d6bb7c8f9c636fab025e09d2e53817a1cb8cf2fdd93ad";
    private static final String RENDERER_03 = "1d8ca57afc298c2cb0644a7e4d914f40b96ea0686a1bfea0e68e076ef7f64ff1";
    public static String pin(String id) {
        switch (id) {
            case "fabricloader": return "93044e4dd46de5d8136701292f05e868da096d2c9fddb4793e4fdbcc63efc695";
            case "sarcio": return "c03c4d3212b82a7251db3509e0b38df185feedc9254536ef6ab403bfb556c5f4";
            case "celeritas": return "fddc28bc485f2cbf97eaedc763791360b7f9a9a5bbc036987a96c6b9b8e67db0";
            case "pylon": return "7bd7040f1e190c5c4abade7b7866330b29ee5ab8f3e3e98b6b5f8009e413ee41";
            case "asynclogger": return "227847e9446f16fa1757070b8059f43c9a4e7106eeedad6d6d105e838dbb46b6";
            case "dynamic_fps": return "525822f3965dd687b859631efe3a5ec0cefa128fc40e649aa0ff42bfddc49241";
            case "osl": return "02d55f63cd767be27c35682de3271b25aeb0af701b8b3b23d0f03a0ac9ed619f";
            case "windows-priority-boost": return "e645d4a68346bab435daeb4b8c5a8acc64539ed50647a40184fdeb73b715e7e2";
            default: return null;
        }
    }
    public static boolean approvedJar(String id, Path path) {
        String expected = pin(id);
        if (expected == null || !Files.isRegularFile(path)) return false;
        try (InputStream in = Files.newInputStream(path)) {
            if (Files.size(path) > 128L * 1024 * 1024) return false;
            String actual = digest(in, 128L * 1024 * 1024);
            return expected.equals(actual) || ("celeritas".equals(id) && (RENDERER_03.equals(actual) || RENDERER_04.equals(actual)));
        } catch (Exception failure) { return false; }
    }
    private static String digest(InputStream in, long limit) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[8192]; long bytes = 0;
        for (int n; (n = in.read(buffer)) != -1;) {
            bytes += n; if (bytes > limit) throw new java.io.IOException("origin size cap"); digest.update(buffer, 0, n);
        }
        StringBuilder hex = new StringBuilder(64);
        for (byte b : digest.digest()) { int v = b & 255; hex.append(Character.forDigit(v >>> 4, 16)).append(Character.forDigit(v & 15, 16)); }
        return hex.toString();
    }
    // Fabric creates a remapped intermediary game jar; its ZIP container hash is not stable.
    private static final String[][] GAME = {
        {"net/minecraft/unmapped/C_83717615", "876bc6596d38eda96cdcb4dd877258b15ea877959f87d8f26b8ae373b9439eb9"},
        {"net/minecraft/unmapped/C_74688326", "f00576d4eb9951817cea68847afd9bfb248394b92ff622928a04fe7cace88955"},
        {"net/minecraft/unmapped/C_88095733", "2047b3268da76d508444fbdf2a0f12f9bd348a1cc873264cab5022d73b71a9d2"},
        {"net/minecraft/unmapped/C_79160967", "1c77e64e76f1ce640c6906f13ecaa163cc0e4f706fb09cfc47f5540855526f0f"},
        {"net/minecraft/client/Minecraft", "c10775cacd83805c547ab99571d4a268adce1d68fc4ea0a0db49dcb6e90c0cf6"}
    };
    public static boolean approvedGame(Path path) {
        try (ZipFile zip = new ZipFile(path.toFile())) {
            if (Files.size(path) > 64L * 1024 * 1024) return false;
            for (String[] row : GAME) {
                ZipEntry entry = zip.getEntry(row[0] + ".class");
                if (entry == null || entry.getSize() < 0 || entry.getSize() > 1024 * 1024) return false;
                try (InputStream in = zip.getInputStream(entry)) { if (!row[1].equals(digest(in, 1024 * 1024))) return false; }
            }
            return true;
        } catch (Exception failure) { return false; }
    }
    private static Path origin(ModContainer mod) {
        ModOrigin origin = mod.getOrigin();
        if (origin.getKind() != ModOrigin.Kind.PATH || origin.getPaths().size() != 1) return null;
        Path path = origin.getPaths().get(0); return Files.isRegularFile(path) ? path : null;
    }
    private static boolean loadedOrigins() {
        try {
            FabricLoader loader = FabricLoader.getInstance();
            Path game = origin(loader.getModContainer("minecraft").get()).toRealPath();
            Path client = origin(loader.getModContainer("gore_client").get()).toRealPath();
            for (Class<?> cls : new Class<?>[]{TextureAtlas.class, TextureAtlasSprite.class, TextureUtil.class})
                if (!java.nio.file.Paths.get(cls.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath().equals(game)) return false;
            return java.nio.file.Paths.get(MipKernelGuard.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath().equals(client);
        } catch (Exception | LinkageError failure) { return false; }
    }
    private static String rootVersion(String id) {
        switch(id) {
            case "fabricloader": return "0.19.5";
            case "sarcio": return "1.2.0-beta.1";
            case "celeritas": return "2.6.0-dev";
            case "pylon": return "0.2.8";
            case "asynclogger": return "2.2.3+1.8.9-ornithe";
            case "dynamic_fps": return "1.0.0";
            case "osl": return "0.22.2";
            case "windows-priority-boost": return "1.0.0";
            default: return null;
        }
    }
    // Actual resolved nested metadata from the pinned full 02 stack, not a wildcard prefix.
    private static final String[][] CHILDREN = {
        {"mixinextras","0.5.5","fabricloader"}, {"net_lostluma_battery","2.1.0","dynamic_fps"},
        {"net_ornithemc_conditional-mixin","1.0.0","osl-core"}, {"org_quiltmc_parsers_json","0.2.1","osl-core"},
        {"osl-biomes","0.1.0+mc1.8.2-pre5-mc15w51b","osl"}, {"osl-blockentities","0.1.0+mca1.0.1_01-mc1.10.2","osl"},
        {"osl-blockentities-rendering","0.1.0+mca1.0.1_01-mc1.14.4","osl"}, {"osl-blocks","0.3.0+mc14w27a-mc15w35a","osl"},
        {"osl-blockstates","0.1.1+mc14w32c-mc1.8.9","osl"}, {"osl-branding","0.4.3+mc14w30a-mc16w05a","osl"},
        {"osl-config","0.6.2+mc14w27a-mc15w39c","osl"}, {"osl-core","0.11.0+mc14w27a-mc1.14.4","osl"},
        {"osl-entities","0.1.1+mc1.8.2-pre5-mc1.10.2","osl"}, {"osl-entities-rendering","0.1.0+mc14w05a-mc1.14.4","osl"},
        {"osl-entrypoints","0.6.1+mc13w16a-mc1.14.4","osl"}, {"osl-executors","0.1.0+mc14w21a-mc1.13.2","osl"},
        {"osl-items","0.3.1+mc14w26a-mc17w46a","osl"}, {"osl-keybinds","0.3.0+mc13w36a-mc17w15a","osl"},
        {"osl-lifecycle-events","0.6.1+mc13w36a-mc19w07a","osl"}, {"osl-localization","0.1.3+mc13w26a-mc18w01a","osl"},
        {"osl-networking","0.10.1+mc13w41a-mc18w30b","osl"}, {"osl-networking-impl","0.2.1+mc14w31a-mc1.13-pre2","osl"},
        {"osl-registries","0.2.0+mc14w27a-mc17w46a","osl"}, {"osl-resource-loader","0.8.1+mc1.8.2-pre5-mc1.12.2","osl"},
        {"osl-text-components","0.1.0-alpha.6+mc13w36a-mc1.14.4","osl"}
    };
    private static final String[] NETTY = {"buffer","codec-base","codec-dns","common","handler","resolver","resolver-dns","resolver-dns-classes-macos","resolver-dns-native-macos_osx-aarch_64","resolver-dns-native-macos_osx-x86_64","transport","transport-classes-epoll","transport-native-epoll_linux-aarch_64","transport-native-epoll_linux-riscv64","transport-native-epoll_linux-x86_64","transport-native-unix-common"};
    private static boolean approvedChild(ModContainer child, ModContainer parent) {
        String id = child.getMetadata().getId(), version = child.getMetadata().getVersion().getFriendlyString(), p = parent.getMetadata().getId();
        for (String[] row : CHILDREN) if (row[0].equals(id)) return row[1].equals(version) && row[2].equals(p);
        if ("sarcio".equals(p) && "4.2.18".equals(version)) for (String suffix : NETTY) if (("io_netty_netty-" + suffix).equals(id)) return true;
        return false;
    }
    public static boolean approvedMods(Collection<ModContainer> mods) {
        if (mods.size() > 80) return false;
        Map<String, ModContainer> roots = new HashMap<>();
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (ModContainer mod : mods) {
            if (!ids.add(mod.getMetadata().getId())) return false;
            ModContainer root = mod;
            int depth = 0;
            while (root.getContainingMod().isPresent()) {
                // A nested mod is permitted only under the exact pinned top-level archive.
                if (++depth > 8 || root.getOrigin().getKind() != ModOrigin.Kind.NESTED) return false;
                ModContainer parent = root.getContainingMod().get();
                if (!parent.getMetadata().getId().equals(root.getOrigin().getParentModId()) || !approvedChild(root, parent)) return false;
                root = parent;
            }
            String id = root.getMetadata().getId();
            if (root != mod && (pin(id) == null || "fabricloader".equals(id))) {
                if (!"fabricloader".equals(id) || depth != 1 || !"mixinextras".equals(mod.getMetadata().getId())
                        || !"0.5.5".equals(mod.getMetadata().getVersion().getFriendlyString())) return false;
            }
            ModContainer prior = roots.putIfAbsent(id, root);
            if (prior != null) { if (prior != root) return false; continue; }
            String version = root.getMetadata().getVersion().getFriendlyString();
            if ("minecraft".equals(id)) { Path path = origin(root); if (!"1.8.9".equals(version) || path == null || !approvedGame(path)) return false; }
            else if ("java".equals(id)) { if (!("8".equals(version) || "25".equals(version))) return false; }
            else if ("gore_client".equals(id)) { if (!"0.1.7".equals(version) || origin(root) == null) return false; }
            else {
                ModOrigin origin = root.getOrigin();
                if (!version.equals(rootVersion(id)) || origin.getKind() != ModOrigin.Kind.PATH || origin.getPaths().size() != 1 || !approvedJar(id, origin.getPaths().get(0))) return false;
            }
        }
        return roots.containsKey("minecraft") && roots.containsKey("fabricloader") && roots.containsKey("java") && roots.containsKey("gore_client") && ids.contains("mixinextras");
    }
}
