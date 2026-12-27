package dev.goreclient.port1710.studio;

import java.io.IOException;
import java.nio.file.Path;
import dev.goreclient.port1710.guard.PortFolders;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.resource.Identifier;

/** Local wardrobe. Network state is owned separately by GoreCloudCosmetics. */
public final class GoreCosmetics {
    private static Path file() { return PortFolders.config("cape.txt"); }
    private static final String SAVE_ERROR = "Could not save Gore cosmetics";

    public enum Cape {
        OFF("off", "No cape"),
        BLOODLINE("bloodline", "Bloodline"),
        EMBER("ember", "Ember"),
        ASH("ash", "Ash"),
        CLASSIC("classic", "Classic"),
        KETCHUP("ketchup", "Ketchup"),
        COACH("coach", "Coach"),
        FREEWAVE("freewave", "Freewave"),
        GRAPES("grapes", "Grapes"),
        BLEOOD("bleood", "Bleood");

        private final String key;
        public String shareKey(){return key;}
        public final String label;
        private final PortArt texture;

        Cape(String key, String label) {
            this.key = key;
            this.label = label;
            this.texture = key.equals("off") ? null : PortArt.valueOf(name());
        }
    }

    // The public wardrobe starts empty for each account. Never import a preview cape.
    private static final class Choice {
        static final boolean PUBLIC = GoreCosmeticsHttp.publicEnabled();
        static java.util.UUID owner;
        static Path path = PUBLIC ? null : file();
        static Cape selected = load();

        private static Cape load() {
            if (path == null) return Cape.OFF;
            String key = CapePreferences.read(path);
            for (Cape cape : Cape.values()) if (cape.key.equals(key)) return cape;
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
        Choice.path = PortFolders.config("public-cape-" + suffix + ".txt");
        Choice.selected = Choice.load();
        Choice.owner = id;
    }

    static boolean boundTo(java.util.UUID id) {
        return id != null && id.equals(Choice.owner);
    }

    public static Cape cape() {
        return Choice.selected;
    }

    static Cape remoteCape(String key){
        for(Cape cape:Cape.values())if(cape.key.equals(key))return cape;
        return null;
    }

    /** Off keeps the vanilla cape's eligibility and texture. Non-off entries use a 64x32 atlas. */
    public static Identifier texture(Cape cape) {
        return cape == null || cape.texture == null ? null : cape.texture.resolve();
    }

    public static boolean select(Cape cape) {
        if (Choice.path == null || cape == null || cape != Cape.OFF && texture(cape)==null) return false;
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
        return GoreCloudCosmetics.viewing() && entity != null && minecraft != null && entity == minecraft.player && minecraft.options != null && minecraft.options.showCape ? texture(cape()) : null;
    }

    private GoreCosmetics() {}
}
