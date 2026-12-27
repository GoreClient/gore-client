package dev.goreclient.port1710.hud.media;

import net.minecraft.client.Minecraft;
import dev.goreclient.port1710.adapter.LegacyGuiGl;
import net.minecraft.client.gui.screen.game.ChatScreen;
import net.minecraft.client.render.Window;
import org.lwjgl.opengl.GL11;

/** The few things the media card needs that differ between the two game versions. */
final class MediaGl {
    private MediaGl() {}
    static int scale(Minecraft game) { return new Window(game, game.width, game.height).getScale(); }
    static boolean chat(Minecraft game) { return game.screen instanceof ChatScreen; }

    /** See-through text needs blending, which the game leaves off here. Returns whether it was on. */
    static boolean beginText() {
        boolean on = GL11.glIsEnabled(GL11.GL_BLEND);
        LegacyGuiGl.enableBlend();
        LegacyGuiGl.blendFuncSeparate(770, 771, 1, 0);
        LegacyGuiGl.enableAlphaTest();
        return on;
    }
    static void endText(boolean on) {
        if (!on) LegacyGuiGl.disableBlend();
        LegacyGuiGl.color4f(1, 1, 1, 1);
    }
}
