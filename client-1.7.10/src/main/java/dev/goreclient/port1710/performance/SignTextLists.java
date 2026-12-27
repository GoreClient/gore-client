package dev.goreclient.port1710.performance;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.client.render.TextRenderer;
import org.lwjgl.opengl.GL11;

/**
 * Remembers the drawn text of a sign. Vanilla measures and draws all four lines letter by letter on every frame.
 * Signs with the same text share one list. The first time a text is seen it is drawn the usual way, so that every
 * letter picture is already loaded when the list is recorded.
 */
public final class SignTextLists {
    /** Added to the sign. */
    public interface Holder {
        Entry gore1710$text();
        void gore1710$text(Entry entry);
    }

    public static final class Entry {
        final String a, b, c, d;
        final boolean unicode;
        /** 0: seen once, -1: always the vanilla way, -2: thrown away. */
        int list;

        Entry(String[] lines, boolean unicode) {
            a = lines[0]; b = lines[1]; c = lines[2]; d = lines[3];
            this.unicode = unicode;
        }

        boolean same(String[] lines, boolean unicode) {
            return a == lines[0] && b == lines[1] && c == lines[2] && d == lines[3] && this.unicode == unicode;
        }

        @Override public int hashCode() { return ((a.hashCode() * 31 + b.hashCode()) * 31 + c.hashCode()) * 31 + d.hashCode(); }

        @Override public boolean equals(Object other) {
            if (!(other instanceof Entry)) return false;
            Entry e = (Entry) other;
            return unicode == e.unicode && a.equals(e.a) && b.equals(e.b) && c.equals(e.c) && d.equals(e.d);
        }
    }

    private static final boolean ENABLED = !Boolean.getBoolean("gore1710.disableSignLists");
    private static final int MOST = 1024;
    private static final Map<Entry, Entry> KNOWN = new HashMap<>();

    private SignTextLists() {}

    /** Draws the text; false when vanilla has to. */
    public static boolean draw(SignBlockEntity sign, TextRenderer font) {
        String[] lines = sign.lines;
        if (TextLines.ON) return false; // every line is ready corners already
        if (!ENABLED || sign.currentRow >= 0 || lines.length != 4 || font.getClass() != TextRenderer.class) return false;
        Holder holder = (Holder) sign;
        Entry entry = holder.gore1710$text();
        boolean unicode = font.getUnicode();
        if (entry == null || entry.list == -2 || !entry.same(lines, unicode)) {
            for (String line : lines) if (line == null) return false;
            Entry asked = new Entry(lines, unicode);
            entry = KNOWN.get(asked);
            if (entry == null) {
                if (KNOWN.size() >= MOST) clear();
                entry = asked;
                for (String line : lines) if (animated(line)) entry.list = -1;
                KNOWN.put(entry, entry);
                holder.gore1710$text(entry);
                return false;
            }
            // Same text from another sign or a new packet: keep this sign's own strings, share the list.
            if (!entry.same(lines, unicode)) for (int i = 0; i < 4; i++) lines[i] = i == 0 ? entry.a : i == 1 ? entry.b : i == 2 ? entry.c : entry.d;
            holder.gore1710$text(entry);
        }
        if (entry.list < 0) return false;
        if (entry.list == 0) {
            if (GL11.glGetInteger(GL11.GL_LIST_INDEX) != 0) return false;
            int list = GL11.glGenLists(1);
            if (list == 0) return false;
            GL11.glNewList(list, GL11.GL_COMPILE);
            try {
                for (int i = 0; i < 4; i++) font.draw(lines[i], -font.getWidth(lines[i]) / 2, i * 10 - 20, 0);
            } finally {
                GL11.glEndList();
            }
            entry.list = list;
        }
        GL11.glCallList(entry.list);
        return true;
    }

    /** Letters that change by themselves, and lines drawn with their own buffer. */
    private static boolean animated(String line) {
        for (int i = line.indexOf('\u00a7'); i >= 0 && i + 1 < line.length(); i = line.indexOf('\u00a7', i + 1)) {
            char code = Character.toLowerCase(line.charAt(i + 1));
            if (code == 'k' || code == 'm' || code == 'n') return true;
        }
        return false;
    }

    /** The letter pictures changed, or there are too many texts. */
    public static void clear() {
        for (Entry entry : KNOWN.values()) {
            if (entry.list > 0) GL11.glDeleteLists(entry.list, 1);
            entry.list = -2;
        }
        KNOWN.clear();
    }
}
