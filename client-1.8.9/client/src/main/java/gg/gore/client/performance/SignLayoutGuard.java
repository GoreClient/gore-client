package gg.gore.client.performance;

import gg.gore.client.performance.p05.P05StackGuard;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.minecraft.client.render.TextRenderUtils;
import net.minecraft.client.render.block.entity.SignRenderer;

/** The sign-specific boundary supplements the existing exact archive and font guard. */
public final class SignLayoutGuard {
    private SignLayoutGuard() {}

    private static final String[][] GAME = {
            {"C_64763561", "a22bdacae1a3496bde39c2c312c4049125168e09cd94361137f91a9d5ba28d65"}, // SignRenderer
            {"C_76333330", "8cfbc96455cb9b4e48786a4c57cd40feaef1e4b335a8579d25711448e6291ad9"}, // TextRenderUtils
            {"C_22460678", "f88c3ad7a78d79a3b173534f4d24de32a93fb84d2797f0fe82db57a296aaadae"}, // SignBlockEntity
            {"C_69136080", "5d94899387acba379da622042b2c0d3bd52c5b59cda07c80d480e478cfdcc166"}, // LiteralText
            {"C_95231345", "d41b113ae950bb345384bc9349af649eb54bef046409fe25980322d56af7c508"}, // Text
            {"C_34533977", "eee0ef614f7307c57023fd757ae45de5fb5dd47e3f6d57565f72e646ae6cad3a"}, // BaseText
            {"C_34533977$17829403", "be8d90b8f3696d7cdd63d376b191aebf410a5da7bf039dd9cd25bf8ab9de730d"},
            {"C_34533977$55134917", "5ddcfbf69e60f6e3a91f9bc554613239f8d9d2a1f1bcc0e24af36bb9636db745"},
            {"C_50927867", "99c0372bb31cbe091caecd4469bc3aeb06478fbe8164869b63ccc2299463f352"}, // Style
            {"C_50927867$33870608", "92d332112f4ef7b7b2172ad42fa87415175d86268b81d5e7c0e0d5a25bc99a26"},
            {"C_49122968", "d24533c8c91bc925031f18d7bb047663d9246e15a3a8ff5f35bbd2439fd0958e"} // Formatting
    };

    public static boolean allowed() { return Result.ALLOWED; }

    private static final class Result {
        static final boolean ALLOWED = inspect();
        private static boolean inspect() {
            try {
                if (!P05StackGuard.allowed()) return false;
                for (ModContainer mod : FabricLoader.getInstance().getAllMods()) {
                    if (!"minecraft".equals(mod.getMetadata().getId())) continue;
                    ModOrigin origin = mod.getOrigin();
                    if (origin.getKind() != ModOrigin.Kind.PATH || origin.getPaths().size() != 1) return false;
                    return gameMatches(origin.getPaths().get(0)) && transformedBoundaryClear();
                }
                return false;
            } catch (Exception | LinkageError unavailable) { return false; }
        }
    }

    private static boolean transformedBoundaryClear() {
        // Both vanilla owners have no dollar-named methods. Reject foreign injected
        // handlers at the two call sites even on an otherwise approved mod stack.
        for (Method method : SignRenderer.class.getDeclaredMethods()) {
            String name = method.getName();
            if (name.indexOf('$') >= 0 && !name.endsWith("gore$signWrap")
                    && !name.endsWith("gore$signFormatted")) return false;
        }
        for (Method method : TextRenderUtils.class.getDeclaredMethods()) {
            if (method.getName().indexOf('$') >= 0) return false;
        }
        return true;
    }

    public static boolean gameMatches(Path file) throws Exception {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            for (String[] pin : GAME) {
                ZipEntry entry = zip.getEntry("net/minecraft/unmapped/" + pin[0] + ".class");
                if (entry == null) return false;
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                try (InputStream in = zip.getInputStream(entry)) {
                    byte[] bytes = new byte[8192];
                    for (int n; (n = in.read(bytes)) != -1;) digest.update(bytes, 0, n);
                }
                StringBuilder hex = new StringBuilder(64);
                for (byte b : digest.digest()) hex.append(Character.forDigit((b & 255) >>> 4, 16))
                        .append(Character.forDigit(b & 15, 16));
                if (!pin[1].equals(hex.toString())) return false;
            }
            return true;
        }
    }
}
