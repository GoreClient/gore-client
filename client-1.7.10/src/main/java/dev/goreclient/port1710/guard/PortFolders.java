package dev.goreclient.port1710.guard;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.List;

/** No migration or fallback to a shared game directory. No writes at preLaunch. */
public final class PortFolders {
    private static final List<String> CONFIGS = Arrays.asList("hud.properties", "studio.properties", "waypoints.tsv", "cape.txt", "cosmetics-visibility.txt", "cosmetics-audience.txt",
        "packs-1.properties", "packs-2.properties", "packs-3.properties", "packs-4.properties",
        "toggle-sprint.txt", "chat-filters.properties", "performance.properties",
        "party-blocks.txt", "team-marks.txt");
    private static final List<String> GAME_PATHS = Arrays.asList("config", "mods", "logs", "saves", "resourcepacks",
        "screenshots", "server-resource-packs", "crash-reports", "options.txt", "servers.dat");
    private static volatile PortFolders active;
    private final Path game;

    PortFolders(Path base, Path cwd, Path loaderGame, String version, String loader) throws IOException {
        if (!"1.7.10".equals(version) || !"0.19.5".equals(loader))
            throw new IOException("Wrong game or loader for the 1.7.10 port");
        game = base.toAbsolutePath().normalize().resolve("runtime/instances/gore-1710/game");
        requireRoot(cwd);
        requireRoot(loaderGame);
        for (String entry : GAME_PATHS) clean(game.resolve(entry), false);
        clean(game.resolve("config/gore-1710"), false);
        for (String file : CONFIGS) path(file);
    }

    static synchronized void arm(PortFolders folders) {
        if (active != null) throw new IllegalStateException("Port already initialized");
        active = folders;
    }

    private static PortFolders active() {
        PortFolders found = active;
        if (found == null) throw new IllegalStateException("Gore 1.7.10 launch guard not armed");
        return found;
    }

    public static Path config(String name) {
        try { return active().path(name); }
        catch (IOException e) { throw new IllegalStateException("Refusing a non-isolated config", e); }
    }

    public static void requireGame(Path supplied) {
        try { active().requireRoot(supplied); }
        catch (IOException e) { throw new IllegalStateException("Game directory mismatch", e); }
    }

    void requireRoot(Path proposed) throws IOException {
        if (proposed == null || !game.equals(proposed.toAbsolutePath().normalize()) || !game.equals(proposed.toRealPath()))
            throw new IOException("Expected an explicitly provisioned, isolated Gore 1.7.10 game directory");
        clean(game, true);
    }

    Path path(String name) throws IOException {
        if (!CONFIGS.contains(name) && (name == null || !name.matches("public-cape-[0-9a-f]{32}[.]txt"))) throw new IOException("Invalid config path");
        Path file = game.resolve("config/gore-1710").resolve(name);
        clean(file, false);
        return file;
    }

    private static void clean(Path target, boolean mustExist) throws IOException {
        Path part = target.getRoot();
        for (Path segment : target) {
            part = part.resolve(segment);
            BasicFileAttributes attrs;
            try { attrs = Files.readAttributes(part, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS); }
            catch (NoSuchFileException missing) {
                if (mustExist) throw missing;
                return;
            }
            if (attrs.isSymbolicLink() || attrs.isOther() || !part.toRealPath().equals(part)
                    || (!part.equals(target) && !attrs.isDirectory())
                    || (mustExist && !attrs.isDirectory())
                    || (CONFIGS.contains(part.getFileName().toString()) && !attrs.isRegularFile()))
                throw new IOException("Unsupported alias, redirected directory or non-file in port path");
        }
    }
}
