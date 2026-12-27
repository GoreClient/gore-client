package gg.gore.client.performance;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.metadata.ModOrigin;

/** Only the audited Standard and checkpoint-04 Full item boundaries. */
public final class WholeItemModelStackGuard {
    private WholeItemModelStackGuard() {}
    private static final String FULL_RENDERER = "0bdaa58799a527e6fd7d6bb7c8f9c636fab025e09d2e53817a1cb8cf2fdd93ad";
    private static final String[][] PINS = {
        {"C_98888256","7a7527febf0b20f46065659f3a30ba10c014279c48ea01baf3f91b17843931a8"},
        {"C_88708284","08871e50192f2f7360c9ea78803f1fbac4b9e8c7aa0fa3bd26f6f085e0ebe050"},
        {"C_64104387","1f8297397315884c08e041545b3272d536b676bd45258227e421562d43ba3d3f"},
        {"C_50456764","7a41e6072a1cad8842bd879fa55987890b601c5b49e34b22bc4456d9153504d6"},
        {"C_16776552","afebba615a50bb9999d8c87e5d34e4fcb09435cf896540b1fc607f43f63feaa9"},
        {"C_71827890","d7fe9057e0a465406390953bfa7e346acda57e4be487bc746ac2b871b45f7ea5"},
        {"C_76154632","de8d332b257a802037738954a2b2603d8a1693e7b47fc906d87ef10e56a62098"},
        {"C_71678438","1fa8813427e6fcc32f7aec3435478826b0b84b0ce6096ee6cbaca5acfb3eb22b"},
        {"C_05705211","13311b1ea870c754992b9b1eda59f26e4ee9d9b45a905aca74831b9d2b02d817"},
        {"C_23967558","c91aa7fe1ba0a94ea2b38ddb3fbd683143e54cb4d2b3be101acac1d8c54093a5"}
    };
    private static final class Result {
        static final boolean ALLOWED = inspect();
    }
    public static boolean allowed() { return Result.ALLOWED; }
    private static Path origin(String id) {
        ModOrigin origin = FabricLoader.getInstance().getModContainer(id).get().getOrigin();
        if (origin.getKind() != ModOrigin.Kind.PATH || origin.getPaths().size() != 1) return null;
        Path p = origin.getPaths().get(0);
        return Files.isRegularFile(p) ? p : null;
    }
    private static boolean inspect() {
        try {
            // Inherited exact mod roots/nested module and buffer-boundary verification,
            // plus BasicBakedModel/Direction/Tesselator raw game pins.
            if (!GuiIconStackGuard.allowed()) return false;
            FabricLoader loader = FabricLoader.getInstance();
            int size = loader.getAllMods().size();
            if (size == 51) {
                Path renderer = origin("celeritas");
                if (renderer == null) return false;
                try (InputStream in = Files.newInputStream(renderer)) {
                    if (!FULL_RENDERER.equals(digest(in))) return false;
                }
            } else if (size != 5) return false;
            Path game = origin("minecraft");
            if (game == null) return false;
            try (ZipFile zip = new ZipFile(game.toFile())) {
                for (String[] pin : PINS) {
                    ZipEntry e = zip.getEntry("net/minecraft/unmapped/" + pin[0] + ".class");
                    if (e == null) return false;
                    try (InputStream in = zip.getInputStream(e)) {
                        if (!pin[1].equals(digest(in))) return false;
                    }
                }
            }
            return true;
        } catch (Exception | LinkageError unavailable) { return false; }
    }
    private static String digest(InputStream in) throws Exception {
        MessageDigest d = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[32768];
        for (int n; (n = in.read(buffer)) != -1;) d.update(buffer, 0, n);
        StringBuilder hex = new StringBuilder(64);
        for (byte b : d.digest()) hex.append(Character.forDigit((b >>> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
        return hex.toString();
    }
}
