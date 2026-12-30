package dev.goreclient.port1710.studio;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.texture.DynamicTexture;
import net.minecraft.client.render.texture.TextureManager;
import net.minecraft.client.resource.Identifier;

/**
 * The capes people bought from OptiFine, from OptiFine's own server, asked for by player name when somebody is first seen. All
 * but the download happens on the game's thread.
 */
public final class OptifineCapes {
    private static final String PLACE = "http://s.optifine.net/capes/";
    private static final int MOST = 400, BYTES = 2 << 20;
    private static final long AGAIN = TimeUnit.MINUTES.toNanos(10);

    private static final class Cape {
        final String name;
        Identifier picture;
        TextureManager owner;
        boolean waiting = true;
        long again;
        Cape(String name) { this.name = name; }
    }
    private static final class Answer {
        final Cape cape; final BufferedImage picture; final boolean failed;
        Answer(Cape cape, BufferedImage picture, boolean failed) { this.cape = cape; this.picture = picture; this.failed = failed; }
    }
    private static final Map<String, Cape> KNOWN = new LinkedHashMap<>(64, .75F, true);
    private static final Queue<Answer> ANSWERS = new ConcurrentLinkedQueue<>();
    private static final ThreadPoolExecutor LINE = new ThreadPoolExecutor(2, 2, 20, TimeUnit.SECONDS, new LinkedBlockingQueue<>(256), job -> {
        Thread thread = new Thread(job, "Gore OptiFine capes");
        thread.setDaemon(true);
        return thread;
    });
    static { LINE.allowCoreThreadTimeOut(true); }

    private OptifineCapes() {}

    /** Null while it is not here yet, and for everybody without one. */
    public static Identifier of(UUID id, String name) {
        // Characters of the server have no account and so no cape.
        if (!StudioConfig.Mod.OPTIFINE_CAPES.enabled || id == null || id.version() != 4 || !real(name)) return null;
        return named(name);
    }

    static boolean real(String name) {
        if (name == null || name.isEmpty() || name.length() > 16) return false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_')) return false;
        }
        return true;
    }

    private static Identifier named(String name) {
        Cape cape = KNOWN.get(name);
        if (cape == null) KNOWN.put(name, cape = new Cape(name));
        else {
            if (cape.waiting || cape.again == 0 || System.nanoTime() - cape.again < 0) {
                return cape.picture != null && cape.owner == Minecraft.getInstance().getTextureManager() ? cape.picture : null;
            }
            cape.waiting = true;
        }
        Cape asked = cape;
        try { LINE.execute(() -> ANSWERS.add(fetch(asked))); }
        catch (java.util.concurrent.RejectedExecutionException busy) { cape.waiting = false; cape.again = System.nanoTime() + TimeUnit.SECONDS.toNanos(5); }
        return null;
    }

    public static void tick(Minecraft game) {
        TextureManager manager = game.getTextureManager();
        for (int i = 0; i < 2; i++) {
            Answer answer = ANSWERS.poll();
            if (answer == null) break;
            Cape cape = answer.cape;
            cape.waiting = false;
            cape.again = answer.failed ? System.nanoTime() + AGAIN : 0;
            if (answer.picture == null || KNOWN.get(cape.name) != cape) continue;
            Identifier key = new Identifier("goreclient", "optifine/" + cape.name.toLowerCase(Locale.ROOT));
            if (manager.register(key, new DynamicTexture(answer.picture))) { cape.picture = key; cape.owner = manager; }
        }
        // The ones not seen for longest go first.
        for (Iterator<Cape> all = KNOWN.values().iterator(); KNOWN.size() > MOST && all.hasNext();) {
            Cape old = all.next();
            if (old.waiting) continue;
            all.remove();
            if (old.picture != null && old.owner == manager) manager.close(old.picture);
        }
    }

    private static Answer fetch(Cape cape) {
        HttpURLConnection line = null;
        try {
            line = (HttpURLConnection) new URL(PLACE + cape.name + ".png").openConnection();
            line.setInstanceFollowRedirects(false);
            line.setConnectTimeout(5000);
            line.setReadTimeout(5000);
            line.setRequestProperty("User-Agent", "GoreClient");
            int code = line.getResponseCode();
            if (code != 200) return new Answer(cape, null, code != 404);
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            try (InputStream in = line.getInputStream()) {
                byte[] part = new byte[8192];
                for (int n; (n = in.read(part)) > 0;) {
                    all.write(part, 0, n);
                    if (all.size() > BYTES) return new Answer(cape, null, false);
                }
            }
            return new Answer(cape, picture(all.toByteArray()), false);
        } catch (IOException | RuntimeException away) {
            return new Answer(cape, null, true);
        } finally { if (line != null) line.disconnect(); }
    }

    /** OptiFine cuts away what a cape does not use: 46 x 22, or several times that. The game wants 64 x 32. */
    static BufferedImage picture(byte[] png) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(png))) {
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("png");
            if (in == null || !readers.hasNext()) return null;
            ImageReader reader = readers.next();
            try {
                reader.setInput(in);
                int w = reader.getWidth(0), h = reader.getHeight(0), wide = 64, high = 32;
                if (w > 2048 || h > 1024) return null;
                while (wide < w || high < h) { wide *= 2; high *= 2; }
                BufferedImage from = reader.read(0), to = new BufferedImage(wide, high, BufferedImage.TYPE_INT_ARGB);
                to.setRGB(0, 0, w, h, from.getRGB(0, 0, w, h, null, 0, w), 0, w);
                return to;
            } finally { reader.dispose(); }
        }
    }
}
