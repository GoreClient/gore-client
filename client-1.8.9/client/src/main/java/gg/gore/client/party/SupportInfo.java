package gg.gore.client.party;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import gg.gore.client.studio.GoreCloudCosmetics;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.DisplayMode;
import org.lwjgl.opengl.GL11;

/**
 * What Gore's staff can look up when a player asks for help: versions, PC specs, video settings and the last crash. Sent once
 * per start, and only after the player has seen the notice about it. Off means off: the service then deletes what it had.
 */
public final class SupportInfo {
    private static final String ADDRESS = System.getProperty("gore.player.url", "https://party.goreclient.com/v1/player"), GAME = "1.8.9";
    private static final Path FILE = Paths.get("config", "gore-support.txt");
    private static final long SECOND = 1_000_000_000L, CRASH_AGE = 14L * 24 * 3600 * 1000;
    /** Nothing yet, "on", "off", or "forget": switched off, but the service has not deleted the old info yet. */
    private static String choice = read();
    private static boolean done, busy;
    private static int tries;
    private static long next;
    private static volatile int answer = -1;

    private SupportInfo() {}

    /** The notice has to come first. */
    public static boolean asks() { return choice.isEmpty(); }
    public static boolean on() { return choice.equals("on"); }
    /** Something to send, to delete or still to ask. */
    public static boolean wanted() { return !choice.equals("off"); }

    /** @return false when the choice could not be saved. It counts until the game closes all the same. */
    public static boolean choose(boolean on) {
        String was = choice;
        choice = on ? "on" : was.isEmpty() ? "off" : "forget";
        done = false; tries = 0; next = 0;
        return write(choice);
    }

    public static void tick(Minecraft game) {
        int code = answer;
        if (code >= 0) {
            answer = -1; busy = false;
            if (code == 204) {
                done = true;
                if (choice.equals("forget") && sent.equals("forget")) { choice = "off"; write(choice); }
                else if (!choice.equals(sent)) done = false;   // changed while it was on its way
            }
            else if (code == 0 || code == 409 || code == 429 || code >= 500) next = System.nanoTime() + (20L << Math.min(tries, 5)) * SECOND;
            else done = true;
        }
        if (done || busy || tries > 6 || !on() && !choice.equals("forget")) return;
        PartyPass pass = GoreCloudCosmetics.partyPass();
        if (pass == null || !pass.valid() || next != 0 && System.nanoTime() - next < 0) return;
        busy = true; tries++;
        sent = choice;
        JsonObject body = new JsonObject();
        if (on()) screen(game, body); else body.addProperty("off", true);
        boolean full = on();
        Thread t = new Thread(() -> {
            int result = 0;
            try {
                if (full) machine(body);
                result = post(pass, body.toString().getBytes(StandardCharsets.UTF_8));
            } catch (Exception failure) { /* No player data in the log. */ }
            answer = result;
        }, "Gore support info");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }
    private static String sent = "";

    static int post(PartyPass pass, byte[] body) throws Exception {
        URL url = new URL(ADDRESS);
        if (!"https".equals(url.getProtocol()) && !("http".equals(url.getProtocol()) && "127.0.0.1".equals(url.getHost()))) return 400;
        StringBuilder hash = new StringBuilder(64);
        for (byte b : MessageDigest.getInstance("SHA-256").digest(body)) hash.append(Character.forDigit(b >> 4 & 15, 16)).append(Character.forDigit(b & 15, 16));
        long stamp = System.currentTimeMillis() / 1000L;
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        try {
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(8000); c.setReadTimeout(8000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(body.length);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("User-Agent", "GoreClient (Java; support)");
            c.setRequestProperty("X-Gore-Party", pass.header());
            c.setRequestProperty("X-Gore-Stamp", Long.toString(stamp));
            c.setRequestProperty("X-Gore-Sign", pass.signText("gore:player:v1:" + pass.id + ":" + stamp + ":" + hash));
            try (OutputStream out = c.getOutputStream()) { out.write(body); }
            return c.getResponseCode();
        } finally { c.disconnect(); }
    }

    /** What only the game thread can read. */
    private static void screen(Minecraft game, JsonObject o) {
        o.addProperty("game", GAME);
        text(o, "gore", System.getProperty("gore.release"));
        boolean vulkan = Boolean.getBoolean("gore.vulkan");
        o.addProperty("engine", vulkan ? "Vulkan" : "OpenGL");
        String failed = System.getProperty("gore.vulkan.failed");
        if (failed != null) text(o, "engineNote", scrub(failed));
        text(o, "gpu", GL11.glGetString(GL11.GL_RENDERER));
        text(o, "driver", GL11.glGetString(GL11.GL_VERSION));
        try {
            DisplayMode desk = Display.getDesktopDisplayMode();
            if (desk != null) o.addProperty("screen", desk.getWidth() + " x " + desk.getHeight() + (desk.getFrequency() > 0 ? ", " + desk.getFrequency() + " Hz" : ""));
            o.addProperty("window", Display.getWidth() + " x " + Display.getHeight());
        } catch (RuntimeException unknown) { /* A test window has none. */ }
        if (game.options == null) return;
        JsonObject s = new JsonObject();
        s.addProperty("renderDistance", game.options.viewDistance + " chunks");
        s.addProperty("graphics", game.options.fancyGraphics ? "Fancy" : "Fast");
        s.addProperty("fpsLimit", game.options.fpsLimit >= 260 ? "Unlimited" : String.valueOf(game.options.fpsLimit));
        s.addProperty("vsync", yes(game.options.vsync));
        s.addProperty("fullscreen", yes(game.options.fullscreen));
        s.addProperty("smoothLighting", pick(game.options.ambientOcclusion, "Off", "Minimum", "Maximum"));
        s.addProperty("clouds", pick(game.options.cloudRenderMode, "Off", "Fast", "Fancy"));
        s.addProperty("particles", pick(game.options.particles, "All", "Decreased", "Minimal"));
        s.addProperty("guiScale", pick(game.options.guiScale, "Auto", "Small", "Normal", "Large"));
        List<?> packs = game.options.resourcePacks;
        s.addProperty("pack", packs == null || packs.isEmpty() ? "Default" : strip(String.valueOf(packs.get(packs.size() - 1))) + (packs.size() > 1 ? " and " + (packs.size() - 1) + " more" : ""));
        o.add("settings", s);
    }

    /** The slower part, on its own thread. */
    private static void machine(JsonObject o) {
        text(o, "java", System.getProperty("java.version") + " (" + System.getProperty("java.vendor") + ")");
        o.addProperty("threads", Runtime.getRuntime().availableProcessors());
        o.addProperty("memory", Runtime.getRuntime().maxMemory() >> 20);
        try {
            Object ram = Class.forName("com.sun.management.OperatingSystemMXBean").getMethod("getTotalPhysicalMemorySize")
                .invoke(java.lang.management.ManagementFactory.getOperatingSystemMXBean());
            o.addProperty("ram", ((Number) ram).longValue() >> 20);
        } catch (Exception | LinkageError unknown) { /* Left out. */ }
        text(o, "cpu", registry("HKLM\\HARDWARE\\DESCRIPTION\\System\\CentralProcessor\\0", "ProcessorNameString"));
        String build = registry("HKLM\\SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion", "DisplayVersion"),
            number = registry("HKLM\\SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion", "CurrentBuild");
        text(o, "os", System.getProperty("os.name") + (build == null ? "" : " " + build) + (number == null ? "" : " (build " + number + ")"));
        JsonArray mods = new JsonArray();
        boolean own = false;
        String staged = System.getProperty("fabric.modsFolder");
        Path folder = staged == null ? null : Paths.get(staged).toAbsolutePath();
        for (ModContainer mod : FabricLoader.getInstance().getAllMods()) {
            ModOrigin origin = mod.getOrigin();
            if (origin.getKind() != ModOrigin.Kind.PATH) continue;
            for (Path path : origin.getPaths()) {
                Path file = path.toAbsolutePath();
                // The launcher hands over the player's own mods this way. The rest is ours.
                if (!(folder != null ? file.startsWith(folder) : file.getFileName().toString().startsWith("gore-once-")) || mod.getMetadata().getId().startsWith("gore")) continue;
                own = true;
                mods.add(new JsonPrimitive(cut(mod.getMetadata().getName() + " " + mod.getMetadata().getVersion().getFriendlyString(), 80)));
                break;
            }
        }
        o.addProperty("custom", own);
        o.add("mods", mods);
        crash(o);
    }

    /** One value of Windows' own list of hardware and version. Null when it is not there. */
    private static String registry(String key, String name) {
        String root = System.getenv("SystemRoot");
        if (root == null) return null;
        Process p = null;
        try {
            p = new ProcessBuilder(root + "\\System32\\reg.exe", "query", key, "/v", name).redirectErrorStream(true).start();
            p.getOutputStream().close();
            byte[] all = new byte[4096];
            int n = 0;
            try (InputStream in = p.getInputStream()) { for (int k; n < all.length && (k = in.read(all, n, all.length - n)) > 0; ) n += k; }
            Matcher m = Pattern.compile("REG_SZ\\s+(.+)").matcher(new String(all, 0, n, StandardCharsets.ISO_8859_1));
            return m.find() ? m.group(1).trim() : null;
        } catch (IOException | RuntimeException unknown) { return null; }
        finally { if (p != null) p.destroy(); }
    }

    /** The newest crash report of this version, without the part that names the world and the players in it. */
    private static void crash(JsonObject o) {
        File[] files = new File("crash-reports").listFiles((dir, name) -> name.startsWith("crash-") && name.endsWith(".txt"));
        File newest = null;
        if (files != null) for (File f : files) if (newest == null || f.lastModified() > newest.lastModified()) newest = f;
        if (newest == null || System.currentTimeMillis() - newest.lastModified() > CRASH_AGE || newest.length() > 4_000_000) return;
        try {
            String text = new String(Files.readAllBytes(newest.toPath()), StandardCharsets.UTF_8);
            int end = text.indexOf("A detailed walkthrough");
            JsonObject c = new JsonObject();
            c.addProperty("at", newest.lastModified());
            c.addProperty("text", cut(scrub(end < 0 ? text : text.substring(0, end)).replace("\r", "").trim(), 6000));
            o.add("crash", c);
        } catch (IOException | RuntimeException unreadable) { /* Left out. */ }
    }

    /** Takes out Windows user names, mail and server addresses. The service does the same once more. */
    static String scrub(String s) {
        return s.replaceAll("(?i)([\\\\/]+(?:Users|home|Documents and Settings)[\\\\/]+)[^\\\\/\\r\\n:*?\"<>|]+", "$1***")
            .replaceAll("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+", "[email]")
            .replaceAll("\\beyJ[\\w-]{10,}(?:\\.[\\w-]+)*", "[secret]").replaceAll("(?i)\\b[0-9a-f]{32,}\\b", "[code]")
            .replaceAll("(?<![\\w.])(?:\\d{1,3}\\.){3}\\d{1,3}(?::\\d{1,5})?(?![\\w.])", "[address]")
            .replaceAll("(UnknownHostException: )\\S+", "$1[server]");
    }

    private static void text(JsonObject o, String key, String value) { if (value != null && !value.trim().isEmpty()) o.addProperty(key, cut(value.trim(), 200)); }
    private static String cut(String s, int most) { return s.length() <= most ? s : s.substring(0, most); }
    private static String strip(String s) { return cut(s.replaceAll("\u00a7.", "").trim(), 40); }
    private static String yes(boolean on) { return on ? "On" : "Off"; }
    private static String pick(int i, String... names) { return i >= 0 && i < names.length ? names[i] : String.valueOf(i); }

    private static String read() {
        try {
            if (!Files.isRegularFile(FILE) || Files.size(FILE) > 32) return "";
            String s = new String(Files.readAllBytes(FILE), StandardCharsets.US_ASCII).trim();
            return s.equals("on") || s.equals("off") || s.equals("forget") ? s : "";
        } catch (IOException | RuntimeException unreadable) { return ""; }
    }
    private static boolean write(String value) {
        try {
            Files.createDirectories(FILE.getParent());
            Path fresh = FILE.resolveSibling("gore-support.tmp");
            Files.write(fresh, (value + "\n").getBytes(StandardCharsets.US_ASCII));
            Files.move(fresh, FILE, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException | RuntimeException failure) { return false; }
    }
}
