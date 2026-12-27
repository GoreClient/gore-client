package gg.gore.client.performance.p05;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.CustomValue;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.vertex.BufferBuilder;

/** Fail closed on unreviewed optional archives or changed mapped render owners. */
public final class P05StackGuard {
    private P05StackGuard() {}

    private static final String[][] OPTIONAL = {
        {"celeritas", "2.6.0-dev", "fddc28bc485f2cbf97eaedc763791360b7f9a9a5bbc036987a96c6b9b8e67db0"},
        {"pylon", "0.2.8", "7bd7040f1e190c5c4abade7b7866330b29ee5ab8f3e3e98b6b5f8009e413ee41"},
        {"asynclogger", "2.2.3+1.8.9-ornithe", "227847e9446f16fa1757070b8059f43c9a4e7106eeedad6d6d105e838dbb46b6"},
        {"dynamic_fps", "1.0.0", "525822f3965dd687b859631efe3a5ec0cefa128fc40e649aa0ff42bfddc49241"},
        {"osl", "0.22.2", "02d55f63cd767be27c35682de3271b25aeb0af701b8b3b23d0f03a0ac9ed619f"},
        {"sarcio", "1.2.0-beta.1", "c03c4d3212b82a7251db3509e0b38df185feedc9254536ef6ab403bfb556c5f4"}
    };
    private static final String LOADER = "93044e4dd46de5d8136701292f05e868da096d2c9fddb4793e4fdbcc63efc695";
    // 03 differs from 02 only in 17 terrain files
    // (11 changed and 6 added).
    private static final String RENDERER04 = "0bdaa58799a527e6fd7d6bb7c8f9c636fab025e09d2e53817a1cb8cf2fdd93ad";
    private static final String RENDERER03 = "1d8ca57afc298c2cb0644a7e4d914f40b96ea0686a1bfea0e68e076ef7f64ff1";
    private static final String[][] GAME = {
        {"C_23014920","ecec4c3501ccee7cb8e7b99f299d16bf574e7ee48904d44d8d93df60a23642a1"},
        {"C_97866173","be4405c84f48f3dec4909ee7daa46f0fbb624d24eeaeca3164e00e2cd040caad"},
        {"C_29058632","48a66e98421749b148c6bd7a13555e8962a12623489c53a223f86330cb252ba3"},
        {"C_16311865","d5837615131b7309c02f5f26f161ec8faaecb6ebc28c3f0d677cd8ba9ed8716d"},
        {"C_47540058","7bb59e0eebba33eaf87b76869def53919290dd15e5ca5536fb36742fc11167ce"},
        {"C_93396801","3b3a7983bcc0be0d553f09b616316215b3f2d6ec698fb377307a3cf073a0092b"},
        {"C_17281583","2363d8aa6f6ebe145e8fa7b794208b2403c951c6456cd9cff003ae2a694dc6e3"},
        {"C_96603444","3e1535f44354d963697fc5948816ed9b04281f99c1b7e17f822083083972e7bc"},
        {"C_63701906","4bb1006d18bd3c0222603ec6bde4b48ee0de7057da0473f335d3260ea7cb0dfe"},
        {"C_40435978","199d823c0ead1cc38b02eeaab8c786a25f058c01d46bf461a175ccea53fe596c"},
        {"C_62281153","d2036cc701c9417a985e31fd43ce9f3b9085497dcbf681f73b56f9cfcc31e493"},
        {"C_28393265$C_68080401","58b3612d5f110fc80d2ae8152545610746db0b6dbb87a5e87bdf8e277c7d8af4"},
        {"C_68907513","bcf022e32d5e70780eb33697bc660676fd781e66ce9aad46f39d3c6473ad4329"},
        {"C_17842697","d1126d8e1ac9bffef6056e75a1d6a74f9e115a0dc10b308201aa51cccb6f35d7"},
        {"C_99553402","d153626af881f99cd4a9a557fbf15210bc09624a2ddf8f1e175a4d111c1be567"},
        {"C_51396237","29ffb9b710c565f31a373a2c3a7d0379cc42edb9153eb5e45ba6120ded1f680f"},
        {"C_08627449","5979efd23c931c33a5df0554a0ec644c9dbcd2f50c7fcac79f1f94521d3c6ed9"},
        {"C_36959400","0fc0ba41e0a0aa856c7c7bf21b239d2b70df20c37ec00f78d1f7284afa2dd5b8"},
        {"C_00465824","59a4c7c58d1aa1bfbd11d4c28634e4a428535a84b734aece41e28e3a4e5e698c"},
        {"C_89812909","b777504278c9a3e89882db84da0b3edeb9e1077b51d71718f5faccd8eeb5926e"},
        {"C_77955669","38484867d95edded7b930bc60839fe18fd07601bdd2bcd881bee2e0d39b47889"},
        {"C_84093255","bc3a03691673cbcc6bf18769489401bb1e823d983104b4b5ae7f89448bf4ef10"},
        {"C_66564777","5b6c212be82a9e35c6d8183ff2142126d6e34a1020b69c40047d08bf62c55b82"},
        {"C_45898477","60669782f7ad17504f0d461be014ec25101aa644eafbd9c694144cf7c974b79f"},
        {"C_07929715","d9d797fd902677d37b5f569622512edf50e9b37aab5cad2d20dee54184465fa4"},
        {"C_85349123","58af198a1642fa949b653b1b3a304c317d1646647382360edffdf33fc0a8d7f0"}
    };

    public static boolean requested(String name) {
        String key = "gore.performance." + name;
        return Boolean.getBoolean(key) && !Boolean.getBoolean(key + ".forceOff");
    }
    public static boolean allowed() { return Result.ALLOWED; }
    private static final class Result {
        static final boolean ALLOWED = inspect();
        private static boolean inspect() {
            try {
                return approvedMods(FabricLoader.getInstance().getAllMods()) && transformedBoundaryClear();
            } catch (RuntimeException | LinkageError unavailable) { return false; }
        }
    }

    private static boolean transformedBoundaryClear() {
        for (java.lang.reflect.Method method : BufferBuilder.class.getDeclaredMethods()) {
            String name = method.getName();
            if (name.endsWith("sarcio$syncBufferPosition") || name.endsWith("sarcio$buildBuffer")) return false;
        }
        for (java.lang.reflect.Method method : TextRenderer.class.getDeclaredMethods()) {
            String name = method.getName();
            if (name.endsWith("sarcio$unsignedGlyphStart") || name.endsWith("sarcio$useUnicodeGlyphOffset")
                    || name.endsWith("sarcio$resetStyleBetweenPasses")) return false;
        }
        return true;
    }

    public static boolean approvedMods(Collection<ModContainer> mods) {
        try {
            Map<String, ModContainer> active = new HashMap<>();
            for (ModContainer mod : mods) {
                if (active.put(mod.getMetadata().getId(), mod) != null) return false;
            }
            for (String required : new String[]{"java","minecraft","fabricloader","gore_client","mixinextras"}) {
                if (!active.containsKey(required)) return false;
            }
            for (ModContainer mod : active.values()) {
                String id = mod.getMetadata().getId(), version = version(mod);
                if (mod.getContainingMod().isPresent()) {
                    ModContainer parent = mod.getContainingMod().get(), root = parent;
                    int depth = 1;
                    if (!nested(mod, parent, active)) return false;
                    while (root.getContainingMod().isPresent()) {
                        if (++depth > 8) return false;
                        ModContainer next = root.getContainingMod().get();
                        if (!nested(root, next, active)) return false;
                        root = next;
                    }
                    String rootId = root.getMetadata().getId();
                    if ("fabricloader".equals(rootId)) {
                        if (depth != 1 || !"mixinextras".equals(id) || !"0.5.5".equals(version)) return false;
                    } else if (optional(rootId) == null) return false;
                    // The top-level pinned archive determines its nested module bytes.
                    continue;
                }
                if ("java".equals(id)) {
                    if (!"8".equals(version) && !"25".equals(version)) return false;
                    continue;
                }
                Path file = rootFile(mod);
                if (file == null) return false;
                if ("minecraft".equals(id)) {
                    if (!"1.8.9".equals(version) || !gameMatches(file)) return false;
                } else if ("fabricloader".equals(id)) {
                    if (!"0.19.5".equals(version) || !matches(file, LOADER)) return false;
                } else if ("gore_client".equals(id)) {
                    if (!"0.1.7".equals(version)) return false;
                } else {
                    String[] row = optional(id);
                    if (row == null || !row[1].equals(version)) return false;
                    try (InputStream in = Files.newInputStream(file)) {
                        String actual = digest(in);
                        if (!row[2].equals(actual) && !("celeritas".equals(id) && (RENDERER03.equals(actual) || RENDERER04.equals(actual)))) return false;
                    }
                }
            }
            ModContainer extras = active.get("mixinextras");
            if (!extras.getContainingMod().isPresent() || extras.getContainingMod().get() != active.get("fabricloader")) return false;
            if (active.containsKey("celeritas") && !active.containsKey("pylon")) return false;
            if (active.containsKey("dynamic_fps") && !active.containsKey("osl")) return false;
            return !active.containsKey("sarcio") || sarcioCompatible(active.get("gore_client"));
        } catch (Exception | LinkageError unavailable) { return false; }
    }

    private static boolean nested(ModContainer mod, ModContainer parent, Map<String,ModContainer> active) {
        String id = parent.getMetadata().getId();
        return active.get(id) == parent && mod.getOrigin().getKind() == ModOrigin.Kind.NESTED
                && id.equals(mod.getOrigin().getParentModId());
    }
    private static String version(ModContainer mod) { return mod.getMetadata().getVersion().getFriendlyString(); }
    private static String[] optional(String id) {
        for (String[] row : OPTIONAL) if (row[0].equals(id)) return row;
        return null;
    }
    private static Path rootFile(ModContainer mod) {
        ModOrigin origin = mod.getOrigin();
        if (origin.getKind() != ModOrigin.Kind.PATH || origin.getPaths().size() != 1) return null;
        Path file = origin.getPaths().get(0);
        return Files.isRegularFile(file) ? file : null;
    }
    private static boolean sarcioCompatible(ModContainer client) {
        CustomValue value = client.getMetadata().getCustomValue("sarcio:disable");
        if (value == null || value.getType() != CustomValue.CvType.ARRAY) return false;
        java.util.Set<String> keys = new java.util.HashSet<>();
        for (CustomValue v : value.getAsArray()) if (v.getType() == CustomValue.CvType.STRING) keys.add(v.getAsString());
        return keys.contains("bugfix.render.buffer_growth")
                && keys.contains("bugfix.gui.text_style_reset")
                && keys.contains("bugfix.gui.unicode_glyph_offset")
                && keys.contains("bugfix.gui.unsigned_glyph_start")
                && keys.contains("bugfix.render.lit_particle_rotation");
    }
    private static boolean gameMatches(Path file) throws Exception {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            for (String[] pin : GAME) {
                ZipEntry e = zip.getEntry("net/minecraft/unmapped/" + pin[0] + ".class");
                if (e == null) return false;
                try (InputStream in = zip.getInputStream(e)) { if (!pin[1].equals(digest(in))) return false; }
            }
            return true;
        }
    }
    private static boolean matches(Path file, String expected) throws Exception {
        try (InputStream in = Files.newInputStream(file)) { return expected.equals(digest(in)); }
    }
    private static String digest(InputStream in) throws Exception {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        byte[] bytes = new byte[32768];
        for (int n; (n = in.read(bytes)) != -1;) sha.update(bytes, 0, n);
        StringBuilder out = new StringBuilder(64);
        for (byte b : sha.digest()) out.append(Character.forDigit((b & 255) >>> 4, 16)).append(Character.forDigit(b & 15, 16));
        return out.toString();
    }
}
