package gg.gore.client.performance;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.metadata.ModOrigin;

/** Additional game classes used by the GUI-specific full-model path. */
public final class GuiIconStackGuard {
    private GuiIconStackGuard() {}
    private static final String[][] PINS = {
            {"C_25236929", "4d70f627370519cff75283f16ce5f2cb3682498b409107a5880a2bb4782b0585"},
            {"C_28786548", "f23bab844a50202a77943619463bab4aed36da47150be61e4ab6714ff7c4a6fa"},
            {"C_96603444", "3e1535f44354d963697fc5948816ed9b04281f99c1b7e17f822083083972e7bc"}
    };
    public static boolean allowed() {
        if (!ItemRunStackGuard.allowed()) return false;
        try {
            ModOrigin origin = FabricLoader.getInstance().getModContainer("minecraft").get().getOrigin();
            if (origin.getKind() != ModOrigin.Kind.PATH || origin.getPaths().size() != 1) return false;
            Path path = origin.getPaths().get(0);
            if (!Files.isRegularFile(path)) return false;
            try (ZipFile zip = new ZipFile(path.toFile())) {
                byte[] buffer = new byte[8192];
                for (String[] pin : PINS) {
                    ZipEntry entry = zip.getEntry("net/minecraft/unmapped/" + pin[0] + ".class");
                    if (entry == null) return false;
                    MessageDigest digest = MessageDigest.getInstance("SHA-256");
                    try (InputStream input = zip.getInputStream(entry)) {
                        int n;
                        while ((n = input.read(buffer)) != -1) digest.update(buffer, 0, n);
                    }
                    StringBuilder hex = new StringBuilder(64);
                    for (byte b : digest.digest()) {
                        hex.append(Character.forDigit((b >>> 4) & 15, 16));
                        hex.append(Character.forDigit(b & 15, 16));
                    }
                    if (!pin[1].equals(hex.toString())) return false;
                }
            }
            return true;
        } catch (Exception | LinkageError unavailable) {
            return false;
        }
    }
}
