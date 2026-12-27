package gg.gore.client.studio;

import gg.gore.client.studio.StudioConfig.Mod;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.texture.DynamicTexture;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import net.minecraft.entity.living.effect.StatusEffect;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.item.FoodItem;
import net.minecraft.item.GoldenAppleItem;
import net.minecraft.item.ItemStack;

/** Saturation as an outline around the drumsticks of the hunger bar, and what the food in your hand would add. */
public final class SaturationBar {
    private static final int SLOTS = 10;
    private static final int[] xs = new int[SLOTS], ys = new int[SLOTS];
    private static int count;
    private static DynamicTexture edge;
    private static boolean old = true;

    private SaturationBar() {}

    /** Before the bars are drawn. */
    public static void begin() { count = 0; }

    /** Every icon of the bars. The empty drumsticks give the places, whatever the game or the layout did to them. */
    public static void icon(int x, int y, int u, int v) {
        if (v == 27 && (u == 16 || u == 133) && count < SLOTS) { xs[count] = x; ys[count++] = y; }
    }

    /** The resource pack changed, and its drumsticks with it. */
    public static void packChanged() { old = true; }

    /** After the bars, with the matrix the drumsticks were drawn with. */
    public static void draw(Minecraft game) {
        PlayerEntity player = game.player;
        if (count == 0 || !Mod.HUNGER_SATURATION.enabled || player == null) return;
        int level = player.getHungerManager().getFoodLevel();
        float now = Math.min(20, Saturation.level(game)), next = now;
        int nextLevel = level;
        ItemStack held = Mod.HUNGER_SATURATION.get(0) == 0 ? null : player.getItemInHand();
        if (held != null && held.getItem() instanceof FoodItem && (player.canEat(false) || held.getItem() instanceof GoldenAppleItem)) {
            FoodItem snack = (FoodItem) held.getItem();
            nextLevel = Math.min(20, level + snack.getHungerPoints(held));
            next = Math.max(now, Math.min(nextLevel, now + snack.getHungerPoints(held) * snack.getSaturation(held) * 2));
        }
        if (now <= 0 && next <= 0 && nextLevel == level) return;
        if (old) load(game);
        float opacity = Mod.HUNGER_SATURATION.get(2) / 100F;
        int color = Mod.HUNGER_SATURATION.get(1);
        GlStateManager.enableBlend();
        GlStateManager.blendFuncSeparate(770, 771, 1, 0);
        float pulse = pulse();
        if (nextLevel > level) {
            GlStateManager.color4f(1, 1, 1, pulse);
            int full = player.hasStatusEffect(StatusEffect.HUNGER) ? 88 : 52;
            start();
            for (int i = level / 2; i < count && i * 2 < nextLevel; i++) quad(xs[i], ys[i], 9, i * 2 + 1 == nextLevel ? full + 9 : full, 27, 256);
            stop();
        }
        GlStateManager.bindTexture(edge.getGlId());
        if (now > 0) { tint(color, opacity); outline(0, now); }
        if (next > now) { tint(color, opacity * pulse); outline(now, next); }
        GlStateManager.color4f(1, 1, 1, 1);
        game.getTextureManager().bind(GuiElement.ICONS_LOCATION);
    }

    private static void tint(int color, float opacity) {
        GlStateManager.color4f((color >> 16 & 255) / 255F, (color >> 8 & 255) / 255F, (color & 255) / 255F, opacity);
    }

    private static float pulse() {
        if (StudioConfig.reducedMotion) return .5F;
        float t = System.nanoTime() / 1000000L % 1600 / 800F;
        return Math.min(.7F, Math.max(.05F, (t < 1 ? t : 2 - t) * 1.2F - .2F));
    }

    /** The bar fills from the right, two points to a drumstick, and so does each drumstick. */
    private static void outline(float from, float to) {
        start();
        for (int i = (int) (from / 2); i < count && i * 2 < to; i++) {
            int left = 9 - part(to, i), right = 9 - part(from, i);
            if (left < right) piece(xs[i], ys[i], left, right);
        }
        stop();
    }

    /** How many of a drumstick's nine columns are filled. A little is still something to see. */
    private static int part(float points, int slot) {
        float share = points / 2 - slot;
        return share <= 0 ? 0 : share >= 1 ? 9 : Math.max(2, Math.round(share * 9));
    }

    private static void start() { Tesselator.getInstance().getBuffer().begin(7, DefaultVertexFormat.POSITION_TEX); }
    private static void stop() { Tesselator.getInstance().end(); }
    private static void point(double x, double y, double u, double v) {
        Tesselator.getInstance().getBuffer().vertex(x, y, 0).texture(u, v).nextVertex();
    }
    private static void quad(int x, int y, int size, int u, int v, double sheet) {
        point(x, y + size, u / sheet, (v + size) / sheet);
        point(x + size, y + size, (u + size) / sheet, (v + size) / sheet);
        point(x + size, y, (u + size) / sheet, v / sheet);
        point(x, y, u / sheet, v / sheet);
    }
    private static void piece(int x, int y, int left, int right) {
        point(x + left, y + 9, left / 9D, 1);
        point(x + right, y + 9, right / 9D, 1);
        point(x + right, y, right / 9D, 0);
        point(x + left, y, left / 9D, 0);
    }

    /** Draws the outline of the drumstick the resource pack has. */
    private static void load(Minecraft game) {
        old = false;
        BufferedImage picture = null;
        try (InputStream in = game.getResourceManager().getResource(GuiElement.ICONS_LOCATION).asStream()) {
            picture = shape(ImageIO.read(in));
        } catch (IOException | RuntimeException odd) {
            System.err.println("[Gore] Could not read the hunger icons: " + odd);
        }
        if (picture == null) {   // a plain frame is better than nothing
            picture = new BufferedImage(9, 9, BufferedImage.TYPE_INT_ARGB);
            for (int i = 0; i < 9; i++) { picture.setRGB(i, 0, -1); picture.setRGB(i, 8, -1); picture.setRGB(0, i, -1); picture.setRGB(8, i, -1); }
        }
        if (edge != null) edge.clearGlId();
        edge = new DynamicTexture(picture);
    }

    /** White where the drumstick ends, as thick as one pixel of the game's own icon. Null: nothing there. */
    static BufferedImage shape(BufferedImage sheet) {
        if (sheet == null || sheet.getWidth() < 128 || sheet.getHeight() < sheet.getWidth()) return null;
        int width = sheet.getWidth(), size = Math.round(width * 9 / 256F), thick = Math.max(1, Math.round(width / 256F)), top = width * 27 / 256;
        int[] alpha = new int[size * size];
        boolean any = false;
        for (int u : new int[] {16, 52}) for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            int a = sheet.getRGB(width * u / 256 + x, top + y) >>> 24;
            if (a > alpha[y * size + x]) alpha[y * size + x] = a;
            any |= a > 25;
        }
        if (!any) return null;
        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            boolean rim = false;
            for (int d = 1; d <= thick && !rim; d++)
                rim = clear(alpha, size, x - d, y) || clear(alpha, size, x + d, y) || clear(alpha, size, x, y - d) || clear(alpha, size, x, y + d);
            out.setRGB(x, y, (rim ? alpha[y * size + x] : 0) << 24 | 0xffffff);
        }
        return out;
    }
    private static boolean clear(int[] alpha, int size, int x, int y) {
        return x < 0 || y < 0 || x >= size || y >= size || alpha[y * size + x] <= 25;
    }
}
