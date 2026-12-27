package dev.goreclient.port1710.guard;

import java.io.IOException;
import java.nio.file.*;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

/** Second barrier only. A future isolated launcher must reject other classpaths and
 * profiles before starting Java; a mod cannot sandbox code already loaded by Knot. */
public final class GorePreLaunch implements PreLaunchEntrypoint {
    private static String version(FabricLoader loader, String id) {
        return loader.getModContainer(id).orElseThrow(() -> new IllegalStateException("Missing "+id))
            .getMetadata().getVersion().getFriendlyString();
    }
    public void onPreLaunch() {
        FabricLoader loader = FabricLoader.getInstance();
        if (!"1.7.10".equals(System.getProperty("fabric.gameVersion"))
                || !Boolean.getBoolean("fabric.fixPackageAccess") || loader.isDevelopmentEnvironment()
                || loader.isModLoaded("wiped_client") || loader.isModLoaded("gore_client"))
            throw new IllegalStateException("Expected isolated production 1.7.10 Ornithe Gen2 profile");
        for (String prop : new String[]{"fabric.addMods","fabric.modsFolder","fabric.gameJarPath",
                         "fabric.gameJarPath.client","fabric.configDir","fabric.gameJarPath.server"})
            if (System.getProperty(prop) != null) throw new IllegalStateException("No external paths: " + prop);
        Path root = Paths.get(System.getProperty("user.home"), "Desktop", "gore-client-1710");
        try {
            PortFolders.arm(new PortFolders(root, Paths.get(""), loader.getGameDir(),
                version(loader,"minecraft"), version(loader,"fabricloader")));
        } catch (IOException e) {
            throw new IllegalStateException("Not the isolated Gore 1.7.10 profile", e);
        }
    }
}
