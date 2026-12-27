package dev.goreclient.port1710.performance;

import java.lang.invoke.MethodHandle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.HashMap;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.texture.TextureManager;
import net.minecraft.client.resource.Identifier;

/**
 * Text for the Vulkan engine (gg.gore.vulkan.Models.text). A line is laid out once, by the game's own rules, and kept;
 * after that a draw hands the finished corners over with the place they go to. OFF with OpenGL. Render thread only.
 */
public final class TextLines {
    /** Added to TextRenderer. */
    public interface Font {
        int[] gore$widths();
        byte[] gore$sizes();
        int[] gore$colors();
        Identifier gore$letters();
        Identifier gore$page(int page);
        TextureManager gore$textures();
        /** Bold 1, italic 2, underlined 4, struck through 8, scrambled 16: what the shadow leaves behind for the text itself. */
        int gore$style();
        void gore$style(int bits);
    }

    public static final class Line {
        TextRenderer font;
        int color, style, after;
        Line next;
        /** Picture of each run, where its quads are in the store, how many. */
        Identifier[] pictures;
        int[] first, quads;
        int runs;
        public float advance;
        /** The colour the last colour code left behind. */
        public int left;
    }

    static final MethodHandle TEXT = Boolean.getBoolean("gore.performance.nativeText.forceOff") ? null : NativeParts.find("text", boolean.class,
            ByteBuffer.class, int.class, int.class, float.class, float.class, float.class, float.class, float.class, float.class, float.class,
            float.class, float.class, float.class, float.class, float.class);
    public static final boolean ON = NativeParts.ON && TEXT != null;

    /** The letters of the picture, in its order. */
    private static final String TABLE = "\u00c0\u00c1\u00c2\u00c8\u00ca\u00cb\u00cd\u00d3\u00d4\u00d5\u00da\u00df\u00e3\u00f5\u011f\u0130\u0131\u0152\u0153\u015e\u015f\u0174\u0175\u017e\u0207"
            + "\u0000\u0000\u0000\u0000\u0000\u0000\u0000 !\"#$%&'()*+,-./0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZ[\\]^_`abcdefghijklmnopqrstuvwxyz{|}~\u0000"
            + "\u00c7\u00fc\u00e9\u00e2\u00e4\u00e0\u00e5\u00e7\u00ea\u00eb\u00e8\u00ef\u00ee\u00ec\u00c4\u00c5\u00c9\u00e6\u00c6\u00f4\u00f6\u00f2\u00fb\u00f9\u00ff"
            + "\u00d6\u00dc\u00f8\u00a3\u00d8\u00d7\u0192\u00e1\u00ed\u00f3\u00fa\u00f1\u00d1\u00aa\u00ba\u00bf\u00ae\u00ac\u00bd\u00bc\u00a1\u00ab\u00bb\u2591\u2592"
            + "\u2593\u2502\u2524\u2561\u2562\u2556\u2555\u2563\u2551\u2557\u255d\u255c\u255b\u2510\u2514\u2534\u252c\u251c\u2500\u253c\u255e\u255f\u255a\u2554\u2569"
            + "\u2566\u2560\u2550\u256c\u2567\u2568\u2564\u2565\u2559\u2558\u2552\u2553\u256b\u256a\u2518\u250c\u2588\u2584\u258c\u2590\u2580\u03b1\u03b2\u0393\u03c0"
            + "\u03a3\u03c3\u03bc\u03c4\u03a6\u0398\u03a9\u03b4\u221e\u2205\u2208\u2229\u2261\u00b1\u2265\u2264\u2320\u2321\u00f7\u2248\u00b0\u2219\u00b7\u221a\u207f"
            + "\u00b2\u25a0\u0000";
    private static final String CODES = "0123456789abcdefklmnor";
    private static final int QUAD = 24, ROOM = 32768, LINES = 8192, LONGEST = 1024;

    /** Both passes of a name tag, starting at the left end of the text. The ghost has the plate in front. */
    static final class Tag {
        TextRenderer font;
        boolean unicode;
        Line ghost, solid;
        /** Of a styled tag: the panel and the shadow of the letters, either can be null. */
        Line panel, shade;
        float half;
    }

    private static final HashMap<String, Line> KEPT = new HashMap<>();
    private static final HashMap<String, Tag> TAGS = new HashMap<>();
    /** Player names in the style of the Nametags module, all with the look below. */
    private static final HashMap<String, Tag> STYLED = new HashMap<>();
    private static int lookInk, lookPanel, lookSize;
    private static ByteBuffer store;
    private static IntBuffer ints;
    private static int used, kept;

    // The line being laid out.
    private static int[] data = new int[QUAD * 256];
    private static int count;
    private static Identifier[] pictures = new Identifier[8];
    private static int[] starts = new int[8];
    private static int runs;

    private TextLines() {}

    /** The font is loaded again. */
    public static void clear() {
        KEPT.clear();
        TAGS.clear();
        STYLED.clear();
        used = kept = 0;
    }

    /** Draws one pass of a line at x, y. Null: nothing was drawn and the game has to do it. */
    public static Line draw(TextRenderer font, String text, boolean shadow, int color, float x, float y) {
        Line line = line(font, text, shadow, color);
        if (line == null) return null;
        TextureManager textures = ((Font) font).gore$textures();
        for (int i = 0; i < line.runs; i++) {
            textures.bind(line.pictures[i]);
            if (!send(line.first[i], line.quads[i], 1f, 0f, 0f, x, 0f, 1f, 0f, y, 0f, 0f, 1f, 0f)) return null;
        }
        ((Font) font).gore$style(line.after);
        return line;
    }

    static boolean send(int first, int quads, float m00, float m01, float m02, float x, float m10, float m11, float m12, float y, float m20, float m21, float m22, float z) {
        try {
            return (boolean) TEXT.invokeExact(store, first, quads, m00, m01, m02, x, m10, m11, m12, y, m20, m21, m22, z);
        } catch (Throwable t) {
            throw NativeParts.thrown(t);
        }
    }

    /** The finished line; null when it changes by itself or is too long. */
    static Line line(TextRenderer font, String text, boolean shadow, int color) {
        if (font.getClass() != TextRenderer.class || text.length() > LONGEST) return null;
        int style = ((Font) font).gore$style() | (shadow ? 32 : 0) | (font.getUnicode() ? 64 : 0);
        Line head = KEPT.get(text);
        for (Line l = head; l != null; l = l.next) if (l.color == color && l.style == style && l.font == font) return l.runs < 0 ? null : l;
        if (kept >= LINES) clear();
        count = runs = 0;
        Line line = new Line();
        line.font = font;
        line.color = color;
        line.style = style;
        if (!lay((Font) font, font, text, line)) line.runs = -1;
        else store(line);
        // Storing may have started over.
        line.next = KEPT.get(text);
        KEPT.put(text, line);
        kept++;
        return line.runs < 0 ? null : line;
    }

    /** Null when the game has to draw the name itself. */
    static Tag tag(TextRenderer font, String name) {
        Tag tag = TAGS.get(name);
        if (tag != null && tag.font == font && tag.unicode == font.getUnicode()) return tag.solid == null ? null : tag;
        if (font.getClass() != TextRenderer.class || name.length() > LONGEST || font.isBidirectional()) return null;
        // Both passes have to be in the store together.
        if (kept + 2 > LINES || used + 4 * name.length() * 4 + 8 > ROOM) clear();
        tag = new Tag();
        tag.font = font;
        tag.unicode = font.getUnicode();
        int half = font.getWidth(name) / 2;
        tag.half = half;
        Line ghost = new Line(), solid = new Line();
        ghost.color = 0x20ffffff;
        solid.color = -1;
        ghost.style = solid.style = tag.unicode ? 64 : 0;
        count = runs = 0;
        quad(((Font) font).gore$letters(), -1f, -1f, 2 * half + 1f, 8f, 0f, -1f, -1f, -1f, -1f, 0x3f000000);
        boolean fine = lay((Font) font, font, name, ghost);
        if (fine) {
            store(ghost);
            count = runs = 0;
            fine = lay((Font) font, font, name, solid);
            if (fine) store(solid);
        }
        if (fine) {
            tag.ghost = ghost;
            tag.solid = solid;
        }
        kept += 2;
        TAGS.put(name, tag);
        return fine ? tag : null;
    }

    /**
     * A player name as the Nametags module wants it. ink and panel: red in the lowest byte, alpha in the highest; panel 0: none.
     * size: whether letters have a shadow, the panel's space left and right, above and below, and its corner radius, a byte each.
     */
    static Tag styled(TextRenderer font, String name, int ink, int panel, int size) {
        if (ink != lookInk || panel != lookPanel || size != lookSize) {
            STYLED.clear();
            lookInk = ink;
            lookPanel = panel;
            lookSize = size;
        }
        Tag tag = STYLED.get(name);
        if (tag != null && tag.font == font && tag.unicode == font.getUnicode()) return tag.solid == null ? null : tag;
        if (font.getClass() != TextRenderer.class || name.length() > LONGEST || font.isBidirectional()) return null;
        if (kept + 4 > LINES || used + 3 * name.length() * 4 + 32 > ROOM) clear();
        tag = new Tag();
        tag.font = font;
        tag.unicode = font.getUnicode();
        int width = font.getWidth(name), base = tag.unicode ? 64 : 0;
        tag.half = width / 2;
        Line ghost = pass(font, name, 0x20ffffff, base), shade = null, solid;
        boolean fine = ghost != null;
        if (fine && (size & 1) != 0) {
            // TextRenderer: a quarter as bright, one step down and right, and its bold and so on last into the text.
            shade = pass(font, name, ink >> 2 & 0x3f3f3f | ink & 0xff000000, base | 32);
            fine = shade != null;
        }
        solid = fine ? pass(font, name, ink, base | (shade == null ? 0 : shade.after)) : null;
        if (solid != null) {
            if (panel != 0) {
                count = runs = 0;
                int left = -(size >> 8 & 255), right = width - left, top = -(size >> 16 & 255), bottom = 8 - top;
                int r = Math.min(size >>> 24, Math.min(bottom - top, right - left) / 2);
                Identifier any = ((Font) font).gore$letters();
                if (bottom - top > 2 * r) quad(any, left, top + r, right, bottom - r, 0f, -1f, -1f, -1f, -1f, panel);
                for (int row = 0; row < r; row++) {
                    double away = r - row - .5;
                    float in = r - (float) Math.sqrt(r * r - away * away);
                    quad(any, left + in, top + row, right - in, top + row + 1, 0f, -1f, -1f, -1f, -1f, panel);
                    quad(any, left + in, bottom - row - 1, right - in, bottom - row, 0f, -1f, -1f, -1f, -1f, panel);
                }
                tag.panel = new Line();
                store(tag.panel);
            }
            tag.ghost = ghost;
            tag.shade = shade;
            tag.solid = solid;
        }
        kept += 4;
        STYLED.put(name, tag);
        return solid == null ? null : tag;
    }

    private static Line pass(TextRenderer font, String text, int color, int style) {
        Line line = new Line();
        line.color = color;
        line.style = style;
        count = runs = 0;
        if (!lay((Font) font, font, text, line)) return null;
        store(line);
        return line;
    }

    private static void store(Line line) {
        if (store == null) {
            store = ByteBuffer.allocateDirect(ROOM * QUAD * 4).order(ByteOrder.nativeOrder());
            ints = store.asIntBuffer();
        }
        if (used + count > ROOM) clear();
        line.runs = runs;
        line.pictures = java.util.Arrays.copyOf(pictures, runs);
        line.first = new int[runs];
        line.quads = new int[runs];
        for (int i = 0; i < runs; i++) {
            line.first[i] = used + starts[i];
            line.quads[i] = (i + 1 < runs ? starts[i + 1] : count) - starts[i];
        }
        ints.position(used * QUAD);
        ints.put(data, 0, count * QUAD);
        used += count;
    }

    /** What TextRenderer.drawLayer does, letter by letter. */
    private static boolean lay(Font font, TextRenderer widths, String text, Line line) {
        boolean bold = (line.style & 1) != 0, italic = (line.style & 2) != 0, under = (line.style & 4) != 0, struck = (line.style & 8) != 0;
        boolean shadow = (line.style & 32) != 0, unicode = (line.style & 64) != 0;
        if ((line.style & 16) != 0) return false;
        int color = line.color, now = color, alpha = color & 0xff000000;
        float x = 0f, height = widths.fontHeight;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == 167 && i + 1 < text.length()) {
                int code = CODES.indexOf(Character.toLowerCase(text.charAt(++i)));
                if (code < 16) {
                    bold = italic = under = struck = false;
                    if (code < 0) code = 15;
                    int rgb = font.gore$colors()[shadow ? code + 16 : code];
                    now = (rgb >> 16 & 255) | (rgb & 0xff00) | (rgb & 255) << 16 | alpha;
                } else if (code == 16) return false; // scrambled: another one every time
                else if (code == 17) bold = true;
                else if (code == 18) struck = true;
                else if (code == 19) under = true;
                else if (code == 20) italic = true;
                else {
                    bold = italic = under = struck = false;
                    now = color;
                }
                continue;
            }
            int index = TABLE.indexOf(c);
            float step = unicode ? 0.5f : 1f;
            boolean moved = (c == 0 || index == -1 || unicode) && shadow;
            float up = moved ? -step : 0f, wide = letter(font, c, index, italic, unicode, x + up, up, now);
            if (bold) {
                letter(font, c, index, italic, unicode, x + step + up, up, now);
                wide += 1f;
            }
            if (struck) plain(font, x, widths.fontHeight / 2 - 1f, x + wide, widths.fontHeight / 2, now);
            if (under) plain(font, x - 1f, height - 1f, x + wide, height, now);
            x += (int) wide;
        }
        line.advance = x;
        line.left = now;
        line.after = (bold ? 1 : 0) | (italic ? 2 : 0) | (under ? 4 : 0) | (struck ? 8 : 0);
        return true;
    }

    private static float letter(Font font, char c, int index, boolean italic, boolean unicode, float x, float y, int color) {
        if (c == ' ') return 4f;
        float lean = italic ? 1f : 0f;
        if (index != -1 && !unicode) {
            int width = font.gore$widths()[index];
            float u = index % 16 * 8, v = index / 16 * 8, w = width - 0.01f;
            quad(font.gore$letters(), x, y, x + w - 1f, y + 7.99f, lean, u / 128f, v / 128f, (u + w - 1f) / 128f, (v + 7.99f) / 128f, color);
            return width;
        }
        byte size = font.gore$sizes()[c];
        if (size == 0) return 0f;
        float from = size >>> 4, to = (size & 15) + 1, u = c % 16 * 16 + from, v = (c & 255) / 16 * 16, w = to - from - 0.02f;
        quad(font.gore$page(c / 256), x, y, x + w / 2f, y + 7.99f, lean, u / 256f, v / 256f, (u + w) / 256f, (v + 15.98f) / 256f, color);
        return (to - from) / 2f + 1f;
    }

    /** A line without a picture. It goes with whatever picture is in use. */
    private static void plain(Font font, float left, float top, float right, float bottom, int color) {
        quad(runs == 0 ? font.gore$letters() : pictures[runs - 1], left, top, right, bottom, 0f, -1f, -1f, -1f, -1f, color);
    }

    private static void quad(Identifier picture, float left, float top, float right, float bottom, float lean, float u0, float v0, float u1, float v1, int color) {
        if (runs == 0 || pictures[runs - 1] != picture) {
            if (runs == pictures.length) {
                pictures = java.util.Arrays.copyOf(pictures, runs * 2);
                starts = java.util.Arrays.copyOf(starts, runs * 2);
            }
            pictures[runs] = picture;
            starts[runs++] = count;
        }
        if (count * QUAD == data.length) data = java.util.Arrays.copyOf(data, data.length * 2);
        int o = count++ * QUAD;
        o = corner(o, left + lean, top, u0, v0, color);
        o = corner(o, left - lean, bottom, u0, v1, color);
        o = corner(o, right - lean, bottom, u1, v1, color);
        corner(o, right + lean, top, u1, v0, color);
    }

    private static int corner(int o, float x, float y, float u, float v, int color) {
        data[o] = Float.floatToRawIntBits(x);
        data[o + 1] = Float.floatToRawIntBits(y);
        data[o + 2] = 0;
        data[o + 3] = Float.floatToRawIntBits(u);
        data[o + 4] = Float.floatToRawIntBits(v);
        data[o + 5] = color;
        return o + 6;
    }

    /** Red, green, blue and alpha, 0 to 1, as the four bytes of a corner. */
    public static int color(float r, float g, float b, float a) {
        return Math.round(r * 255f) & 255 | (Math.round(g * 255f) & 255) << 8 | (Math.round(b * 255f) & 255) << 16 | (Math.round(a * 255f) & 255) << 24;
    }
}
