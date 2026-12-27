package gg.gore.client.studio;

import gg.gore.client.party.PartyMarkers;
import java.nio.FloatBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.entity.Entity;
import org.lwjgl.opengl.GL11;

/** Local, saved points only. The pin, label and stem all use the scene depth
 * buffer before the hand pass. Neither the vanilla HUD nor its cache is involved. */
public final class WaypointRenderer {
    private static final double[] clip = new double[16];
    private static final Marker[] markers = new Marker[Waypoints.LIMIT];
    private static final Marker[] visible = new Marker[Waypoints.LIMIT];
    private static boolean captured, view;

    private WaypointRenderer() {}

    /** Camera.setup already queried both matrices for gluUnProject. Compose P*M
     * with absolute reads; do not disturb GLU's buffer positions or query GL. */
    public static void capture(FloatBuffer model, FloatBuffer projection) {
        captured = StudioConfig.Mod.WAYPOINTS.enabled && model.remaining() >= 16 && projection.remaining() >= 16;
        view = PartyMarkers.wanted() && model.remaining() >= 16 && projection.remaining() >= 16;
        if (!captured && !view) return;
        int p = projection.position();
        for (int col = 0; col < 16; col += 4) {
            int m = model.position() + col;
            double a = model.get(m), b = model.get(m+1), c = model.get(m+2), d = model.get(m+3);
            for (int r = 0; r < 4; r++) {
                clip[col+r] = projection.get(p+r)*a + projection.get(p+r+4)*b
                    + projection.get(p+r+8)*c + projection.get(p+r+12)*d;
            }
        }
    }

    /** True once per captured view, for the party and team markers drawn after the waypoints. */
    public static boolean takeView() { boolean fresh = view; view = false; return fresh; }

    /** Screen x, y, depth and w of a point relative to the view origin. False when it is not on screen; x and y are then only a direction. */
    public static boolean project(double dx, double dy, double dz, double width, double height, double[] out) {
        double w = clip[3]*dx + clip[7]*dy + clip[11]*dz + clip[15];
        double u = clip[0]*dx + clip[4]*dy + clip[8]*dz + clip[12];
        double v = clip[1]*dx + clip[5]*dy + clip[9]*dz + clip[13];
        double z = clip[2]*dx + clip[6]*dy + clip[10]*dz + clip[14];
        double safe = Math.abs(w) < 1e-6 ? 1e-6 : w;
        out[0] = (.5 + .5*u/safe)*width;
        out[1] = (.5 - .5*v/safe)*height;
        out[2] = Math.min(1, z/safe);
        out[3] = w;
        return w > 0 && Math.abs(u) <= w && Math.abs(v) <= w && z >= -w;
    }

    public static void render(Minecraft game, float delta) {
        if (!captured) return;
        captured = false; // one fresh transform per view, including stereo
        if (!StudioConfig.Mod.WAYPOINTS.enabled || game.world == null || game.screen != null
                || game.options.hideGui || game.options.debugEnabled || game.width <= 0 || game.height <= 0) return;
        Entity view = game.getCamera();
        Waypoints.Point[] points = Waypoints.current(game);
        if (view == null || points.length == 0) return;

        // Use the same interpolated origin as renderWorldBorder and the terrain
        // frustum. Eye height and third-person displacement are already in M.
        double x = view.prevX + (view.x - view.prevX)*delta;
        double y = view.prevY + (view.y - view.prevY)*delta;
        double z = view.prevZ + (view.z - view.prevZ)*delta;
        Window window = new Window(game);
        double width = window.getScaledWidth(), height = window.getScaledHeight();
        int count = 0;
        for (int i = 0; i < points.length; i++) {
            Waypoints.Point point = points[i];
            Marker marker = markers[i];
            if (marker == null) markers[i] = marker = new Marker();
            double dx = point.x + .5 - x, dy = point.y - y, dz = point.z + .5 - z;
            if (!marker.project(dx, dy + 1.5, dz, width, height)) continue;
            marker.update(point, dx*dx + dy*dy + dz*dz);
            // Nearest visible label wins if several points coincide. No cutoff
            // by creation order: even a crowded point still gets its own pin.
            int j = count++;
            while (j > 0 && visible[j-1].distance2 > marker.distance2) {
                visible[j] = visible[j-1];
                j--;
            }
            visible[j] = marker;
        }

        GlStateManager.enableDepthTest();
        GlStateManager.depthMask(false);
        GlStateManager.disableCull();
        GlStateManager.enableBlend();
        GlStateManager.blendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        GlStateManager.disableTexture();
        try {
            drawStems(points, x, y, z);
            if (count > 0) drawPins(game.textRenderer, width, height, count);
        } finally {
            // Restore the world pass's post-translucency state for the hand.
            GlStateManager.enableTexture();
            GlStateManager.enableCull();
            GlStateManager.disableBlend();
            GlStateManager.depthMask(true);
            GlStateManager.color4f(1, 1, 1, 1);
        }
    }

    /** One untextured batch of ground diamonds and short crossed vertical
     * ribbons. Frustum and terrain clipping are the world's, not screen-space. */
    private static void drawStems(Waypoints.Point[] points, double x, double y, double z) {
        GL11.glBegin(GL11.GL_QUADS);
        for (Waypoints.Point point : points) {
            double a = point.x + .5 - x, b = point.y + .05 - y, c = point.z + .5 - z;
            if (a*a + b*b + c*c < .16) continue; // do not put a ribbon inside the player
            tint(StudioColors.argb(point.color), .72f);
            GL11.glVertex3d(a-.28,b,c); GL11.glVertex3d(a,b,c+.28);
            GL11.glVertex3d(a+.28,b,c); GL11.glVertex3d(a,b,c-.28);
            GL11.glVertex3d(a-.036,b,c); GL11.glVertex3d(a+.036,b,c);
            GL11.glVertex3d(a+.014,b+1.45,c); GL11.glVertex3d(a-.014,b+1.45,c);
            GL11.glVertex3d(a,b,c-.036); GL11.glVertex3d(a,b,c+.036);
            GL11.glVertex3d(a,b+1.45,c+.014); GL11.glVertex3d(a,b+1.45,c-.014);
        }
        GL11.glEnd();
    }

    private static void drawPins(TextRenderer text, double width, double height, int count) {
        GlStateManager.matrixMode(GL11.GL_PROJECTION);
        GlStateManager.pushMatrix();
        GlStateManager.loadIdentity();
        GlStateManager.ortho(0, width, height, 0, -1, 1);
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);
        GlStateManager.pushMatrix();
        try {
            GlStateManager.loadIdentity();
            GL11.glBegin(GL11.GL_QUADS);
            for (int i = count-1; i >= 0; i--) {
                Marker m = visible[i];
                tint(0x101016, .9f);
                m.diamond(5);
                tint(StudioColors.argb(m.point.color), 1);
                m.diamond(4);
                tint(0xffffff, .94f);
                m.diamond(1.5);
            }
            GL11.glEnd();
            GlStateManager.enableTexture();
            for (int i = 0; i < count; i++) {
                Marker m = visible[i];
                m.showLabel = m.placeLabel(text, width, i);
                if (!m.showLabel) continue;
                GlStateManager.pushMatrix();
                try {
                    GlStateManager.translated(m.left, m.top, -m.depth);
                    GuiElement.fill(0, 0, m.labelWidth, 13, 0xb8101016);
                    text.drawWithShadow(m.label, 4, 3, 0xfffaf8f6);
                } finally {
                    GlStateManager.popMatrix();
                }
            }
        } finally {
            GlStateManager.popMatrix();
            GlStateManager.matrixMode(GL11.GL_PROJECTION);
            GlStateManager.popMatrix();
            GlStateManager.matrixMode(GL11.GL_MODELVIEW);
        }
    }

    private static void tint(int rgb, float alpha) {
        GlStateManager.color4f(((rgb >> 16) & 255)/255f, ((rgb >> 8) & 255)/255f, (rgb & 255)/255f, alpha);
    }

    private static final class Marker {
        Waypoints.Point point;
        String label;
        long metres;
        double x, y, depth, distance2, left, top;
        int labelWidth;
        boolean showLabel;

        boolean project(double dx, double dy, double dz, double width, double height) {
            double w = clip[3]*dx + clip[7]*dy + clip[11]*dz + clip[15];
            if (!(w > 0)) return false;
            double u = clip[0]*dx + clip[4]*dy + clip[8]*dz + clip[12];
            double v = clip[1]*dx + clip[5]*dy + clip[9]*dz + clip[13];
            double z = clip[2]*dx + clip[6]*dy + clip[10]*dz + clip[14];
            if (!(Math.abs(u) <= w && Math.abs(v) <= w && z >= -w)) return false;
            x = (.5 + .5*u/w)*width;
            y = (.5 - .5*v/w)*height;
            // A distant pin may touch the sky plane, never jump in front of
            // nearer terrain. Ortho negates Z, hence -depth when drawing.
            depth = Math.min(1, z/w);
            return true;
        }

        void update(Waypoints.Point next, double squared) {
            distance2 = squared;
            long rounded = Math.round(Math.sqrt(squared));
            if (point != next || rounded != metres) {
                point = next;
                metres = rounded;
                label = point.name + "  " + metres + " m";
            }
        }

        void diamond(double size) {
            GL11.glVertex3d(x-size,y,-depth); GL11.glVertex3d(x,y+size,-depth);
            GL11.glVertex3d(x+size,y,-depth); GL11.glVertex3d(x,y-size,-depth);
        }

        boolean placeLabel(TextRenderer text, double width, int index) {
            labelWidth = text.getWidth(label) + 8;
            left = Math.max(1, Math.min(width-labelWidth-1, x-labelWidth*.5));
            top = y < 22 ? y+8 : y-21;
            for (int j = 0; j < index; j++) {
                Marker other = visible[j];
                if (other.showLabel && Math.abs(top-other.top)<15 && left<other.left+other.labelWidth+2
                        && left+labelWidth+2>other.left) return false;
            }
            return true;
        }
    }
}
