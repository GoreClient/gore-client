package gg.gore.client.studio;

import gg.gore.client.studio.StudioConfig.Mod;
import java.nio.FloatBuffer;
import net.minecraft.client.render.world.WorldRenderer;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.util.math.Box;
import org.lwjgl.opengl.GL11;

/** Draw-time styling only. No new target selection, simulation, packets or retained entities. */
public final class StudioVisuals {
    private StudioVisuals() {}

    private static float unit(float value) {
        return value > 0f ? Math.min(value, 1f) : 0f;
    }

    private static float channel(int color, int shift) {
        return (color >>> shift & 255) / 255f;
    }

    private static void paint(int color, float scale, float alpha) {
        GL11.glColor4f(channel(color,16)*scale, channel(color,8)*scale, channel(color,0)*scale, alpha);
    }

    // The selection has already passed vanilla's block, world-border and camera tests.
    // Only change state inside the existing untextured, blended, depth-read-only draw.
    public static void highlight(Box box) {
        Mod cfg = Mod.BLOCK_HIGHLIGHT;
        if (!cfg.enabled) {
            WorldRenderer.renderOutlineShape(box);
            return;
        }
        GL11.glPushAttrib(GL11.GL_CURRENT_BIT | GL11.GL_ENABLE_BIT | GL11.GL_LINE_BIT | GL11.GL_POLYGON_BIT);
        try {
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            double extra=cfg.get(5)*.001;
            if(extra>0)box=box.grown(extra,extra,extra);
            float pulse=cfg.get(9)==0?1f:.7f+.3f*(float)Math.cos((System.nanoTime()%10000000000L)*cfg.get(9)*Math.PI/5000000000.0);
            if (cfg.get(4) > 0) {
                GL11.glEnable(GL11.GL_CULL_FACE);
                GL11.glCullFace(GL11.GL_BACK);
                paint(StudioColors.argb(cfg.get(3)), 1f, unit(pulse*cfg.get(4)/100f));
                fill(box);
            }
            if (cfg.get(1) > 0) {
                if(cfg.get(6)!=0){
                    GL11.glLineWidth(cfg.get(2)+2*cfg.get(8));
                    paint(StudioColors.argb(cfg.get(7)),1f,unit(pulse*cfg.get(1)/100f));
                    WorldRenderer.renderOutlineShape(box);
                }
                GL11.glLineWidth(Math.max(1, Math.min(4, cfg.get(2))));
                paint(StudioColors.argb(cfg.get(0)), 1f, unit(pulse*cfg.get(1)/100f));
                WorldRenderer.renderOutlineShape(box);
            }
        } finally {
            GL11.glPopAttrib();
        }
    }

    // Three corner bits choose max X/Y/Z. Each face winds outward.
    private static final int[] FACES = {
        0,1,5,4, 2,6,7,3, 0,2,3,1, 4,5,7,6, 0,4,6,2, 1,3,7,5
    };

    private static void fill(Box b) {
        GL11.glBegin(GL11.GL_QUADS);
        try {
            for (int c : FACES) {
                GL11.glVertex3d((c & 1) == 0 ? b.minX : b.maxX,
                        (c & 2) == 0 ? b.minY : b.maxY, (c & 4) == 0 ? b.minZ : b.maxZ);
            }
        } finally {
            GL11.glEnd();
        }
    }

    // Called immediately after the FOURTH vanilla hurt-tint write, not for the
    // alternate overlay (e.g. a primed creeper). Absolute puts leave flip() intact.
    public static void damage(FloatBuffer rgba, LivingEntity entity, float delta) {
        Mod cfg = Mod.DAMAGE_TINT;
        if (!cfg.enabled || cfg.get(entity instanceof PlayerEntity ? 4 : 5) == 0
                || rgba.position() != 4) return;
        int tint=entity.deathTicks>0&&cfg.get(9)!=0?10:
            cfg.get(7)!=0&&entity instanceof PlayerEntity&&((PlayerEntity)entity).isSwordBlocking()?8:0;
        int rgb = StudioColors.argb(cfg.get(tint));
        float alpha = unit(cfg.get(1)/100f);
        if (entity.deathTicks > 0) {
            if (cfg.get(3) != 0) alpha *= unit((20 - entity.deathTicks - unit(delta))/20f);
        } else if (cfg.get(2) != 0) {
            float elapsed=Math.max(0,entity.damagedTime-entity.damagedTimer+unit(delta));
            alpha *= unit(1-elapsed/Math.min(Math.max(1,entity.damagedTime),cfg.get(6)/50f));
        }
        rgba.put(0,channel(rgb,16));
        rgba.put(1,channel(rgb,8));
        rgba.put(2,channel(rgb,0));
        rgba.put(3,alpha);
    }

    private static final ThreadLocal<FloatBuffer> HURT = ThreadLocal.withInitial(() -> FloatBuffer.allocate(4));

    /** The same colour for a hurt player in one number, red in the lowest byte and the strength in the highest. */
    public static int damage(LivingEntity entity, float delta) {
        FloatBuffer c = HURT.get();
        c.clear();
        c.put(1f).put(0f).put(0f).put(0.3f);
        damage(c, entity, delta);
        return Math.round(c.get(0) * 255f) | Math.round(c.get(1) * 255f) << 8 | Math.round(c.get(2) * 255f) << 16 | Math.round(c.get(3) * 255f) << 24;
    }

    // SRC_COLOR + ONE squares the RGB contribution. Alpha alone cannot dim a
    // glint, so scale by sqrt(strength), keeping the incoming packed alpha.
    private static float strength(Mod cfg) {
        return (float)Math.sqrt(unit(cfg.get(1)/100f));
    }

    public static int itemGlint(int vanilla, boolean second) {
        Mod cfg = Mod.GLINT_COLOR;
        if (!cfg.enabled || cfg.get(2) == 0) return vanilla;
        int rgb = StudioColors.argb(cfg.get(second && cfg.get(4) != 0 ? 5 : 0));
        float scale = strength(cfg);
        int r = Math.round((rgb >>> 16 & 255)*scale);
        int g = Math.round((rgb >>> 8 & 255)*scale);
        int b = Math.round((rgb & 255)*scale);
        return (vanilla & 0xff000000) | (r << 16) | (g << 8) | b;
    }

    public static final net.minecraft.resource.Identifier GLINT = new net.minecraft.resource.Identifier("textures/misc/enchanted_item_glint.png");

    /** The colour of the glow on armour, red in the lowest byte. */
    public static int armorGlint() {
        Mod cfg = Mod.GLINT_COLOR;
        if (!cfg.enabled || cfg.get(3) == 0) return 0xff000000 | Math.round(.608f*255) << 16 | Math.round(.19f*255) << 8 | Math.round(.38f*255);
        int rgb = StudioColors.argb(cfg.get(0));
        float scale = .76f*strength(cfg)*255f;
        return 0xff000000 | Math.min(255,Math.round(channel(rgb,0)*scale)) << 16 | Math.min(255,Math.round(channel(rgb,8)*scale)) << 8
            | Math.min(255,Math.round(channel(rgb,16)*scale));
    }

    public static void armorColor() {
        Mod cfg = Mod.GLINT_COLOR;
        // Armor uses a separate 0.76 brightness factor in both texture passes.
        paint(StudioColors.argb(cfg.get(0)), .76f*strength(cfg), 1f);
    }
}
