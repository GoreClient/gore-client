package gg.gore.client.gui;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;

/** Optional texturepacks.gg integration. Keep the clean client independent of the mod. */
public final class PacksBrowser {
    private static final boolean PRESENT = FabricLoader.getInstance().isModLoaded("packs");

    private PacksBrowser() {}

    public static boolean available() { return PRESENT; }

    static String unavailableMessage(){
        if(PRESENT)return "Online Packs could not open. Local packs still work.";
        if(Boolean.getBoolean("gore.packs.profileUnavailable"))
            return "Online Packs could not initialize this profile. Local packs still work.";
        return "Online Packs is not loaded in this 1.8.9 launch. Local packs still work.";
    }

    public static boolean open(Minecraft game, Screen parent) {
        if (!PRESENT) return false;
        try {
            // Use the Discover tab, not the last remembered Account tab.
            Screen browser = Class.forName("gg.texturepacks.mod.ornithe.gui.PacksScreen")
                .asSubclass(Screen.class).getConstructor(Screen.class,int.class).newInstance(parent,0);
            game.openScreen(browser);
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            System.err.println("[Gore] Could not open Packs (" + error.getClass().getSimpleName() + ")");
            if (game.screen != parent) game.openScreen(parent);
            return false;
        }
    }
}
