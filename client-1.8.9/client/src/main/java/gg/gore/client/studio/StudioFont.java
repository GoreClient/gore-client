package gg.gore.client.studio;

import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.platform.GlStateManager;

/** Measure and draw with the active Minecraft resource pack, including Unicode and bidi. */
public enum StudioFont {
    BODY(1), LABEL(1), CARD(1), TITLE(2);

    private final int scale;

    StudioFont(int scale) {
        this.scale = scale;
    }

    public int height() { return scale * 9 + 3; }

    public int width(TextRenderer font, String text) {
        return font.getWidth(text) * scale;
    }

    public void draw(TextRenderer font, String text, int x, int y, int color) {
        if (scale == 1) {
            font.draw(text, x, y + 2, color);
            return;
        }
        GlStateManager.pushMatrix();
        try {
            GlStateManager.translatef(x, y + 2, 0);
            GlStateManager.scalef(scale, scale, 1);
            font.draw(text, 0, 0, color);
        } finally {
            GlStateManager.popMatrix();
        }
    }
}
