package dev.goreclient.port1710.screenshot;

import java.awt.image.RenderedImage;
import java.io.IOException;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;
import java.util.UUID;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageOutputStream;

/** Private F2 window only. Named captures and non-Windows paths are untouched. */
final class ScreenshotFolder {
    private final Path directory;

    private ScreenshotFolder(Path directory) { this.directory = directory; }

    static ScreenshotFolder windowsDefault() throws IOException {
        if (!System.getProperty("os.name", "").startsWith("Windows")) return null;
        // Managed legacy keeps its own APPDATA/USERPROFILE. Only F2 receives the host path.
        String hostShotRoot = System.getenv("GORE_F2_HOST_ROAMING");
        String appData = hostShotRoot == null ? System.getenv("APPDATA") : hostShotRoot;
        String home = System.getProperty("user.home");
        if (appData == null || (hostShotRoot == null && home == null)) throw unsafe();
        Path roaming = Paths.get(appData);
        if (!roaming.isAbsolute() || !roaming.getRoot().toString().matches("[A-Za-z]:\\\\")
                || !roaming.equals(roaming.normalize())
                || !roaming.endsWith(Paths.get("AppData", "Roaming"))
                || (hostShotRoot == null && !roaming.equals(Paths.get(home).resolve("AppData").resolve("Roaming")))) throw unsafe();
        return in(roaming);
    }

    // The production entry point above supplies the one permitted base directory.
    static ScreenshotFolder in(Path roaming) throws IOException {
        checkChain(roaming);
        Path directory = roaming;
        for (String part : new String[]{".minecraft", "screenshots", "GoreClient"}) {
            checkChain(directory);
            directory = directory.resolve(part);
            try {
                Files.createDirectory(directory);
            } catch (FileAlreadyExistsException alreadyThere) {
                // Existing directories must pass the same canonical/no-link checks.
            }
            checkChain(directory);
        }
        return new ScreenshotFolder(directory);
    }

    Path checkedFile(String name) throws IOException {
        checkChain(directory);
        Path file = screenshotPath(name);
        if (!regular(file) || !file.toRealPath().equals(file)) throw unsafe();
        return file;
    }

    Path write(RenderedImage image, String original) throws IOException {
        screenshotPath(original); // Validate before creating anything.
        checkChain(directory);
        String stem = original.substring(0, original.length() - 4), token = UUID.randomUUID().toString();
        Path temp = directory.resolve(".gore-f2-" + token + ".tmp");
        BasicFileAttributes own = null;
        try {
            try (FileChannel out = FileChannel.open(temp, StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                checkChain(directory);
                own = Files.readAttributes(temp, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (!own.isRegularFile() || !temp.toRealPath().equals(temp)) throw unsafe();
                try (MemoryCacheImageOutputStream stream = new MemoryCacheImageOutputStream(Channels.newOutputStream(out))) {
                    if (!ImageIO.write(image, "png", stream)) throw new IOException("Screenshot PNG writer is unavailable");
                }
            }
            // A hard link publishes an already-complete PNG and fails if the filename
            // exists. ATOMIC_MOVE can overwrite an existing target on some providers.
            for (int attempt = 0; attempt < 256; attempt++) {
                String name = attempt == 0 ? original : stem + "_" + (attempt + 1) + ".png";
                Path target = screenshotPath(name);
                checkChain(directory);
                if (!ownsTemporary(temp, own)) throw unsafe();
                try {
                    Files.createLink(target, temp);
                } catch (FileAlreadyExistsException collision) {
                    continue;
                } catch (UnsupportedOperationException cannotPublish) {
                    throw new IOException("GoreClient screenshot folder must support same-volume hard links", cannotPublish);
                }
                if (!Files.isSameFile(checkedFile(name), temp)) throw unsafe();
                return target;
            }
            throw new IOException("GoreClient screenshot filenames for this second are already in use");
        } finally {
            // Recheck the canonical parent and available identity before cleanup.
            // Windows NIO may return no fileKey; the private random name, creation time
            // and canonical path are checked in that case.
            if (own != null) try {
                checkChain(directory);
                if (ownsTemporary(temp, own)) Files.deleteIfExists(temp);
            } catch (IOException | RuntimeException unsafeCleanup) {
                // A cleanup failure is not authorization to remove some other file.
            }
        }
    }

    private Path screenshotPath(String name) throws IOException {
        if (!name.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}_[0-9]{2}\\.[0-9]{2}\\.[0-9]{2}(_[0-9]{1,8})?\\.png"))
            throw unsafe();
        return directory.resolve(name);
    }

    private static boolean ownsTemporary(Path path, BasicFileAttributes own) throws IOException {
        BasicFileAttributes current = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        return current.isRegularFile() && Objects.equals(own.fileKey(), current.fileKey())
                && current.creationTime().equals(own.creationTime()) && path.toRealPath().equals(path);
    }

    private static boolean regular(Path path) throws IOException {
        return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isRegularFile();
    }

    private static void checkChain(Path path) throws IOException {
        if (!path.isAbsolute() || !path.equals(path.normalize())) throw unsafe();
        Path at = path.getRoot();
        for (Path name : path) {
            at = at.resolve(name);
            if (!Files.isDirectory(at, LinkOption.NOFOLLOW_LINKS) || !at.toRealPath().equals(at)) throw unsafe();
        }
    }

    private static IOException unsafe() { return new IOException("GoreClient screenshot folder is unavailable or redirected"); }
}
