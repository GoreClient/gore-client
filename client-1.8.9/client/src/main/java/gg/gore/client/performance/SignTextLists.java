package gg.gore.client.performance;

import gg.gore.client.hud.HudTextBatch;
import gg.gore.client.studio.MotionTrail;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.client.render.TextRenderUtils;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.text.Text;
import org.lwjgl.opengl.GL11;

/** One display list per sign holding its whole text block; rebuilt when a line object or the edited row changes. */
public final class SignTextLists {
    public static final boolean ENABLED = !"false".equals(System.getProperty("gore.performance.signLists"));
    private static Map<SignBlockEntity, Entry> CACHE = new WeakHashMap<>();
    private static Set<Entry> LIVE = new HashSet<>();
    private static ReferenceQueue<SignBlockEntity> DEAD = new ReferenceQueue<>();
    private static final TerrainLifetime LIFE = new TerrainLifetime(); // own independent instance
    private static final Text[] EMPTY = new Text[0];
    private static boolean retiring;
    private static final boolean DEBUG = Boolean.getBoolean("gore.debug.testSign");
    private static long calls, compiles, replays;

    private static final class Entry extends WeakReference<SignBlockEntity> {
        final int list = TextLines.ON ? -1 : GL11.glGenLists(1);
        /** With the Vulkan engine: the laid out lines, whose letters are ready corners there (see TextLines). */
        String[] ready;
        int[] left;
        Text[] lines = EMPTY;
        int row = Integer.MIN_VALUE;
        int fontGeneration;
        boolean unicode;
        boolean usable, compiled;

        Entry(SignBlockEntity sign) {
            super(sign, DEAD);
        }
    }

    private SignTextLists() {}

    /** Draws the sign's text from its cached list. Returns false if the caller must draw it the vanilla way. */
    public static boolean draw(SignBlockEntity sign, TextRenderer font) {
        if (!LIFE.onOwner() || retiring) return false;
        Object world = Minecraft.getInstance().world;
        if (world == null) return false;
        // A display-list ID is only meaningful in its recorded context. Never
        // replay or delete it after an in-frame context swap, even on this thread.
        Object token = MotionTrail.terrainGeneration(false);
        if (token == null) return false;
        if (LIFE.active()) {
            if (!LIFE.matches(world) || !LIFE.current(token)) return false;
        } else if (!LIFE.claim(world) || !LIFE.record(token)) return false;
        if (DEBUG && ++calls % 20000 == 0) System.out.println("event=gore_sign_lists calls=" + calls + " compiles=" + compiles + " replays=" + replays + " live=" + LIVE.size() + " glError=" + GL11.glGetError());
        Entry entry = CACHE.get(sign);
        if (entry == null) {
            entry = new Entry(sign);
            if (entry.list == 0) return false;
            CACHE.put(sign, entry);
            LIVE.add(entry);
        }
        if (!matches(entry, sign, font)) {
            entry.compiled = false;
            entry.lines = sign.lines.clone();
            entry.row = sign.currentRow;
            entry.fontGeneration = HudTextBatch.fontGeneration();
            entry.unicode = font.getUnicode();
            if (TextLines.ON) {
                entry.ready = new String[entry.lines.length];
                entry.left = new int[entry.lines.length];
                for (int j = 0; j < entry.lines.length; j++) {
                    if (entry.lines[j] == null) continue;
                    String s = line(entry.lines[j], font);
                    if (j == entry.row) s = "> " + s + " <";
                    entry.ready[j] = s;
                    entry.left[j] = -font.getWidth(s) / 2;
                }
            }
        }
        if (TextLines.ON) {
            String[] ready = entry.ready;
            for (int j = 0; j < ready.length; j++) if (ready[j] != null) font.draw(ready[j], entry.left[j], j * 10 - ready.length * 5, 0);
            return true;
        }
        if (entry.list == 0) return false;
        if (!entry.compiled) {
            entry.compiled = true;
            entry.usable = !changing(sign, font);
            // A list that is never played would swallow the letter pictures that were loaded while it was recorded.
            if (!entry.usable) {
                drawText(sign, font);
                resync();
                return true;
            }
            GlStateManager.bindTexture(0); // make the list record its own texture binds
            WorldShade.hold(true);
            GL11.glNewList(entry.list, GL11.GL_COMPILE); // compile-only lists let the driver optimise them
            try {
                drawText(sign, font);
            } catch (RuntimeException failure) {
                entry.usable = false;
                System.out.println("event=gore_sign_list_failed " + failure);
            } finally {
                GL11.glEndList();
                WorldShade.hold(false);
            }
            compiles++;
            if (!entry.usable) {
                resync();
                drawText(sign, font);
                resync();
                return true;
            }
            GL11.glCallList(entry.list);
            resync();
            return true;
        }
        if (!entry.usable) {
            drawText(sign, font);
            resync();
            return true;
        }
        GL11.glCallList(entry.list);
        replays++;
        resync();
        return true;
    }

    private static boolean matches(Entry entry, SignBlockEntity sign, TextRenderer font) {
        if (entry.fontGeneration != HudTextBatch.fontGeneration() || entry.unicode != font.getUnicode()
                || entry.row != sign.currentRow || entry.lines.length != sign.lines.length) return false;
        for (int i = 0; i < entry.lines.length; i++) if (entry.lines[i] != sign.lines[i]) return false;
        return true;
    }

    private static String line(Text text, TextRenderer font) {
        List<Text> wrapped = TextRenderUtils.wrapText(text, 90, font, false, true);
        return wrapped != null && !wrapped.isEmpty() ? wrapped.get(0).getFormattedString() : "";
    }

    /** Animated, or lines drawn without a texture (which the in-place vignette has to be told about). */
    private static boolean changing(SignBlockEntity sign, TextRenderer font) {
        for (Text text : sign.lines) {
            if (text == null) continue;
            String s = line(text, font);
            if (s.indexOf("§k") >= 0 || s.indexOf("§m") >= 0 || s.indexOf("§n") >= 0) return true;
        }
        return false;
    }

    /** Vanilla 1.8.9 sign text layout. */
    private static void drawText(SignBlockEntity sign, TextRenderer font) {
        Text[] lines = sign.lines;
        for (int j = 0; j < lines.length; j++) {
            if (lines[j] == null) continue;
            String s = line(lines[j], font);
            if (j == sign.currentRow) s = "> " + s + " <";
            font.draw(s, -font.getWidth(s) / 2, j * 10 - lines.length * 5, 0);
        }
    }

    /** The list changed texture and colour behind GlStateManager's cache: force both caches to the real state. */
    private static void resync() {
        GlStateManager.bindTexture(0);
        GlStateManager.color4f(-2f, -2f, -2f, -2f);
        GlStateManager.color4f(1f, 1f, 1f, 1f);
    }

    /** Also runs when a new world contains no signs or only a menu is drawn. */
    public static void onRenderBegin(Minecraft game) {
        if (!LIFE.active() || !LIFE.onOwner()) return;
        if (!LIFE.matches(game.world) || !RenderOptions.Feature.SIGN_LIST.enabled()) {
            retire();
            return;
        }
        Object generation = MotionTrail.terrainGeneration(false);
        if (generation != null && !LIFE.current(generation)) {
            retire();
            return;
        }
        // No full scan on the hot draw path. Poll without waiting; cap the
        // cleanup burst after a GC. Old queued entries cannot delete recycled IDs.
        Entry dead = (Entry) DEAD.poll();
        if (dead == null) return;
        Object token = MotionTrail.terrainGeneration(true);
        if (!LIFE.current(token)) {
            retire();
            return;
        }
        for (int i = 0; i < 32; i++) {
            if (LIVE.remove(dead)) {
                dead.lines = EMPTY;
                if (dead.list > 0) GL11.glDeleteLists(dead.list, 1);
            }
            if (i == 31 || (dead = (Entry) DEAD.poll()) == null) break;
        }
        CACHE.size(); // let WeakHashMap expunge its own stale keys, even if no signs render
        if (LIVE.isEmpty()) LIFE.detach(null, false);
    }

    private static void retire() {
        // Release Java text snapshots now, even if the display is temporarily
        // unavailable. Only the original render thread and generation may delete.
        if (!retiring) {
            retiring = true;
            CACHE = new WeakHashMap<>();
            DEAD = new ReferenceQueue<>();
            for (Entry entry : LIVE) {
                entry.clear();
                entry.lines = EMPTY;
            }
        }
        Object token = LIVE.isEmpty() ? null : MotionTrail.terrainGeneration(true);
        TerrainLifetime.Decision action = LIFE.detach(token, !LIVE.isEmpty());
        if (action == TerrainLifetime.Decision.DEFER || action == TerrainLifetime.Decision.IGNORE) return;
        try {
            if (action == TerrainLifetime.Decision.DELETE)
                for (Entry entry : LIVE) if (entry.list > 0) GL11.glDeleteLists(entry.list, 1);
        } finally {
            LIVE = new HashSet<>();
            retiring = false;
        }
    }
}
