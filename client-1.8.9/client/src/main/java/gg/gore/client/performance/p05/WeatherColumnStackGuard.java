package gg.gore.client.performance.p05;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModOrigin;

/** Weather-only audited checkpoint02 boundary; unknown versions stay on vanilla. */
public final class WeatherColumnStackGuard {
    private WeatherColumnStackGuard() {}

    private static final class Verified {
        static final boolean ALLOWED = verify();
    }

    public static boolean allowed() { return Verified.ALLOWED; }

    private static final String[][] GAME = {
        {"C_28105876", "45fb8e56e906fa58c5eb600190bd774c4afd84c36e4a124d7ad6f2431548f7ba"},
        {"C_58689342", "5febe765bbf831bf7743f1b71a3d9ff8e34c6b62569170909171f4efd98fe510"},
        {"C_13520909", "9d1ce39b992c139749d0d6fc175bbdf5edcaf1f4f44da6eee67d35e58d1f2a91"},
        {"C_98456746", "0a6fd8e31d1342e40cbda3bf2dd303049b3ce6bf57fec1b2819033f9c2ebcb2f"},
        {"C_03140863", "54275d7d49f8f43a3fcb673d4297db2dd261bb396ed0835c84ac3993cb250ce0"},
        {"C_32594356", "a5f8526582eb4083331588397fe63bf1581487a511f2d434b10eaa09018a13e0"},
        {"C_32594356$C_55814880", "5fff5bf1bd4b977b649971de8f9d0f3c5c0a3df95488dfb23c2b7893c4f0932a"},
        {"C_93816630", "2a47667a10c1757c1975e483b1e2609bb2d38fab7f96ef0f2e0002b564ebb121"}
    };

    private static String rootPin(String id) {
        switch (id) {
            case "fabricloader": return "93044e4dd46de5d8136701292f05e868da096d2c9fddb4793e4fdbcc63efc695";
            case "celeritas": return "fddc28bc485f2cbf97eaedc763791360b7f9a9a5bbc036987a96c6b9b8e67db0";
            case "pylon": return "7bd7040f1e190c5c4abade7b7866330b29ee5ab8f3e3e98b6b5f8009e413ee41";
            case "sarcio": return "c03c4d3212b82a7251db3509e0b38df185feedc9254536ef6ab403bfb556c5f4";
            case "osl": return "02d55f63cd767be27c35682de3271b25aeb0af701b8b3b23d0f03a0ac9ed619f";
            case "asynclogger": return "227847e9446f16fa1757070b8059f43c9a4e7106eeedad6d6d105e838dbb46b6";
            case "dynamic_fps": return "525822f3965dd687b859631efe3a5ec0cefa128fc40e649aa0ff42bfddc49241";
            case "windows-priority-boost": return "e645d4a68346bab435daeb4b8c5a8acc64539ed50647a40184fdeb73b715e7e2";
            default: return null;
        }
    }

    private static boolean verify() {
        try {
            Map<String, ModContainer> roots = new HashMap<>();
            for (ModContainer mod : FabricLoader.getInstance().getAllMods()) {
                ModContainer root = mod;
                int depth = 0;
                while (root.getContainingMod().isPresent()) {
                    ModOrigin origin = root.getOrigin();
                    ModContainer parent = root.getContainingMod().get();
                    if (++depth > 8 || origin.getKind() != ModOrigin.Kind.NESTED
                            || !parent.getMetadata().getId().equals(origin.getParentModId())) return false;
                    root = parent;
                }
                String id = root.getMetadata().getId();
                if (depth != 0 && rootPin(id) == null) return false;
                if (depth != 0 && "fabricloader".equals(id)
                        && (depth != 1 || !"mixinextras".equals(mod.getMetadata().getId())
                        || !"0.5.5".equals(mod.getMetadata().getVersion().getFriendlyString()))) return false;
                ModContainer existing = roots.putIfAbsent(id, root);
                if (existing != null) { if (existing != root) return false; continue; }
                String version = root.getMetadata().getVersion().getFriendlyString();
                if ("java".equals(id)) {
                    if (!("8".equals(version) || "25".equals(version))) return false;
                } else if ("gore_client".equals(id)) {
                    if (!"0.1.7".equals(version) || archive(root) == null) return false;
                } else if ("minecraft".equals(id)) {
                    if (!"1.8.9".equals(version) || !gameMatches(archive(root))) return false;
                } else {
                    String pin = rootPin(id);
                    Path archive = archive(root);
                    if (pin == null || archive == null) return false;
                    try (InputStream input = Files.newInputStream(archive)) {
                        String actual = hash(input);
                        // 03 changes only terrain compile/section classes;
                        // all mixin class and configuration entries match 02.
                        if (!pin.equals(actual) && !("celeritas".equals(id)
                                && ("1d8ca57afc298c2cb0644a7e4d914f40b96ea0686a1bfea0e68e076ef7f64ff1".equals(actual) || "0bdaa58799a527e6fd7d6bb7c8f9c636fab025e09d2e53817a1cb8cf2fdd93ad".equals(actual)))) return false;
                    }
                }
            }
            return roots.containsKey("java") && roots.containsKey("minecraft")
                    && roots.containsKey("fabricloader") && roots.containsKey("gore_client");
        } catch (Exception | LinkageError failed) {
            return false;
        }
    }

    private static Path archive(ModContainer mod) {
        ModOrigin origin = mod.getOrigin();
        if (origin.getKind() != ModOrigin.Kind.PATH || origin.getPaths().size() != 1) return null;
        Path path = origin.getPaths().get(0);
        return Files.isRegularFile(path) ? path : null;
    }

    private static boolean gameMatches(Path archive) throws Exception {
        if (archive == null) return false;
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            for (String[] pin : GAME) {
                ZipEntry entry = zip.getEntry("net/minecraft/unmapped/" + pin[0] + ".class");
                if (entry == null) return false;
                try (InputStream input = zip.getInputStream(entry)) {
                    if (!pin[1].equals(hash(input))) return false;
                }
            }
        }
        return true;
    }

    private static String hash(InputStream input) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[8192];
        for (int size; (size = input.read(buffer)) != -1;) digest.update(buffer, 0, size);
        StringBuilder result = new StringBuilder(64);
        for (byte b : digest.digest()) result.append(Character.forDigit((b & 255) >>> 4, 16))
                .append(Character.forDigit(b & 15, 16));
        return result.toString();
    }
}
