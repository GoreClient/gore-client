package gg.gore.client.studio;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.texture.DynamicTexture;
import net.minecraft.resource.Identifier;

/** One first-use read per instance run. No network, account, public texture or peer state. */
final class LocalPhotoCape {
    private static final Path CONFIG = Paths.get("config");
    private static final Path FILE = CONFIG.resolve("gore-photo-cape.png");
    private static final String LOADING = "Loading";
    private static final String MISSING = "No local photo";
    private static final String INVALID = "Invalid PNG";
    private static final String UNAVAILABLE = "Unavailable";
    private static final String LOCAL = "Local only";
    // Only the main client thread mutates these two members.
    private static boolean started;
    private static Identifier texture;
    // The worker publishes exactly one bounded image or a short generic status.
    private static volatile Outcome outcome;

    private static final class Outcome {
        final BufferedImage image;
        final String state;
        Outcome(BufferedImage image, String state) { this.image = image; this.state = state; }
    }

    static Identifier texture(Minecraft game) {
        if (game == null || !game.isOnSameThread()) return null;
        if (!started) {
            started = true;
            try {
                Thread reader = new Thread(LocalPhotoCape::read, "Gore local cape reader");
                reader.setDaemon(true);
                reader.start();
            } catch (SecurityException ignored) {
                outcome = new Outcome(null, UNAVAILABLE);
            }
        }
        Outcome ready = outcome;
        if (texture == null && ready != null && ready.image != null) {
            try {
                texture = game.getTextureManager().register("gore_photo_local", new DynamicTexture(ready.image));
                outcome = new Outcome(null, texture == null ? UNAVAILABLE : LOCAL);
            } catch (RuntimeException ignored) {
                outcome = new Outcome(null, UNAVAILABLE);
            }
        }
        return texture;
    }

    static String status() {
        Outcome latest = outcome;
        return latest == null ? LOADING : latest.state;
    }

    private static void read() {
        try {
            if (Files.notExists(FILE, LinkOption.NOFOLLOW_LINKS)) {
                outcome = new Outcome(null, MISSING);
                return;
            }
            // The folder must be this instance's ordinary config directory, not a symlink or
            // alternate resource path. Never echo a user path or image metadata.
            Path gameDir = Paths.get("").toAbsolutePath().normalize().toRealPath();
            if (!Files.isDirectory(CONFIG, LinkOption.NOFOLLOW_LINKS)
                    || !CONFIG.toRealPath().equals(gameDir.resolve("config"))) {
                outcome = new Outcome(null, UNAVAILABLE);
                return;
            }
            outcome = new Outcome(LocalCapeAtlas.load(FILE), LOADING);
        } catch (IOException | SecurityException | IllegalArgumentException ignored) {
            outcome = new Outcome(null, INVALID);
        }
    }

    private LocalPhotoCape() {}
}
