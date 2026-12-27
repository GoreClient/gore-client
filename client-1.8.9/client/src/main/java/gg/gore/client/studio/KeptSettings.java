package gg.gore.client.studio;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Keeps a settings file that could not be read, so that saving defaults later never destroys it. */
public final class KeptSettings {
    @FunctionalInterface
    public interface Read { void run() throws IOException; }

    private final Path file;
    private boolean unread;

    public KeptSettings(Path file) { this.file = file.toAbsolutePath(); }

    /** Tries again for a moment when another program holds the file. */
    public void read(Read read) throws IOException {
        for (int attempt = 0; ; attempt++) {
            try {
                read.run();
                unread = false;
                return;
            } catch (FileSystemException busy) {
                if (attempt == 3) { unread = true; throw busy; }
            } catch (IOException | IllegalArgumentException broken) {
                unread = true;
                throw broken;
            }
            try { Thread.sleep(40); }
            catch (InterruptedException stopped) { Thread.currentThread().interrupt(); unread = true; throw new IOException(stopped); }
        }
    }

    /** Call before every save. If the copy cannot be made the save must fail too. */
    public void beforeSave() throws IOException {
        if (!unread) return;
        if (Files.exists(file)) {
            Path copy = file.resolveSibling(file.getFileName() + "." + System.currentTimeMillis() + ".bak");
            Files.copy(file, copy, StandardCopyOption.COPY_ATTRIBUTES);
            System.err.println("Gore: kept the unreadable settings as " + copy.getFileName());
        }
        unread = false;
    }
}
