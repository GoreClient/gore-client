package gg.gore.client.party;

import gg.gore.client.studio.StudioColors;
import gg.gore.client.studio.StudioConfig;
import gg.gore.client.studio.StudioConfig.Mod;
import gg.gore.client.studio.WaypointRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;
import org.lwjgl.opengl.GL11;

/**
 * Pings and team markers, drawn flat over the world view with the matrix the game already computed.
 * The team chevron follows the look of the Apollo team marker in PolyPlus by Polyfrost (GPL-3.0); the code is Gore's own.
 */
public final class PartyMarkers {
    private static final int[] MEMBERS = {0xfff2e9e1, 0xffef3030, 0xfff4b76b, 0xffa6caff, 0xffa9edcb, 0xffd9a0ff, 0xffffe066, 0xffff8fb0};
    private static final int[] KINDS = {0xfff2e9e1, 0xffef3030, 0xfff4b76b, 0xffd9b45a, 0xffb21818};
    private static final double[] at = new double[4];
    private static double width, height;
    private static int frame;

    private PartyMarkers() {}

    static int memberColor(int slot) { return MEMBERS[slot % MEMBERS.length]; }
    static int kindColor(int kind) { return KINDS[kind]; }

    /** False costs two field reads a frame; the view matrix is then not copied either. */
    public static boolean wanted() { return Mod.TEAM_TAGGER.enabled || Mod.PING.enabled && !Party.state.pings.isEmpty(); }

    public static void render(Minecraft game, float delta) {
        if (!wanted() || !WaypointRenderer.takeView()) return;
        if (game.world == null || game.player == null || game.screen != null || game.options.hideGui || game.options.debugEnabled) return;
        Entity view = game.getCamera();
        if (view == null) return;
        boolean team = TeamTagger.showing(game), pings = Pings.showing();
        double x = view.prevX + (view.x - view.prevX) * delta, y = view.prevY + (view.y - view.prevY) * delta, z = view.prevZ + (view.z - view.prevZ) * delta;
        Window window = new Window(game);
        width = window.getScaledWidth(); height = window.getScaledHeight();
        GlStateManager.disableCull();
        GlStateManager.enableBlend();
        GlStateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        GlStateManager.depthMask(false);
        GlStateManager.enableDepthTest();
        GlStateManager.matrixMode(GL11.GL_PROJECTION);
        GlStateManager.pushMatrix();
        GlStateManager.loadIdentity();
        GlStateManager.ortho(0, width, height, 0, -1, 1);
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);
        GlStateManager.pushMatrix();
        GlStateManager.loadIdentity();
        try {
            if (team) team(game, delta, x, y, z);
            if (pings) {
                GlStateManager.disableDepthTest();
                pings(game, view, x, y, z);
            }
        } finally {
            GlStateManager.popMatrix();
            GlStateManager.matrixMode(GL11.GL_PROJECTION);
            GlStateManager.popMatrix();
            GlStateManager.matrixMode(GL11.GL_MODELVIEW);
            GlStateManager.enableDepthTest();
            GlStateManager.enableTexture();
            GlStateManager.enableCull();
            GlStateManager.disableBlend();
            GlStateManager.depthMask(true);
            GlStateManager.color4f(1, 1, 1, 1);
        }
    }

    private static void team(Minecraft game, float delta, double x, double y, double z) {
        Mod cfg = Mod.TEAM_TAGGER;
        boolean server = ServerTeam.team() && !ServerTeam.mates.isEmpty();
        frame++;
        for (PlayerEntity p : game.world.players) {
            ServerTeam.Mate mate = server ? ServerTeam.of(p) : null;
            if (mate != null) mate.frame = frame;   // the game has them, so their own position counts, and whether they may be seen
            if (!TeamTagger.shown(game, p)) continue;
            int kind = TeamTagger.relation(game, p);
            if (kind == TeamTagger.NONE) continue;
            double dx = p.prevX + (p.x - p.prevX) * delta - x, dy = p.prevY + (p.y - p.prevY) * delta - y, dz = p.prevZ + (p.z - p.prevZ) * delta - z;
            if (!WaypointRenderer.project(dx, dy + p.height + .95, dz, width, height, at)) continue;
            double far = Math.sqrt(dx * dx + dy * dy + dz * dz);
            // The hand pass clears depth afterwards, so depth testing here hides the marker behind blocks.
            boolean through = kind == TeamTagger.PARTY && (cfg.get(2) != 0 || far > 64 && cfg.get(8) != 0) || kind == TeamTagger.TEAM && mate != null;
            boolean own = kind == TeamTagger.TEAM && mate != null && mate.rgb != -1;
            marker(game, far, through, own ? mate.rgb : StudioColors.argb(cfg.get(4 + kind)), cfg.get(3) != 0 && far >= 8 ? Math.round(far) + "m" : null, 0xfff2e9e1);
        }
        long now = System.nanoTime();
        if (server) for (ServerTeam.Mate m : ServerTeam.mates.values()) {
            if (m.frame == frame || !m.here() || m.id.equals(game.player.getUuid())) continue;
            double k = m.along(now), dx = m.x0 + (m.x - m.x0) * k - x, dy = m.y0 + (m.y - m.y0) * k - y, dz = m.z0 + (m.z - m.z0) * k - z;
            if (!WaypointRenderer.project(dx, dy + 2.75, dz, width, height, at)) continue;
            m.metres = away(game, m.name, dx, dy, dz, m.rgb == -1 ? StudioColors.argb(cfg.get(5)) : m.rgb, m.metres, m.label);
            m.label = label;
        }
        if (Party.state.spots.isEmpty() || !TeamTagger.far()) return;
        long age = game.world.getTime();
        String realm = Party.realm(game);
        int dim = game.world.dimension.getId();
        for (PartyState.Spot s : Party.state.spots.values()) {
            if (realm == null || !s.here(realm, dim, age, now) || TeamTagger.loaded(game, s.from) || server && ServerTeam.mates.containsKey(s.from.uuid)) continue;
            double k = s.along(now), dx = s.x0 + (s.x - s.x0) * k - x, dy = s.y0 + (s.y - s.y0) * k - y, dz = s.z0 + (s.z - s.z0) * k - z;
            if (!WaypointRenderer.project(dx, dy + 2.75, dz, width, height, at)) continue;
            s.metres = away(game, s.from.name, dx, dy, dz, StudioColors.argb(cfg.get(4)), s.metres, s.label);
            s.label = label;
        }
    }

    private static String label;
    /** Someone the game itself does not have. Gives the distance back and leaves its text in label, so it is built again only when it changes. */
    private static long away(Minecraft game, String name, double dx, double dy, double dz, int rgb, long metres, String text) {
        double far = Math.sqrt(dx * dx + dy * dy + dz * dz);
        long now = Math.round(far);
        label = now == metres && text != null ? text : now + "m";
        // There is no name tag out there, so the name shows while you look that way.
        boolean named = name != null && Math.hypot(at[0] - width / 2, at[1] - height / 2) < 40, distance = Mod.TEAM_TAGGER.get(3) != 0;
        marker(game, far, true, rgb, named ? distance ? name + "  " + label : name : distance ? label : null, 0xffb9aea8);
        return now;
    }

    /** A chevron at the projected point, with an optional line of text above it. */
    private static void marker(Minecraft game, double far, boolean through, int rgb, String text, int ink) {
        if (through) GlStateManager.disableDepthTest(); else GlStateManager.enableDepthTest();
        double size = Mod.TEAM_TAGGER.get(7) * .01 * Math.max(3.2, 7.5 - far * .07);
        GlStateManager.disableTexture();
        chevron(at[0], at[1], -at[2], size + 1.2, 0x080607, .8F);
        chevron(at[0], at[1], -at[2], size, rgb, 1);
        if (text == null) return;
        GlStateManager.enableTexture();
        GlStateManager.pushMatrix();
        GlStateManager.translated(at[0], at[1] - (size + 1.2) * 1.62 - 9, -at[2]);
        game.textRenderer.drawWithShadow(text, -game.textRenderer.getWidth(text) / 2F, 0, ink);
        GlStateManager.popMatrix();
    }

    /** Two slanted bars that meet at the bottom point (x, y). */
    private static void chevron(double x, double y, double z, double s, int rgb, float alpha) {
        double t = s * .62;
        tint(rgb, alpha);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glVertex3d(x - s, y - s - t, z); GL11.glVertex3d(x - s, y - s, z); GL11.glVertex3d(x, y, z); GL11.glVertex3d(x, y - t, z);
        GL11.glVertex3d(x, y - t, z); GL11.glVertex3d(x, y, z); GL11.glVertex3d(x + s, y - s, z); GL11.glVertex3d(x + s, y - s - t, z);
        GL11.glEnd();
    }

    private static void pings(Minecraft game, Entity view, double x, double y, double z) {
        long now = System.nanoTime(), life = Pings.life();
        String realm = Party.realm(game);
        TextRenderer text = game.textRenderer;
        for (PartyState.Ping p : Party.state.pings) {
            long age = now - p.born;
            if (age >= life || !Pings.visible(game, p, realm)) continue;
            float in = StudioConfig.reducedMotion ? 1 : Math.min(1, age / 150_000_000F), alpha = in * Math.min(1, (life - age) / 500_000_000F);
            if (alpha < .04F) continue;
            double dx = p.x - x, dy = p.y + .5 - y, dz = p.z - z, size = Mod.PING.get(1) * .01;
            boolean seen = WaypointRenderer.project(dx, dy, dz, width, height, at);
            double sx = at[0], sy = at[1];
            GlStateManager.disableTexture();
            if (!seen) {
                // at[3] is negative behind the camera, where the projected direction is mirrored.
                double ax = sx - width / 2, ay = sy - height / 2;
                if (at[3] < 0) { ax = -ax; ay = -ay; }
                double len = Math.hypot(ax, ay);
                if (len < 1e-3) { ax = 0; ay = len = 1; }
                // Keep clear of the hotbar and status rows at the bottom.
                double k = Math.min((width / 2 - 16) / Math.max(1e-6, Math.abs(ax)), (height / 2 - (ay > 0 ? 64 : 16)) / Math.max(1e-6, Math.abs(ay)));
                arrow(width / 2 + ax * k, height / 2 + ay * k, ax / len, ay / len, 7 * size, KINDS[p.kind], alpha);
                continue;
            }
            double r = 6 * size * (1.6 - .6 * in);
            tint(0x080607, alpha * .85F); diamond(sx, sy, r + 1.5);
            tint(KINDS[p.kind], alpha); diamond(sx, sy, r);
            tint(0x080607, alpha); diamond(sx, sy, r * .42);
            long metres = Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz));
            if (metres != p.metres) { p.metres = metres; p.label = p.from.name + (p.kind == 0 ? "" : "  " + PartyState.KIND_NAMES[p.kind]) + "  " + metres + "m"; }
            int a = Math.max(4, Math.round(alpha * 255)), w = text.getWidth(p.label) + 8;
            GlStateManager.enableTexture();
            GlStateManager.pushMatrix();
            GlStateManager.translated(Math.max(1, Math.min(width - w * size - 1, sx - w * size / 2)), sy < 30 * size ? sy + r + 4 : sy - r - 17 * size, 0);
            GlStateManager.scaled(size, size, 1);
            GuiElement.fill(0, 0, w, 13, a * 3 / 4 << 24 | 0x080607);
            GuiElement.fill(0, 12, w, 13, a << 24 | memberColor(p.from.slot) & 0xffffff);
            GlStateManager.enableBlend();
            text.drawWithShadow(p.label, 4, 2, a << 24 | 0xf2f4f6);
            GlStateManager.popMatrix();
        }
    }

    private static void diamond(double x, double y, double r) {
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glVertex3d(x - r, y, 0); GL11.glVertex3d(x, y + r, 0); GL11.glVertex3d(x + r, y, 0); GL11.glVertex3d(x, y - r, 0);
        GL11.glEnd();
    }
    private static void arrow(double x, double y, double dx, double dy, double s, int rgb, float alpha) {
        for (int i = 0; i < 2; i++) {
            double r = i == 0 ? s + 1.8 : s;
            tint(i == 0 ? 0x080607 : rgb, alpha);
            GL11.glBegin(GL11.GL_TRIANGLES);
            GL11.glVertex3d(x + dx * r, y + dy * r, 0);
            GL11.glVertex3d(x - dx * r * .6 - dy * r * .8, y - dy * r * .6 + dx * r * .8, 0);
            GL11.glVertex3d(x - dx * r * .6 + dy * r * .8, y - dy * r * .6 - dx * r * .8, 0);
            GL11.glEnd();
        }
    }
    private static void tint(int rgb, float alpha) {
        GlStateManager.color4f((rgb >> 16 & 255) / 255F, (rgb >> 8 & 255) / 255F, (rgb & 255) / 255F, alpha);
    }
}
