package dev.goreclient.port1710.clips;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.TextLayout;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resource.Identifier;
import org.lwjgl.opengl.GL11;

/** Titles. Each is made into a picture once for its size, so the video and the preview show the same letters. */
final class Words {
    static final String[] FONTS = {"Gore", "Minecraft", "Plain"};
    private static final class Picture { int id, w, h; }
    private final Map<String, Picture> made = new LinkedHashMap<>(16, .75f, true);
    private final Font[] fonts = new Font[2];
    private BufferedImage letters;

    /** Between {@link Layer#begin} and end. */
    void draw(Project.Title t, double when, int width, int height) {
        if (when < t.from || when >= t.to || t.text.trim().isEmpty()) return;
        double fade = t.fade * 20, alpha = 1;
        if (fade > 0) alpha = Math.max(0, Math.min(1, Math.min((when - t.from) / fade, (t.to - when) / fade)));
        int size = Math.max(6, Math.min(600, Math.round(t.size * height)));
        String key = size + "|" + t.font + "|" + t.color + "|" + t.back + "|" + t.text;
        Picture p = made.get(key);
        if (p == null) {
            BufferedImage image = paint(t, size);
            p = new Picture();
            p.w = image.getWidth(); p.h = image.getHeight();
            p.id = Layer.texture(p.w, p.h, image.getRGB(0, 0, p.w, p.h, null, 0, p.w));
            made.put(key, p);
            // Typing and dragging make many, only the last ones are needed.
            if (made.size() > 24) { Map.Entry<String, Picture> old = made.entrySet().iterator().next(); GL11.glDeleteTextures(old.getValue().id); made.remove(old.getKey()); }
        }
        // Never wider than the picture.
        float fit = Math.min(1, width * .98f / p.w), w = p.w * fit, h = p.h * fit;
        Layer.picture(p.id, Math.round(t.x * width - w / 2), Math.round(t.y * height - h / 2), w, h, (float) alpha, false);
    }
    void close() { for (Picture p : made.values()) GL11.glDeleteTextures(p.id); made.clear(); }

    private BufferedImage paint(Project.Title t, int size) {
        boolean blocky = t.font == 1;
        if (blocky) for (char c : t.text.toCharArray()) if (c > 126) blocky = false;
        BufferedImage word = blocky ? blocks(t, size) : smooth(t, size);
        int side = Math.round(size * .42f), up = Math.round(size * .2f);
        BufferedImage out = new BufferedImage(word.getWidth() + side * 2, word.getHeight() + up * 2, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        if (t.back > 0) {
            g.setColor(new Color(10, 10, 12, 175));
            double round = t.back == 2 ? out.getHeight() * .5 : 0;
            g.fill(new RoundRectangle2D.Double(0, 0, out.getWidth(), out.getHeight(), round, round));
        }
        g.drawImage(word, side, up, null);
        g.dispose();
        return out;
    }
    private BufferedImage smooth(Project.Title t, int size) {
        Font font = font(t.font == 0 ? 0 : 1).deriveFont((float) size);
        if (font.canDisplayUpTo(t.text) >= 0) font = new Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont((float) size);
        FontRenderContext how = new FontRenderContext(null, true, true);
        TextLayout line = new TextLayout(t.text, font, how);
        Rectangle2D box = line.getBounds();
        float soft = Math.max(1, size * .045f);
        int w = (int) Math.ceil(Math.max(box.getMaxX(), line.getAdvance())) + (int) soft + 2, h = (int) Math.ceil(line.getAscent() + line.getDescent()) + (int) soft + 1;
        BufferedImage out = new BufferedImage(Math.max(1, w), Math.max(1, h), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setColor(new Color(0, 0, 0, 150));
        line.draw(g, soft, line.getAscent() + soft);
        g.setColor(new Color(t.color, true));
        line.draw(g, 0, line.getAscent());
        g.dispose();
        return out;
    }
    private Font font(int which) {
        if (fonts[which] == null) {
            if (which == 0) try (InputStream in = Words.class.getResourceAsStream("/assets/gore/iron/cut.ttf")) { fonts[0] = Font.createFont(Font.TRUETYPE_FONT, in); }
            catch (Exception absent) { /* then the plain one */ }
            if (fonts[which] == null) fonts[which] = new Font(Font.SANS_SERIF, Font.BOLD, 1);
        }
        return fonts[which];
    }
    /** The letters of the game, from the pack you use. */
    private BufferedImage blocks(Project.Title t, int size) {
        try {
            if (letters == null) try (InputStream in = Minecraft.getInstance().getResourceManager().getResource(new Identifier("textures/font/ascii.png")).asStream()) { letters = ImageIO.read(in); }
            int cell = letters.getWidth() / 16;
            double one = size / 8.0;
            int wide = 1;
            for (char c : t.text.toCharArray()) wide += advance(c, cell);
            BufferedImage out = new BufferedImage((int) Math.ceil((wide + 1) * one), (int) Math.ceil(9 * one), BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = out.createGraphics();
            int color = t.color, dark = color & 0xff000000 | (color & 0xfcfcfc) >> 2;
            for (int pass = 0; pass < 2; pass++) {
                BufferedImage tinted = tint(pass == 0 ? dark : color);
                double x = pass == 0 ? one : 0, y = x;
                for (char c : t.text.toCharArray()) {
                    int sx = c % 16 * cell, sy = c / 16 * cell;
                    g.drawImage(tinted, (int) Math.round(x), (int) Math.round(y), (int) Math.round(x + 8 * one), (int) Math.round(y + 8 * one), sx, sy, sx + cell, sy + cell, null);
                    x += advance(c, cell) * one;
                }
            }
            g.dispose();
            return out;
        } catch (Exception odd) { return smooth(t, size); }
    }
    private BufferedImage tint(int color) {
        int w = letters.getWidth(), h = letters.getHeight();
        int[] all = letters.getRGB(0, 0, w, h, null, 0, w);
        for (int i = 0; i < all.length; i++) {
            int p = all[i], a = (p >>> 24) * (color >>> 24) / 255, r = (p >> 16 & 255) * (color >> 16 & 255) / 255, g = (p >> 8 & 255) * (color >> 8 & 255) / 255, b = (p & 255) * (color & 255) / 255;
            all[i] = a << 24 | r << 16 | g << 8 | b;
        }
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, w, h, all, 0, w);
        return out;
    }
    private int advance(char c, int cell) {
        if (c == ' ') return 4;
        int sx = c % 16 * cell, sy = c / 16 * cell;
        for (int x = cell - 1; x >= 0; x--) for (int y = 0; y < cell; y++) if (letters.getRGB(sx + x, sy + y) >>> 24 > 16) return (int) Math.ceil((x + 1) * 8.0 / cell) + 1;
        return 4;
    }
}
