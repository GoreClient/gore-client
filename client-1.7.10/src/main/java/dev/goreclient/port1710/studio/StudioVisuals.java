package dev.goreclient.port1710.studio;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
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
    public static void highlight(Box box, int vanilla) {
        Mod cfg = Mod.BLOCK_HIGHLIGHT;
        if (!cfg.enabled) {
            WorldRenderer.renderOutline(box,vanilla);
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
                    WorldRenderer.renderOutline(box,-1);
                }
                GL11.glLineWidth(Math.max(1, Math.min(4, cfg.get(2))));
                paint(StudioColors.argb(cfg.get(0)), 1f, unit(pulse*cfg.get(1)/100f));
                WorldRenderer.renderOutline(box,-1);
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

    /** The same colour as damage() sets, red in the lowest byte. */
    public static int damageColor(float r,float g,float b,float a, LivingEntity entity, float delta) {
        Mod cfg = Mod.DAMAGE_TINT;
        if (!cfg.enabled || cfg.get(entity instanceof PlayerEntity ? 4 : 5) == 0) return pack(r,g,b,a);
        int rgb = StudioColors.argb(cfg.get(damageTint(cfg, entity)));
        return pack(channel(rgb,16), channel(rgb,8), channel(rgb,0), damageAlpha(cfg, entity, delta));
    }

    private static int pack(float r,float g,float b,float a) {
        return Math.round(unit(r)*255f) | Math.round(unit(g)*255f)<<8 | Math.round(unit(b)*255f)<<16 | Math.round(unit(a)*255f)<<24;
    }

    private static int damageTint(Mod cfg, LivingEntity entity) {
        return entity.deathTicks>0&&cfg.get(9)!=0?10:
            cfg.get(7)!=0&&entity instanceof PlayerEntity&&((PlayerEntity)entity).isSwordBlocking()?8:0;
    }

    private static float damageAlpha(Mod cfg, LivingEntity entity, float delta) {
        float alpha = unit(cfg.get(1)/100f);
        if (entity.deathTicks > 0) {
            if (cfg.get(3) != 0) alpha *= unit((20 - entity.deathTicks - unit(delta))/20f);
        } else if (cfg.get(2) != 0) {
            float elapsed=Math.max(0,entity.damagedTime-entity.damagedTimer+unit(delta));
            alpha *= unit(1-elapsed/Math.min(Math.max(1,entity.damagedTime),cfg.get(6)/50f));
        }
        return alpha;
    }

    public static void damage(float r,float g,float b,float a, LivingEntity entity, float delta) {
        Mod cfg = Mod.DAMAGE_TINT;
        if (!cfg.enabled || cfg.get(entity instanceof PlayerEntity ? 4 : 5) == 0) {
            GL11.glColor4f(r,g,b,a);
            return;
        }
        paint(StudioColors.argb(cfg.get(damageTint(cfg, entity))),1f,damageAlpha(cfg, entity, delta));
    }

    public static final net.minecraft.client.resource.Identifier GLINT=new net.minecraft.client.resource.Identifier("textures/misc/enchanted_item_glint.png");

    /** The colour of the glow on armour, red in the lowest byte. */
    public static int armorGlint() {
        Mod cfg=Mod.GLINT_COLOR;
        if (!cfg.enabled || cfg.get(3)==0) return 0xff000000 | Math.round(.608f*255)<<16 | Math.round(.19f*255)<<8 | Math.round(.38f*255);
        int rgb=StudioColors.argb(cfg.get(0));
        float scale=(float)Math.sqrt(unit(cfg.get(1)/100f));
        return 0xff000000 | Math.min(255,Math.round((rgb&255)*scale))<<16 | Math.min(255,Math.round((rgb>>8&255)*scale))<<8
            | Math.min(255,Math.round((rgb>>16&255)*scale));
    }

    public static void glint(boolean armor,boolean second,float r,float g,float b,float a) {
        Mod cfg=Mod.GLINT_COLOR;
        if (!cfg.enabled || cfg.get(armor?3:2)==0) {
            GL11.glColor4f(r,g,b,a);
            return;
        }
        float scale=(float)Math.sqrt(unit(cfg.get(1)/100f));
        int shade = !armor && second && cfg.get(4)!=0 ? 5:0;
        paint(StudioColors.argb(cfg.get(shade)),scale,a);
    }
}
