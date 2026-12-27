package gg.gore.client.studio;

import gg.gore.client.studio.StudioConfig.Mod;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.entity.PrimedTntEntity;
import org.lwjgl.opengl.GL11;

/**
 * The time left above lit TNT. The game never hears the fuse from the server and always counts from 80 ticks, so a server
 * with another fuse either tells us through Apollo (see ServerTeam) or the player sets the difference by hand.
 */
public final class TntTimer {
    public static final int VANILLA = 80;
    private static final int LONGEST = 72000, KNOWN = 1024, TAGS = 64;
    private static final Map<Integer, Integer> single = new HashMap<>();
    private static int base = VANILLA;
    private static boolean told;
    private static final double[] at = new double[TAGS * 3];
    private static final float[] lefts = new float[TAGS];
    private static float yaw, pitch;
    private static int tags;
    private static String text;
    private static int textKey = -1;

    private TntTimer() {}

    // --- what the server says

    public static void forget() { single.clear(); base = VANILLA; told = false; }
    /** The fuse all TNT on this server starts with. */
    public static void all(boolean on, double ticks) {
        boolean good = on && ticks >= 1 && ticks <= LONGEST;
        base = good ? (int) ticks : VANILLA;
        told = good;
    }
    /** What one TNT has left from now on. The message can come before the TNT itself. */
    public static void one(int id, int ticks) {
        if (ticks < 1 || ticks > LONGEST) return;
        if (single.size() >= KNOWN) single.clear();
        single.put(id, ticks);
        told = true;
    }
    /** Before the game counts the fuse down by one. Gives the fuse to go on with. */
    public static int fuse(int id, int fuse, boolean first) {
        if (!told) return fuse;
        Integer own = single.isEmpty() ? null : single.remove(id);
        return own != null ? own : first && fuse == VANILLA ? base : fuse;
    }

    // --- the tag

    /** Next to the TNT itself, so only TNT you can see gets here. The place is kept for the end of the picture. */
    public static void add(float cameraYaw, float cameraPitch, PrimedTntEntity tnt, double x, double y, double z, float delta) {
        int far = Mod.TNT_TIMER.get(7);
        if (tags == TAGS || x * x + y * y + z * z > far * far) return;
        float left = left(tnt.fuseTimer, delta);
        if (!(left > 0)) return;
        for (int i = 0; i < tags; i++) {   // TNT stacked in one spot gets one tag, for the first to blow
            double dx = at[i * 3] - x, dy = at[i * 3 + 1] - y, dz = at[i * 3 + 2] - z;
            if (dx * dx + dy * dy + dz * dz < .36) { if (left < lefts[i]) lefts[i] = left; return; }
        }
        yaw = cameraYaw; pitch = cameraPitch;
        at[tags * 3] = x; at[tags * 3 + 1] = y; at[tags * 3 + 2] = z;
        lefts[tags++] = left;
    }

    /** Once per picture, after water, smoke and clouds, which would paint over the tags, and before the hand. */
    public static void frame(Minecraft game) {
        int count = tags;
        tags = 0;
        if (count == 0 || !Mod.TNT_TIMER.enabled || game.options.hideGui) return;
        Mod cfg = Mod.TNT_TIMER;
        TextRenderer font = game.textRenderer;
        int from = StudioColors.argb(cfg.get(2)), to = StudioColors.argb(cfg.get(3));
        float size = .0266667F * cfg.get(4) * .01F, full = full();
        GlStateManager.disableLighting();
        GlStateManager.enableDepthTest();
        GlStateManager.depthMask(false);
        GlStateManager.disableCull();
        GlStateManager.enableBlend();
        GlStateManager.blendFuncSeparate(770, 771, 1, 0);
        for (int i = 0; i < count; i++) {
            String s = label(lefts[i]);
            int width = font.getWidth(s), half = width / 2;
            GlStateManager.pushMatrix();
            GlStateManager.translatef((float) at[i * 3], (float) at[i * 3 + 1] + 1.2F + 9 * size, (float) at[i * 3 + 2]);
            GlStateManager.rotatef(-yaw, 0, 1, 0);
            GlStateManager.rotatef(game.options.perspective == 2 ? -pitch : pitch, 1, 0, 0);
            GlStateManager.scalef(-size, -size, size);
            if (cfg.get(5) != 0) {
                GlStateManager.disableTexture();
                GlStateManager.color4f(.031F, .024F, .027F, .55F);
                GL11.glBegin(GL11.GL_QUADS);
                GL11.glVertex3f(-half - 3, -2, 0); GL11.glVertex3f(-half - 3, 10, 0); GL11.glVertex3f(width - half + 2, 10, 0); GL11.glVertex3f(width - half + 2, -2, 0);
                GL11.glEnd();
            }
            GlStateManager.enableTexture();
            GlStateManager.color4f(1, 1, 1, 1);
            font.draw(s, -half, 0, 0xff000000 | blend(from, to, 1 - lefts[i] / full));
            GlStateManager.popMatrix();
        }
        GlStateManager.enableTexture();
        GlStateManager.enableCull();
        GlStateManager.disableBlend();
        GlStateManager.depthMask(true);
        GlStateManager.color4f(1, 1, 1, 1);
    }

    /** Ticks left, in between two ticks too. The set difference counts only where the server said nothing. */
    static float left(int fuse, float delta) { return fuse + 1 - delta + (told ? 0 : Mod.TNT_TIMER.get(6)); }
    private static float full() { return Math.max(1, told ? base : VANILLA + Mod.TNT_TIMER.get(6)); }

    /** Rounded up, so it never reads zero before the bang. */
    static String label(float left) {
        boolean ticks = Mod.TNT_TIMER.get(0) != 0;
        int places = ticks ? 0 : Mod.TNT_TIMER.get(1), unit = places == 0 ? 1 : places == 1 ? 10 : 100;
        int n = (int) Math.ceil((ticks ? left : left / 20) * unit - 1e-3F);
        int key = n << 3 | places << 1 | (ticks ? 1 : 0);
        if (key == textKey) return text;
        textKey = key;
        String s = Integer.toString(n / unit);
        if (places != 0) { String rest = Integer.toString(n % unit); s += places == 2 && rest.length() == 1 ? ".0" + rest : "." + rest; }
        return text = ticks ? s : s + "s";
    }

    /** Mixed as light, so green to red goes through yellow and not through brown. */
    static int blend(int from, int to, float k) {
        k = Math.max(0, Math.min(1, k));
        int out = 0;
        for (int shift = 16; shift >= 0; shift -= 8) {
            float a = from >> shift & 255, b = to >> shift & 255;
            out |= Math.round((float) Math.sqrt(a * a + (b * b - a * a) * k)) << shift;
        }
        return out;
    }
}
