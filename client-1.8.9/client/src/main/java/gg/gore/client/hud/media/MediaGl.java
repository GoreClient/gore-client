package gg.gore.client.hud.media;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.platform.GlStateManager;
import org.lwjgl.opengl.GL11;

/** The few things the media card needs that differ between the two game versions. */
final class MediaGl {
    private MediaGl() {}
    static int scale(Minecraft game) { return new Window(game).getScale(); }
    static boolean chat(Minecraft game) { return game.screen instanceof ChatScreen; }

    /** See-through text needs blending, which the game leaves off here. Returns whether it was on. */
    static boolean beginText() {
        boolean on = GL11.glIsEnabled(GL11.GL_BLEND);
        GlStateManager.enableBlend();
        GlStateManager.blendFuncSeparate(770, 771, 1, 0);
        GlStateManager.enableAlphaTest();
        return on;
    }
    static void endText(boolean on) {
        if (!on) GlStateManager.disableBlend();
        GlStateManager.color4f(1, 1, 1, 1);
    }
}
