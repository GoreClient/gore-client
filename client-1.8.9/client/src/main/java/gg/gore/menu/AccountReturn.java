package gg.gore.menu;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.regex.Pattern;

/**
 * A one-shot signal to show the existing launcher Accounts page after a clean exit.
 * No account IDs, account lists, auth data, processes or profile mutations here.
 * Only call on a title-screen click, never from the frame loop.
 */
public final class AccountReturn {
    private static final String ENV = "GORE_RETURN_TO_ACCOUNTS";
    private static final Pattern NAME = Pattern.compile("gore-menu-[A-Za-z0-9]{24}");

    private AccountReturn() {}

    public static boolean available() {
        return signal(false);
    }

    /** The caller must get explicit confirmation, then quit normally only on true. */
    public static boolean request() {
        return signal(true);
    }

    private static boolean signal(boolean request) {
        try {
            String raw = System.getenv(ENV);
            if (raw == null || raw.length() > 4096) return false;
            return signalIn(Paths.get(raw), request);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    static boolean signalIn(Path dir, boolean request) {
        try {
            if (!dir.isAbsolute() || !dir.equals(dir.normalize()) ||
                    dir.getFileName() == null || !NAME.matcher(dir.getFileName().toString()).matches())
                return false;
            Path logs = dir.getParent();
            if (logs == null || logs.getFileName() == null ||
                    !"launcher-logs".equals(logs.getFileName().toString())) return false;
            if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS) ||
                    !Files.isDirectory(logs, LinkOption.NOFOLLOW_LINKS) ||
                    !dir.equals(dir.toRealPath())) return false;
            BasicFileAttributes armed = Files.readAttributes(dir.resolve("armed"),
                    BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!armed.isRegularFile() || armed.size() != 0L) return false;
            Path cue = dir.resolve("open-accounts");
            if (!Files.notExists(cue, LinkOption.NOFOLLOW_LINKS)) return false;
            if (request) Files.createFile(cue); // CREATE_NEW only; never edit an existing file.
            return true;
        } catch (IOException | RuntimeException unavailable) {
            return false;
        }
    }
}
