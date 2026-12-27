package gg.gore.client.performance;

import java.util.Locale;
import java.util.Map;
import net.minecraft.item.ArmorItem;
import net.minecraft.resource.Identifier;

/** Bounded preformatted keys; vanilla's existing identifier map owns the values. */
public final class ArmorTextureIdentifiers {
    private static final int VARIANTS = 4;
    private Locale locale;
    private String[] keys;

    public Identifier find(Map<String, Identifier> vanilla, ArmorItem armor, boolean inner, String suffix) {
        if (armor == null || armor.getClass() != ArmorItem.class || (suffix != null && !"overlay".equals(suffix))) {
            return null;
        }
        ArmorItem.Tier tier = armor.getTier();
        if (tier == null) return null;
        Locale current = Locale.getDefault(Locale.Category.FORMAT);
        if (!current.equals(locale)) {
            keys = new String[ArmorItem.Tier.values().length * VARIANTS];
            locale = current;
        }
        int index = tier.ordinal() * VARIANTS + (inner ? 2 : 0) + (suffix == null ? 0 : 1);
        String path = keys[index];
        if (path == null) {
            // Use the exact mapped formatting rule, including locale-specific decimal digits.
            path = String.format(current, "textures/models/armor/%s_layer_%d%s.png",
                    tier.getKey(), inner ? 2 : 1, suffix == null ? "" : "_overlay");
            keys[index] = path;
        }
        // A miss still executes the original method, including its put and exceptions.
        // Resource reloads and any vanilla map clear remain authoritative; no GL handles retained.
        return vanilla.get(path);
    }
}
