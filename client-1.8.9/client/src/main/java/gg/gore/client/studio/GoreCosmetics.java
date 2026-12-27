package gg.gore.client.studio;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.resource.Identifier;

/** Built-in wardrobe with a separate, explicit network sharing path. */
public final class GoreCosmetics {
    private static final Path FILE = Paths.get("config", "gore-cosmetics.txt");
    private static final String SAVE_ERROR = "Could not save Gore cosmetics";

    public enum Cape {
        OFF("off", "No cape", null),
        BLOODLINE("bloodline", "Bloodline", GoreBundledTexture.BLOODLINE),
        EMBER("ember", "Ember", GoreBundledTexture.EMBER),
        ASH("ash", "Ash", GoreBundledTexture.ASH),
        CLASSIC("classic", "Classic", GoreBundledTexture.CLASSIC),
        KETCHUP("ketchup", "Ketchup", GoreBundledTexture.KETCHUP),
        COACH("coach", "Coach", GoreBundledTexture.COACH),
        FREEWAVE("freewave", "Freewave", GoreBundledTexture.FREEWAVE),
        GRAPES("grapes", "Grapes", GoreBundledTexture.GRAPES),
        BLEOOD("bleood", "Bleood", GoreBundledTexture.BLEOOD);

        private final String key;
        public final String label;
        private final GoreBundledTexture bundled;

        public String shareKey() {
            return key;
        }

        Cape(String key, String label, GoreBundledTexture bundled) {
            this.key = key;
            this.label = label;
            this.bundled = bundled;
        }
    }

    public static Cape[] wardrobe() {
        // The picture capes are left out of a build made without their files.
        return java.util.Arrays.stream(Cape.values()).filter(cape -> cape.ordinal() < Cape.KETCHUP.ordinal()
            || GoreCosmetics.class.getResource("/assets/gore/textures/capes/" + cape.key + ".png") != null).toArray(Cape[]::new);
    }

    // The public wardrobe starts empty for each account. Never import a preview cape.
    private static final class Choice {
        static final boolean PUBLIC = GoreCosmeticsHttp.publicEnabled();
        static java.util.UUID owner;
        static Path path = PUBLIC ? null : FILE;
        static Cape selected = load();

        private static Cape load() {
            if (path == null) return Cape.OFF;
            String key = CapePreferences.read(path);
            for (Cape cape : wardrobe()) if (cape.key.equals(key)) return cape;
            return Cape.OFF;
        }
    }

    static void bindAccount(java.util.UUID id) {
        if (!Choice.PUBLIC || java.util.Objects.equals(id, Choice.owner)) return;
        Choice.owner = null;
        Choice.path = null;
        Choice.selected = Cape.OFF;
        if (id == null || id.version() != 4) return;
        String suffix = PresenceScope.digest("gore:wardrobe:public:v1:" + id).substring(0, 32);
        Choice.path = Paths.get("config", "gore-public-cape-" + suffix + ".txt");
        Choice.selected = Choice.load();
        Choice.owner = id;
    }

    static boolean boundTo(java.util.UUID id) {
        return id != null && id.equals(Choice.owner);
    }

    public static Cape cape() {
        return Choice.selected;
    }

    static Cape remoteCape(String key) {
        for (Cape value : Cape.values())
            if (value.key.equals(key) && value.shareKey().equals(key)) return value;
        return null;
    }

    /** Off keeps vanilla eligibility. Custom textures use normalized 64x32 cape coordinates. */
    public static Identifier texture(Cape cape) {
        return cape == null || cape.bundled == null ? null : cape.bundled.texture(Minecraft.getInstance());
    }

    public static boolean select(Cape cape) {
        if (Choice.path == null || cape == null || cape != Cape.OFF && texture(cape) == null) return false;
        if (cape != Choice.selected) {
            try {
                CapePreferences.write(Choice.path, cape.key);
                Choice.selected = cape;
            } catch (IOException | SecurityException e) {
                StudioConfig.error = SAVE_ERROR;
                return false;
            }
        }
        if (SAVE_ERROR.equals(StudioConfig.error)) StudioConfig.error = "";
        return true;
    }

    public static Identifier localTexture(ClientPlayerEntity entity) {
        Minecraft minecraft = Minecraft.getInstance();
        return GoreCloudCosmetics.viewing() && entity != null && minecraft != null && entity == minecraft.player ? texture(cape()) : null;
    }

    private GoreCosmetics() {}
}
