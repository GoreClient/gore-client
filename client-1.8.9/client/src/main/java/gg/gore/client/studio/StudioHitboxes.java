package gg.gore.client.studio;

import gg.gore.client.studio.StudioConfig.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ExperienceOrbEntity;
import net.minecraft.entity.FishingBobberEntity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.decoration.DecorationEntity;
import net.minecraft.entity.living.ArmorStandEntity;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.mob.MobEntity;
import net.minecraft.entity.living.mob.monster.Monster;
import net.minecraft.entity.living.mob.monster.ZombieEntity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.entity.projectile.FireballEntity;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.entity.projectile.SmallFireballEntity;
import net.minecraft.entity.projectile.ThrownEntity;
import net.minecraft.entity.projectile.WitherSkullEntity;
import net.minecraft.item.BowItem;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;

/** Decoration of the existing vanilla debug pass only. Never mutates a shape
 * or enumerates the world. Settings indices are persisted; append new fields. */
public final class StudioHitboxes {
    private StudioHitboxes() {}

    // Specialized cases precede their broader parents. Each entity has one
    // independent switch, so disabling mobs cannot silently hide zombies.
    static int category(Entity entity, Entity player) {
        if (entity == player) return 8;
        if (entity instanceof PlayerEntity) return 7;
        if (entity instanceof ZombieEntity) return 9;
        if (entity instanceof Monster) return 10;
        if (entity instanceof MobEntity) return 11;
        if (entity instanceof ArrowEntity) return 12;
        if (entity instanceof ItemEntity) {
            ItemStack stack = ((ItemEntity)entity).getItem();
            return stack != null && stack.getItem() instanceof BowItem ? 13 : 19;
        }
        if (entity instanceof WitherSkullEntity) return 15;
        if (entity instanceof FireballEntity || entity instanceof SmallFireballEntity) return 14;
        if (entity instanceof ThrownEntity || entity instanceof ProjectileEntity || entity instanceof FishingBobberEntity) return 16;
        if (entity instanceof ArmorStandEntity) return 17;
        if (entity instanceof DecorationEntity) return 18;
        if (entity instanceof ExperienceOrbEntity) return 20;
        return 21;
    }

    /** Accurate size, like PolyHitbox: the game's own hit check (GameRenderer.pick) grows the box by the pick radius.
     * Drops, XP and flying arrows cannot be hit at all, so theirs stays as it is. */
    public static Box shape(Entity entity, boolean accurate) {
        Box box = entity.getShape();
        double grow = accurate && entity.hasCollision() ? entity.getPickRadius() : 0;
        return grow == 0 ? box : box.grown(grow, grow, grow);
    }

    public static void draw(Entity entity, double x, double y, double z, float delta) {
        Minecraft game = Minecraft.getInstance();
        Mod cfg = Mod.HITBOX;
        if (game.options.hideGui || entity.isInvisible() || cfg.get(category(entity, game.player)) == 0) return;
        Box b = shape(entity, cfg.get(25) != 0);
        // Match the dispatcher's interpolated render-space translation exactly.
        double x0 = b.minX - entity.x + x, x1 = b.maxX - entity.x + x;
        double y0 = b.minY - entity.y + y, y1 = b.maxY - entity.y + y;
        double z0 = b.minZ - entity.z + z, z1 = b.maxZ - entity.z + z;
        float opacity = cfg.get(1) * .01f;
        // Isolate raw GL from GlStateManager's cache. Test the ordinary scene
        // depth; do not write depth or draw through opaque blocks.
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_TEXTURE_BIT
                | GL11.GL_LINE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_LIGHTING_BIT);
        try {
            GL13.glActiveTexture(GL13.GL_TEXTURE1);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(false);
            GL11.glEnable(GL11.GL_BLEND);
            GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ZERO, GL11.GL_ONE);
            gg.gore.client.performance.WorldShade.sync();
            GL11.glLineWidth(cfg.get(2));
            if (cfg.get(23) > 0) {
                tint(cfg.get(24), cfg.get(23) * .01f);
                faces(x0, y0, z0, x1, y1, z1);
            }
            if (cfg.get(22) != 0) {
                tint(cfg.get(0), opacity);
                outline(x0, y0, z0, x1, y1, z1);
            }
            if (cfg.get(3) != 0 && entity instanceof LivingEntity) {
                tint(cfg.get(4), opacity);
                ring(x0, y + entity.getEyeHeight(), z0, x1, z1);
            }
            if (cfg.get(5) != 0) {
                Vec3d view = entity.getRotationVec(delta);
                double eye = y + entity.getEyeHeight();
                tint(cfg.get(6), opacity);
                GL11.glBegin(GL11.GL_LINES);
                GL11.glVertex3d(x, eye, z);
                GL11.glVertex3d(x + view.x * 2, eye + view.y * 2, z + view.z * 2);
                GL11.glEnd();
            }
        } finally {
            GL11.glPopAttrib();
            gg.gore.client.performance.WorldShade.sync();
        }
    }

    private static void tint(int code, float alpha) {
        int c = StudioColors.argb(code);
        GL11.glColor4f((c >> 16 & 255) / 255f, (c >> 8 & 255) / 255f, (c & 255) / 255f, alpha);
    }

    private static void ring(double x0, double y, double z0, double x1, double z1) {
        GL11.glBegin(GL11.GL_LINE_LOOP);
        GL11.glVertex3d(x0,y,z0); GL11.glVertex3d(x1,y,z0);
        GL11.glVertex3d(x1,y,z1); GL11.glVertex3d(x0,y,z1);
        GL11.glEnd();
    }

    private static void outline(double x0, double y0, double z0, double x1, double y1, double z1) {
        ring(x0, y0, z0, x1, z1);
        ring(x0, y1, z0, x1, z1);
        GL11.glBegin(GL11.GL_LINES);
        GL11.glVertex3d(x0,y0,z0); GL11.glVertex3d(x0,y1,z0);
        GL11.glVertex3d(x1,y0,z0); GL11.glVertex3d(x1,y1,z0);
        GL11.glVertex3d(x1,y0,z1); GL11.glVertex3d(x1,y1,z1);
        GL11.glVertex3d(x0,y0,z1); GL11.glVertex3d(x0,y1,z1);
        GL11.glEnd();
    }

    private static void faces(double x0, double y0, double z0, double x1, double y1, double z1) {
        GL11.glEnable(GL11.GL_CULL_FACE);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glVertex3d(x0,y0,z0); GL11.glVertex3d(x1,y0,z0); GL11.glVertex3d(x1,y0,z1); GL11.glVertex3d(x0,y0,z1);
        GL11.glVertex3d(x0,y1,z0); GL11.glVertex3d(x0,y1,z1); GL11.glVertex3d(x1,y1,z1); GL11.glVertex3d(x1,y1,z0);
        GL11.glVertex3d(x0,y0,z0); GL11.glVertex3d(x0,y1,z0); GL11.glVertex3d(x1,y1,z0); GL11.glVertex3d(x1,y0,z0);
        GL11.glVertex3d(x0,y0,z1); GL11.glVertex3d(x1,y0,z1); GL11.glVertex3d(x1,y1,z1); GL11.glVertex3d(x0,y1,z1);
        GL11.glVertex3d(x0,y0,z0); GL11.glVertex3d(x0,y0,z1); GL11.glVertex3d(x0,y1,z1); GL11.glVertex3d(x0,y1,z0);
        GL11.glVertex3d(x1,y0,z0); GL11.glVertex3d(x1,y1,z0); GL11.glVertex3d(x1,y1,z1); GL11.glVertex3d(x1,y0,z1);
        GL11.glEnd();
    }
}
