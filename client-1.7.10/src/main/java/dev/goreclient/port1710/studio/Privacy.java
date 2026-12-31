package dev.goreclient.port1710.studio;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;

/** What the player allows us to send. The launcher asks first and writes the same two files; Support info has its own. */
public final class Privacy {
    private static final Path ONLINE = Paths.get("config", "gore-online.txt"), COUNT = Paths.get("config", "gore-count.txt");
    private static volatile boolean online = !"off".equals(CapePreferences.read(ONLINE)), count = !"off".equals(CapePreferences.read(COUNT));

    private Privacy() {}

    /** Capes and badges: other Gore players see us, and we see them. */
    public static boolean online() { return online; }
    /** Being part of the player count on goreclient.com/stats. */
    public static boolean counted() { return count; }

    /** @return false when it could not be saved. It counts until the game closes all the same. */
    public static boolean online(boolean on) { online = on; GoreCloudCosmetics.sharingChanged(); return write(ONLINE, on); }
    public static boolean counted(boolean on) { count = on; return write(COUNT, on); }

    private static boolean write(Path file, boolean on) {
        try { CapePreferences.write(file, on ? "on" : "off"); return true; }
        catch (IOException | SecurityException failure) { return false; }
    }
}
