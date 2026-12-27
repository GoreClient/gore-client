package dev.goreclient.port1710.performance;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Text the game joins or converts again for the same input on every frame. Render thread only. */
public final class RepeatedText {
    private static final Map<Object, String[]> ARMOR = new HashMap<>();
    private static String source, lower;

    private RepeatedText() {}

    /** The file name of an armour picture, or null when it is not one of the game's own forms. */
    public static String armor(String pattern, Object[] parts) {
        if (parts.length == 1 && "_%s".equals(pattern)) return "overlay".equals(parts[0]) ? "_overlay" : "_" + parts[0];
        if (parts.length != 3 || !"textures/models/armor/%s_layer_%d%s.png".equals(pattern)) return null;
        int layer = parts[1] instanceof Integer ? (Integer) parts[1] : 0;
        int kind = "".equals(parts[2]) ? 0 : "_overlay".equals(parts[2]) ? 1 : -1;
        if (layer < 1 || layer > 2 || kind < 0) return join(parts);
        String[] names = ARMOR.get(parts[0]);
        if (names == null) {
            names = new String[4];
            if (ARMOR.size() < 256) ARMOR.put(parts[0], names);
        }
        int slot = (layer - 1) * 2 + kind;
        return names[slot] != null ? names[slot] : (names[slot] = join(parts));
    }

    private static String join(Object[] parts) {
        return "textures/models/armor/" + parts[0] + "_layer_" + parts[1] + parts[2] + ".png";
    }

    /** The game asks for this once per colour code, always for the whole line. */
    public static String lower(String text, Locale locale) {
        if (text != source) {
            lower = text.toLowerCase(locale);
            source = text;
        }
        return lower;
    }
}
