package dev.goreclient.port1710.performance;

import dev.goreclient.port1710.mixin.BlockItemBlock;
import dev.goreclient.port1710.mixin.EntityDispatcherAccess;
import dev.goreclient.port1710.mixin.EntityRendererAccess;
import dev.goreclient.port1710.mixin.PlayerRendererAccess;
import dev.goreclient.port1710.studio.GoreCloudCosmetics;
import dev.goreclient.port1710.studio.GoreCosmetics;
import dev.goreclient.port1710.studio.StudioConfig.Mod;
import dev.goreclient.port1710.studio.StudioVisuals;
import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.RemoteClientPlayerEntity;
import net.minecraft.client.render.ItemInHandRenderer;
import net.minecraft.client.render.block.BlockRenderer;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.PlayerRenderer;
import net.minecraft.client.render.model.Model;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.model.entity.HumanoidModel;
import net.minecraft.client.render.platform.GLX;
import net.minecraft.client.render.texture.Sprite;
import net.minecraft.client.render.texture.TextureManager;
import net.minecraft.client.render.texture.TextureUtil;
import net.minecraft.client.resource.Identifier;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.ArmorItem__Tier;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.PotionItem;
import net.minecraft.item.UseAction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

/**
 * 1.7.10 copy of the 1.8.9 class of the same name. Other players, worked out on several cores (Vulkan engine only).
 * Helper threads start on them as soon as the camera of a frame is set, while the game thread goes through the ground:
 * pose, place, light, armour, held item, shadow, and where each body part is. Nothing in the world changes while a frame
 * is drawn, so they may read it. After the last entity all of them are drawn together, one draw per picture, and the game
 * thread does what is left per player: cape, arrows, head block, name.
 *
 * The pose comes from the game's own setupAnimation, on models each thread has for itself. Everything unusual is drawn the
 * way it always was: dying, invisible, asleep and riding players, and everybody when another mod changes how players are drawn.
 */
public final class PlayerCrowd {
    /** Rows per player at most: 7 of the body, 20 of the armour, 17 for the red flash, 2 of the held item. */
    private static final int LIMIT = 256, MOST = 48, INTS = 16;
    /** Pieces of ground a shadow can lie on, at most. */
    private static final int SHADES = 18, SHADE = 24;
    private static final float SCALE = 0.0625f;
    private static final boolean ENABLED = NativeParts.ON && Streams.ON && !Boolean.getBoolean("gore.performance.playerCrowd.forceOff") && ownCode();
    private static final boolean VERIFY = Boolean.getBoolean("gore.performance.playerCrowd.verify");

    private static final class Look {
        PlayerRenderer renderer;
        HumanoidModel model;
        boolean fits;
        float shadowSize, shadowDarkness;
        int checked = -1;
        /** Meshes of the body in the order they are drawn, and of the armour: 0 to 6 the wide one, 7 to 13 the one for trousers. */
        final int[] body = new int[7], worn = new int[14];
    }

    /** Added to RemoteClientPlayerEntity: what we know about a player stays with it. */
    public interface Holder { Job gore1710$job(); }

    public static final class Job {
        /** Not about a player at all, but some particles. */
        ParticleCrowd.Piece piece;
        // From the game thread.
        RemoteClientPlayerEntity player;
        /** The frame this is about, and whether the game wants the player drawn in it. */
        int frame = -1;
        boolean wanted;
        /** Behind walls since (see Walls): only the name is drawn. */
        boolean hidden;
        long asked, open;
        /** Looked up again twenty times a second. */
        long looked;
        Look look;
        Identifier skin;
        boolean cape;
        // From whoever worked it out.
        /** Not worked out: behind the camera; has to be drawn the usual way. */
        boolean behind, usual;
        double x, y, z;
        float turn;
        int first, rows, parts, runs, light;
        /** A row (counted from the first of this player) and a mesh per part; bit set: it glows. */
        final int[] row = new int[MOST], mesh = new int[MOST];
        int glow;
        /** Which picture the parts up to an end have. */
        final Identifier[] picture = new Identifier[9];
        final int[] end = new int[9];
        /** Hurt: the same parts again, over the others in the colour of the flash. */
        final int[] flash = new int[MOST * 2];
        int flashes;
        final double[] at = new double[12];
        float progress, speed, bob, headTurn, pitch, swing;
        boolean sneaking, bow, burning;
        int hand;
        final float[] arm = new float[6];
        boolean arrows, skull;
        /** The held item: up to two pictures over each other, or the game thread has to draw it. */
        boolean item, itemGlows, itemUsual;
        int itemParts, atlas;
        int itemGlow;
        /** The shadow, four corners per quad as Models.text takes them. */
        final int[] shade = new int[SHADES * SHADE];
        int shades;

        void part(int row, int mesh) {
            this.row[parts] = row;
            this.mesh[parts++] = mesh;
        }

        void flash(int row, int mesh) {
            flash[flashes * 2] = row;
            flash[flashes++ * 2 + 1] = mesh;
        }

        void picture(Identifier id) {
            picture[runs] = id;
            end[runs++] = parts;
        }
    }

    /** The shape of a flat picture in the hand, made by the game thread. */
    private static final class Flat {
        float u0, v0, u1, v1;
        int mesh, glow, epoch;
    }

    private static final ConcurrentHashMap<Sprite, Flat> FLATS = new ConcurrentHashMap<>();
    /** The shape the glow of every item has. */
    private static volatile int glowMesh, glowEpoch = -1;

    /** What a thread needs to work players out. */
    private static final class Hand {
        final HumanoidModel model = new HumanoidModel(0f), armor = new HumanoidModel(0f);
        final ModelPart[] parts = seven(model), armorParts = seven(armor);
        final int[] rows = new int[MOST * INTS];
        final float[] keys = new float[MOST * 6];
        final int[] colors = new int[MOST];
        final boolean[] red = new boolean[MOST];
        final double[] arm = new double[12], hold = new double[12];
        final IntBuffer out = ROWS.asIntBuffer();
        int count;

        void work(Job j, boolean all) {
            if (j.piece != null) {
                j.piece.work();
                return;
            }
            try { j.usual = !player(j, all); }
            catch (Throwable t) {
                j.usual = true;
                report(t);
            }
        }

        private boolean player(Job j, boolean all) {
            RemoteClientPlayerEntity p = j.player;
            float delta = DELTA;
            count = 0;
            j.rows = j.parts = j.runs = j.glow = j.itemParts = j.shades = j.flashes = 0;
            j.x = p.prevX + (p.x - p.prevX) * delta - atX;
            j.y = p.prevY + (p.y - p.prevY) * delta - atY;
            j.z = p.prevZ + (p.z - p.prevZ) * delta - atZ;
            j.turn = p.lastYaw + (p.yaw - p.lastYaw) * delta;
            // The camera looks along -z.
            j.behind = !all && VIEW[8] * j.x + VIEW[9] * (j.y + 1.0) + VIEW[10] * j.z + VIEW[11] > 4.0;
            if (j.behind) return true;
            if (p.deathTicks > 0 || p.vehicle != null || p.isInvisible() || p.isSleeping() || p.isBaby()) return false;
            String name = p.getName();
            // Upside down, and ears.
            if (name == null || name.contains("Dinnerbone") || name.contains("Grumm") || name.equals("deadmau5")) return false;

            double floor = j.y;
            j.sneaking = p.isSneaking();
            j.y -= p.eyeHeight;
            if (j.sneaking) j.y -= 0.125;
            float body = turned(p.lastBodyYaw, p.bodyYaw, delta);
            j.headTurn = turned(p.lastHeadYaw, p.headYaw, delta) - body;
            j.pitch = p.lastPitch + (p.pitch - p.lastPitch) * delta;
            j.bob = p.ticks + delta;
            float speed = p.lastWalkAnimationSpeed + (p.walkAnimationSpeed - p.lastWalkAnimationSpeed) * delta;
            j.progress = p.walkAnimationProgress - p.walkAnimationSpeed * (1f - delta);
            j.speed = speed > 1f ? 1f : speed;
            j.swing = p.getAttackAnimationProgress(delta);
            j.burning = p.isOnFire();
            j.light = j.burning ? 15728880 : p.getLightLevel(delta);
            place(j, 180f - body);

            ItemStack held = p.inventory.getSelectedItem();
            j.bow = false;
            j.hand = held == null ? 0 : 1;
            if (held != null && p.getItemUseTimer() > 0) {
                UseAction use = held.getUseAction();
                if (use == UseAction.BLOCK) j.hand = 3;
                else if (use == UseAction.BOW) j.bow = true;
            }
            pose(model, j);
            keep(model.rightArm, j.arm);
            boolean hurt = p.damagedTimer > 0;
            int flash = hurt ? StudioVisuals.damageColor(p.getBrightness(delta), 0f, 0f, 0.4f, p, delta) : 0;
            int[] mesh = j.look.body;
            for (int i = 0; i < 7; i++) {
                j.part(row(j, parts[i], -1, false), mesh[i]);
                if (hurt) j.flash(row(j, parts[i], flash, true), mesh[i]);
            }
            j.picture(j.skin);
            j.skull = false;

            boolean posed = false;
            for (int slot = 0; slot < 4; slot++) {
                ItemStack stack = p.inventory.getArmor(3 - slot);
                if (stack == null) continue;
                Item worn = stack.getItem();
                if (!(worn instanceof ArmorItem)) {
                    if (slot == 0) j.skull = worn instanceof BlockItem || worn == Items.SKULL;
                    continue;
                }
                if (!posed) {
                    pose(armor, j);
                    posed = true;
                }
                ArmorItem item = (ArmorItem) worn;
                int material = item.material, inner = slot == 2 ? 1 : 0;
                boolean leather = item.getTier() == ArmorItem__Tier.CLOTH, glows = stack.hasEnchantments();
                if (material < 0 || material >= PICTURES.length / 2) return false;
                int color = -1;
                if (leather) {
                    int c = item.getColor(stack);
                    color = c >> 16 & 255 | c & 0xff00 | (c & 255) << 16 | 0xff000000;
                }
                for (int pass = leather ? 0 : 1; pass < 2; pass++) {
                    for (int i = 0; i < 7; i++) {
                        if ((WORN[slot] >> i & 1) == 0) continue;
                        // The glow lies on the last pass only, once.
                        if (glows && pass == 1) j.glow |= 1 << j.parts;
                        int shape = j.look.worn[inner * 7 + i];
                        j.part(row(j, armorParts[i], pass == 0 ? color : -1, false), shape);
                        if (hurt && pass == 1) j.flash(row(j, armorParts[i], flash, true), shape);
                    }
                    j.picture(pass == 0 || !leather ? PICTURES[material * 2 + inner] : OVERLAYS[inner]);
                }
            }
            j.arrows = p.getStuckArrows() > 0;
            j.item = held != null;
            j.itemUsual = j.item && !item(j, held);
            if (SHADOWS && !j.burning && !shadow(j, floor)) return false;

            j.rows = count;
            j.first = USED.getAndAdd(count);
            out.position(j.first * INTS);
            out.put(rows, 0, count * INTS);
            return true;
        }

        /** The held item, if it is a flat picture whose shape is known. */
        private boolean item(Job j, ItemStack stack) {
            RemoteClientPlayerEntity p = j.player;
            if (p.fishingBobber != null) return false;
            Item item = stack.getItem();
            if (item instanceof BlockItem) {
                Block block = ((BlockItemBlock) item).gore1710$block();
                if (block.getRenderLayer() != 0 || stack.getAtlasType() == 0 && BlockRenderer.isItem3d(block.getRenderType())) return false;
            }
            j.atlas = stack.getAtlasType();
            if (j.atlas < 0 || j.atlas > 1) return false;
            j.itemGlows = stack.hasEnchantmentGlint();
            if (j.itemGlows && glowEpoch != NativeParts.epoch) return false;
            int pictures = item.isLayered() ? 2 : 1;
            turn(arm, j.at, j.arm[0] * SCALE, j.arm[1] * SCALE, j.arm[2] * SCALE, j.arm[3], j.arm[4], j.arm[5], 1.0);
            double[] h = item == Items.BOW ? BOW : item.isWielded() ? WIELDED[(item.isFlippedWhenWielded() ? 1 : 0)
                    | (p.getItemUseTimer() > 0 && stack.getUseAction() == UseAction.BLOCK ? 2 : 0)] : SMALL;
            multiply(hold, arm, h);
            for (int i = 0; i < pictures; i++) {
                Sprite sprite = p.getItemSprite(stack, i);
                Flat flat = sprite == null ? null : FLATS.get(sprite);
                if (flat == null || flat.epoch != NativeParts.epoch || flat.mesh == 0 || flat.u0 != sprite.getUMin() || flat.v0 != sprite.getVMin()
                        || flat.u1 != sprite.getUMax() || flat.v1 != sprite.getVMax()) return false;
                Integer liquid = null;
                if (item instanceof PotionItem && i == 0 && (liquid = LIQUIDS.get(stack.getMetadata())) == null) return false;
                int c = liquid != null ? liquid : item.getColorTint(stack, i), o = count * INTS;
                for (int k = 0; k < 12; k++) rows[o + k] = bits(hold[k]);
                rows[o + 12] = 0xff000000 | c & 0xff00 | c >> 16 & 255 | (c & 255) << 16;
                rows[o + 13] = j.light;
                rows[o + 14] = rows[o + 15] = 0;
                j.row[j.parts + i] = count++;
                j.mesh[j.parts + i] = flat.mesh;
                if (i == 0) j.itemGlow = flat.glow;
            }
            j.itemParts = pictures;
            return true;
        }

        /** The round shadow on the blocks below, as EntityRenderer draws it. */
        private boolean shadow(Job j, double floor) {
            RemoteClientPlayerEntity p = j.player;
            double dx = p.x - atX, dy = p.y - atY, dz = p.z - atZ;
            float size = j.look.shadowSize, strength = (float) ((1.0 - (dx * dx + dy * dy + dz * dz) / 256.0) * j.look.shadowDarkness);
            if (size <= 0f || strength <= 0f || NEAR_SHADOWS && j.x * j.x + floor * floor + j.z * j.z > 24.0 * 24.0) return true;
            World world = p.world;
            double up = p.getShadowHeightOffset();
            double wx = p.prevX + (p.x - p.prevX) * DELTA, wy = p.prevY + (p.y - p.prevY) * DELTA, wz = p.prevZ + (p.z - p.prevZ) * DELTA;
            int x0 = MathHelper.floor(wx - size), x1 = MathHelper.floor(wx + size), y0 = MathHelper.floor(wy + up - size), y1 = MathHelper.floor(wy + up),
                    z0 = MathHelper.floor(wz - size), z1 = MathHelper.floor(wz + size);
            double ox = j.x - wx, oy = floor - wy, oz = j.z - wz;
            for (int bx = x0; bx <= x1; bx++) for (int by = y0; by <= y1; by++) for (int bz = z0; bz <= z1; bz++) {
                Block block = world.getBlock(bx, by - 1, bz);
                if (block.getMaterial() == Material.AIR || world.getRawBrightness(bx, by, bz) <= 3 || !block.isCube()) continue;
                double alpha = (strength - (floor + up - (by + oy)) / 2.0) * 0.5 * world.getBrightness(bx, by, bz);
                if (alpha < 0.0) continue;
                if (alpha > 1.0) alpha = 1.0;
                if (j.shades == SHADES) return false;
                double ax = bx + block.getMinX() + ox, cx = bx + block.getMaxX() + ox, y = by + block.getMinY() + oy + 0.015625,
                        az = bz + block.getMinZ() + oz, cz = bz + block.getMaxZ() + oz;
                // Only as far as the round picture goes: left of it the engine paints white (see `text` there), for the lines under a text.
                ax = Math.max(ax, j.x - size); cx = Math.min(cx, j.x + size); az = Math.max(az, j.z - size); cz = Math.min(cz, j.z + size);
                if (ax >= cx || az >= cz) continue;
                float u0 = (float) ((j.x - ax) / 2.0 / size + 0.5), u1 = Math.max(1e-4f, (float) ((j.x - cx) / 2.0 / size + 0.5)),
                        v0 = (float) ((j.z - az) / 2.0 / size + 0.5), v1 = (float) ((j.z - cz) / 2.0 / size + 0.5);
                int color = (int) ((float) alpha * 255f) << 24 | 0xffffff, o = j.shades++ * SHADE;
                corner(j.shade, o, ax, y, az, u0, v0, color);
                corner(j.shade, o + 6, ax, y, cz, u0, v1, color);
                corner(j.shade, o + 12, cx, y, cz, u1, v1, color);
                corner(j.shade, o + 18, cx, y, az, u1, v0, color);
            }
            return true;
        }

        private void corner(int[] to, int o, double x, double y, double z, float u, float v, int color) {
            to[o] = bits(x); to[o + 1] = bits(y); to[o + 2] = bits(z);
            to[o + 3] = Float.floatToRawIntBits(u); to[o + 4] = Float.floatToRawIntBits(v);
            to[o + 5] = color;
        }

        private void pose(HumanoidModel m, Job j) {
            m.attackAnimationProgress = j.swing;
            m.riding = m.isBaby = false;
            m.itemInLeftHand = 0;
            m.itemInRightHand = j.hand;
            m.sneaking = j.sneaking;
            m.aimingBow = j.bow;
            m.setupAnimation(j.progress, j.speed, j.bob, j.headTurn, j.pitch, SCALE, j.player);
        }

        /** The row of a part; parts that move together (a hat and its head, a boot and its leg) share one. */
        private int row(Job j, ModelPart part, int color, boolean flash) {
            float tx = part.translateX + part.x * SCALE, ty = part.translateY + part.y * SCALE, tz = part.translateZ + part.z * SCALE;
            float rx = part.rotationX, ry = part.rotationY, rz = part.rotationZ;
            float[] k = keys;
            for (int i = 0, o = 0; i < count; i++, o += 6)
                if (colors[i] == color && red[i] == flash && k[o] == tx && k[o + 1] == ty && k[o + 2] == tz && k[o + 3] == rx && k[o + 4] == ry && k[o + 5] == rz) return i;
            int o = count * 6;
            k[o] = tx; k[o + 1] = ty; k[o + 2] = tz; k[o + 3] = rx; k[o + 4] = ry; k[o + 5] = rz;
            colors[count] = color;
            red[count] = flash;
            turn(hold, j.at, tx, ty, tz, rx, ry, rz, SCALE);
            for (int i = 0, to = count * INTS; i < 12; i++) rows[to + i] = bits(hold[i]);
            rows[count * INTS + 12] = color;
            rows[count * INTS + 13] = j.light;
            rows[count * INTS + 14] = Float.floatToRawIntBits(j.bob);
            rows[count * INTS + 15] = 0;
            return count++;
        }
    }

    /** Which parts (see seven) a piece covers: helmet, chest, trousers, boots. */
    private static final int[] WORN = {0b1000001, 0b0001110, 0b0110010, 0b0110000};
    private static final Identifier[] PICTURES = new Identifier[10], OVERLAYS = new Identifier[2];
    static {
        String[] materials = {"leather", "chainmail", "iron", "diamond", "gold"};
        for (int m = 0; m < 5; m++) for (int inner = 0; inner < 2; inner++)
            PICTURES[m * 2 + inner] = new Identifier("textures/models/armor/" + materials[m] + "_layer_" + (inner + 1) + ".png");
        for (int inner = 0; inner < 2; inner++) OVERLAYS[inner] = new Identifier("textures/models/armor/leather_layer_" + (inner + 1) + "_overlay.png");
    }

    // From the arm to a flat item: what PlayerRenderer and ItemInHandRenderer do with the matrix one after the other.
    private static final double[] BOW = held(new double[][]{{0, 0, 0.125, 0.3125}, {2, -20}, {4, 0.625, -0.625, 0.625}, {1, -100}, {2, 45}}),
            SMALL = held(new double[][]{{0, 0.25, 0.1875, -0.1875}, {4, 0.375, 0.375, 0.375}, {3, 60}, {1, -90}, {3, 20}});
    private static final double[][] WIELDED = new double[4][];
    static {
        double[][] turned = {{3, 180}, {0, 0, -0.125, 0}}, blocking = {{0, 0.05, 0, -0.1}, {2, -50}, {1, -10}, {3, -60}},
                end = {{0, 0, 0.1875, 0}, {4, 0.625, -0.625, 0.625}, {1, -100}, {2, 45}};
        for (int i = 0; i < 4; i++) {
            List<double[]> all = new java.util.ArrayList<>();
            if ((i & 1) != 0) all.addAll(java.util.Arrays.asList(turned));
            if ((i & 2) != 0) all.addAll(java.util.Arrays.asList(blocking));
            all.addAll(java.util.Arrays.asList(end));
            WIELDED[i] = held(all.toArray(new double[0][]));
        }
    }

    /** Steps: 0 move; 1, 2, 3 turn around x, y, z in degrees; 4 resize. */
    private static double[] held(double[][] steps) {
        double[] m = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0};
        m = step(m, 0, -0.0625, 0.4375, 0.0625);
        for (double[] s : steps) m = step(m, (int) s[0], s[1], s.length > 2 ? s[2] : 0, s.length > 2 ? s[3] : 0);
        m = step(m, 0, 0, -(double) 0.3f, 0);
        m = step(m, 4, 1.5, 1.5, 1.5);
        m = step(m, 2, 50, 0, 0);
        m = step(m, 3, 335, 0, 0);
        return step(m, 0, -0.9375, -0.0625, 0);
    }

    private static double[] step(double[] m, int kind, double a, double b, double c) {
        double s = Math.sin(Math.toRadians(a)), k = Math.cos(Math.toRadians(a));
        double[] by = kind == 0 ? new double[]{1, 0, 0, a, 0, 1, 0, b, 0, 0, 1, c} : kind == 1 ? new double[]{1, 0, 0, 0, 0, k, -s, 0, 0, s, k, 0}
                : kind == 2 ? new double[]{k, 0, s, 0, 0, 1, 0, 0, -s, 0, k, 0} : kind == 3 ? new double[]{k, -s, 0, 0, s, k, 0, 0, 0, 0, 1, 0}
                : new double[]{a, 0, 0, 0, 0, b, 0, 0, 0, 0, c, 0};
        double[] to = new double[12];
        multiply(to, m, by);
        return to;
    }

    private static void multiply(double[] to, double[] m, double[] h) {
        for (int r = 0; r < 12; r += 4) {
            double x = m[r], y = m[r + 1], z = m[r + 2];
            for (int c = 0; c < 4; c++) to[r + c] = x * h[c] + y * h[4 + c] + z * h[8 + c];
            to[r + 3] += m[r + 3];
        }
    }

    private static final ByteBuffer ROWS = ByteBuffer.allocateDirect(ENABLED ? LIMIT * MOST * INTS * 4 : 0).order(ByteOrder.nativeOrder());
    private static final AtomicInteger USED = new AtomicInteger();
    private static final Job[] JOBS = new Job[LIMIT];
    /** All three only go up and wrap around; a job's place on the list is its number modulo LIMIT. */
    private static final AtomicInteger NEXT = new AtomicInteger(), DONE = new AtomicInteger();
    private static volatile int given;
    private static volatile boolean open;
    private static int start;

    private static final Hand OWN = ENABLED ? new Hand() : null;
    private static final Helper[] HELPERS = new Helper[ENABLED ? Math.max(0, Integer.getInteger("gore.performance.crowdHelpers", helpers())) : 0];
    private static final Look[] LOOKS = {new Look(), new Look(), new Look(), new Look()};
    private static int frame;
    private static final double[] VIEW = new double[12];
    private static final FloatBuffer MATRIX = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer();

    private PlayerCrowd() {}

    private static int helpers() {
        int threads = Runtime.getRuntime().availableProcessors();
        return threads >= 8 ? 3 : threads >= 6 ? 2 : threads >= 4 ? 1 : 0;
    }

    private static ModelPart[] seven(HumanoidModel m) {
        return new ModelPart[]{m.head, m.body, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg, m.hat};
    }

    private static float turned(float from, float to, float delta) {
        float turn = to - from;
        while (turn < -180f) turn += 360f;
        while (turn >= 180f) turn -= 360f;
        return from + delta * turn;
    }

    private static void keep(ModelPart part, float[] to) {
        to[0] = part.x; to[1] = part.y; to[2] = part.z;
        to[3] = part.rotationX; to[4] = part.rotationY; to[5] = part.rotationZ;
    }

    /** From the player to the eye: what the renderer does with the matrix before it draws the body. */
    private static void place(Job j, float turn) {
        double angle = turn * Math.PI / 180.0, s = Math.sin(angle) * 0.9375f, c = Math.cos(angle) * 0.9375f, k = 0.9375f;
        double x = (float) j.x, y = (float) j.y + k * 1.5078125f, z = (float) j.z;
        double[] v = VIEW, m = j.at;
        for (int r = 0; r < 12; r += 4) {
            double a = v[r], b = v[r + 1], d = v[r + 2];
            m[r] = d * s - a * c;
            m[r + 1] = -k * b;
            m[r + 2] = a * s + d * c;
            m[r + 3] = a * x + b * y + d * z + v[r + 3];
        }
    }

    private static int bits(double v) { return Float.floatToRawIntBits((float) v); }

    /** at, then moved, turned around z, y and x, and resized. */
    private static void turn(double[] to, double[] at, double tx, double ty, double tz, float rx, float ry, float rz, double size) {
        double sx = sine(rx), cx = cosine(rx), sy = sine(ry), cy = cosine(ry), sz = sine(rz), cz = cosine(rz);
        double m00 = cz * cy, m01 = cz * sy * sx - sz * cx, m02 = cz * sy * cx + sz * sx,
                m10 = sz * cy, m11 = sz * sy * sx + cz * cx, m12 = sz * sy * cx - cz * sx, m20 = -sy, m21 = cy * sx, m22 = cy * cx;
        for (int r = 0; r < 12; r += 4) {
            double a = at[r], b = at[r + 1], c = at[r + 2];
            to[r] = size * (a * m00 + b * m10 + c * m20);
            to[r + 1] = size * (a * m01 + b * m11 + c * m21);
            to[r + 2] = size * (a * m02 + b * m12 + c * m22);
            to[r + 3] = at[r + 3] + a * tx + b * ty + c * tz;
        }
    }

    private static double sine(float angle) { return angle == 0f ? 0.0 : Math.sin(angle); }

    private static double cosine(float angle) { return angle == 0f ? 1.0 : Math.cos(angle); }

    /** For the frame being worked out: how far between two ticks, where the camera is. Only changed while no helper has work. */
    private static float DELTA;
    /** The game keeps the colours of potions in a table that only its own thread may use. */
    private static final ConcurrentHashMap<Integer, Integer> LIQUIDS = new ConcurrentHashMap<>();
    private static double atX, atY, atZ;
    private static boolean SHADOWS, NEAR_SHADOWS;
    private static boolean staged, again;
    private static final Job[] ORDER = new Job[LIMIT], PIECES = new Job[64];
    private static int ordered;
    private static long looked;

    static void view(double[] to) {
        MATRIX.clear();
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, MATRIX);
        for (int r = 0; r < 3; r++) for (int c = 0; c < 4; c++) to[r * 4 + c] = MATRIX.get(c * 4 + r);
    }

    /**
     * As soon as the camera of a frame is set: the helpers start on all players around, while the game thread goes through
     * the ground. Who of them is really drawn turns out later.
     */
    public static void stage(float delta) {
        staged = false;
        Minecraft game = Minecraft.getInstance();
        LivingEntity camera = game.camera;
        if (!ENABLED || broken || camera == null || game.world == null) return;
        long from = TIMES ? System.nanoTime() : 0;
        join();
        NativeParts.frame();
        frame++;
        start = given;
        USED.set(0);
        ordered = 0;
        again = some = false;
        DELTA = delta;
        atX = camera.prevX + (camera.x - camera.prevX) * delta;
        atY = camera.prevY + (camera.y - camera.prevY) * delta;
        atZ = camera.prevZ + (camera.z - camera.prevZ) * delta;
        view(VIEW);
        EntityRenderDispatcher dispatcher = EntityRenderDispatcher.INSTANCE;
        SHADOWS = game.options.fancyGraphics;
        NEAR_SHADOWS = RenderOptions.Feature.SHADOWS.enabled();
        long now = System.nanoTime();
        if (now - looked > 50_000_000L) looked = now;
        List<?> all = game.world.players;
        int n = given;
        for (int i = 0; i < all.size() && n - start < LIMIT; i++) {
            Object one = all.get(i);
            if (one.getClass() != RemoteClientPlayerEntity.class) continue;
            RemoteClientPlayerEntity p = (RemoteClientPlayerEntity) one;
            Job j = ((Holder) p).gore1710$job();
            // The list can have somebody twice, around a death for one. Two threads must never work on the same player.
            if (j.frame == frame) continue;
            if (j.looked != looked) {
                j.looked = looked;
                EntityRenderer renderer = dispatcher.getRenderer(p);
                j.look = renderer != null && renderer.getClass() == PlayerRenderer.class ? look((PlayerRenderer) renderer) : null;
                j.skin = p.getSkinTextureLocation();
                j.cape = cape(game, p);
            }
            if (j.look == null) continue;
            if (j.look.checked != frame) check(j.look);
            if (!j.look.fits) continue;
            if (p.ticks == 0) {
                p.prevX = p.x;
                p.prevY = p.y;
                p.prevZ = p.z;
            }
            j.player = p;
            some = true;
            if (hidden(j)) continue;
            if (HELPERS.length == 0) {
                // Nobody to work ahead: only those who are drawn, at the end.
                j.behind = true;
                n++;
                continue;
            }
            JOBS[n++ & LIMIT - 1] = j;
            if (n - start == 4) {
                given = n; // enough to be worth a second thread
                wake(1);
            }
        }
        if (FLATS.size() > 2048) FLATS.clear(); // pictures of packs that are gone
        staged = some;
        if (HELPERS.length == 0) return;
        for (int i = 0, more = n - start < LIMIT - 64 ? ParticleCrowd.stage(camera, delta, VIEW) : 0; i < more; i++) {
            Job j = PIECES[i];
            if (j == null) j = PIECES[i] = new Job();
            j.piece = ParticleCrowd.piece(i);
            JOBS[n++ & LIMIT - 1] = j;
        }
        given = n;
        if (n != start) wake(n - start > 8 ? HELPERS.length : 1);
        if (TIMES) Times.stage += System.nanoTime() - from;
    }

    /** Whether renderMore would draw a cape (see LocalWardrobe). */
    private static boolean cape(Minecraft game, RemoteClientPlayerEntity p) {
        if (!GoreCloudCosmetics.viewing() || Mod.CAPE_MOTION.enabled && Mod.CAPE_MOTION.get(6) == 0) return false;
        return p.hasCape() || GoreCosmetics.localTexture(p) != null || GoreCloudCosmetics.cape(game, p) != null
            || dev.goreclient.port1710.studio.OptifineCapes.of(p.getUuid(), p.getName()) != null;
    }

    /** Before the first entity. */
    static void begin(float delta) {
        if (!staged) stage(delta);
        if (!staged) return;
        view(SEEN);
        again = delta != DELTA || !java.util.Arrays.equals(SEEN, VIEW);
        DELTA_NOW = delta;
        open = true;
    }

    private static final double[] SEEN = new double[12];
    private static float DELTA_NOW;

    /** Whether at least one entity goes this way in this frame. */
    private static boolean some;

    /** Starts a new frame for this job. True: walls hid the player in the last one, so nobody works ahead on him. */
    private static boolean hidden(Job j) {
        boolean still = j.hidden && j.wanted && j.frame == frame - 1;
        j.frame = frame;
        j.wanted = false;
        if (still) j.behind = true;
        return still;
    }

    /** Behind walls: only the name, which shows through them. */
    private static void nameOnly(PlayerRenderer renderer, LivingEntity p, float delta) {
        int light = p.isOnFire() ? 15728880 : p.getLightLevel(delta);
        ArmorMerge.light(light & 0xffff, light >>> 16);
        GLX.multiTexCoord2f(GLX.GL_TEXTURE1, light & 0xffff, light >>> 16);
        GL11.glColor4f(1f, 1f, 1f, 1f);
        ((ArmorMerge.LaterName) renderer).gore1710$name(p, p.prevX + (p.x - p.prevX) * delta - EntityRenderDispatcher.offsetX,
                p.prevY + (p.y - p.prevY) * delta - EntityRenderDispatcher.offsetY - (p.isSneaking() ? 0.125 : 0.0), p.prevZ + (p.z - p.prevZ) * delta - EntityRenderDispatcher.offsetZ);
    }

    /** The same for those who are drawn the usual way. */
    private static boolean alone(Entity entity, float delta) {
        if (entity.getClass() != RemoteClientPlayerEntity.class) return false;
        RemoteClientPlayerEntity p = (RemoteClientPlayerEntity) entity;
        if (!Walls.hide(((Holder) p).gore1710$job(), p)) return false;
        EntityRenderer renderer = EntityRenderDispatcher.INSTANCE.getRenderer(p);
        if (renderer == null || renderer.getClass() != PlayerRenderer.class) return false;
        nameOnly((PlayerRenderer) renderer, p, delta);
        return true;
    }

    /** Puts a player on the list; false when it has to be drawn the usual way. */
    public static boolean take(Entity entity, float delta, boolean plainBox) {
        if (inside || plainBox || !(entity instanceof Holder)) return false;
        if (!ENABLED || broken) return alone(entity, delta);
        if (!open) return false;
        Job j = ((Holder) entity).gore1710$job();
        if (j.frame != frame || j.wanted) return false;
        j.wanted = true;
        j.hidden = Walls.hide(j, j.player);
        ORDER[ordered++] = j;
        return true;
    }

    private static Look look(PlayerRenderer renderer) {
        Look free = LOOKS[0];
        for (Look look : LOOKS) {
            if (look.renderer == renderer) return look;
            if (look.checked < free.checked) free = look;
        }
        free.renderer = renderer;
        free.checked = -1;
        return free;
    }

    /** Once a frame: is this still the renderer of the plain game, and which meshes do its parts have? */
    private static void check(Look look) {
        look.checked = frame;
        look.fits = false;
        PlayerRendererAccess renderer = (PlayerRendererAccess) look.renderer;
        HumanoidModel body = renderer.gore1710$player(), outer = renderer.gore1710$armor1(), inner = renderer.gore1710$armor2();
        if (body == null || body.getClass() != HumanoidModel.class || outer.getClass() != HumanoidModel.class || inner.getClass() != HumanoidModel.class) return;
        look.model = body;
        ModelPart[] parts = seven(body);
        for (ModelPart part : parts) if (!part.visible) return;
        look.shadowSize = ((EntityRendererAccess) look.renderer).gore1710$shadowSize();
        look.shadowDarkness = ((EntityRendererAccess) look.renderer).gore1710$shadowDarkness();
        look.fits = meshes(parts, look.body, 0) && meshes(seven(outer), look.worn, 0) && meshes(seven(inner), look.worn, 7);
    }

    private static boolean meshes(ModelPart[] parts, int[] to, int at) {
        for (ModelPart part : parts) {
            if (part.invisible || !ArmorMerge.plain(part)) return false;
            BakedPart baked = BakedPart.of(part);
            int mesh = baked == null ? 0 : baked.mesh();
            if (mesh == 0) return false;
            to[at++] = mesh;
        }
        return true;
    }

    /** Everything of one picture. */
    private static final class Pile {
        Identifier picture;
        /** Something else has to lie exactly on these parts: their faces must not be cut to what the picture shows. */
        boolean whole;
        /** Skins are mostly solid boxes, which are drawn with less work first. */
        boolean skin;
        /** The parts of these that glow, once there are some; unless whole. */
        Pile glow;
        int cut;
        int[] list = new int[128];
        int parts;

        Pile glow() {
            if (glow == null) glow = new Pile();
            return glow;
        }

        void add(int row, int mesh) {
            if (parts * 2 == list.length) list = java.util.Arrays.copyOf(list, parts * 4);
            list[parts * 2] = row;
            list[parts++ * 2 + 1] = mesh;
        }
    }

    private static Pile[] piles = new Pile[16];
    private static int pileCount;
    /** Number of a pile plus one, found by the hash of its picture. */
    private static final int[] FIND = new int[4096];
    private static final Pile GLOW = new Pile(), FLASH = new Pile();

    private static Pile pile(Identifier id, boolean whole) {
        for (int at = (id.hashCode() + (whole ? 1 : 0)) * 0x9E3779B1 >>> 20; ; at = at + 1 & FIND.length - 1) {
            int n = FIND[at];
            if (n == 0) {
                if (pileCount == piles.length) piles = java.util.Arrays.copyOf(piles, pileCount * 2);
                Pile pile = piles[pileCount];
                if (pile == null) pile = piles[pileCount] = new Pile();
                pile.picture = id;
                pile.whole = whole;
                pile.parts = 0;
                if (pile.glow != null) pile.glow.parts = 0;
                FIND[at] = ++pileCount;
                return pile;
            }
            Pile pile = piles[n - 1];
            if (pile.whole == whole && (pile.picture == id || pile.picture.equals(id))) return pile;
        }
    }

    private static boolean inside, broken;

    /** Until all jobs given out are done, with the game thread's help. */
    static void join() {
        int all = given;
        for (int n = NEXT.get(); n - all < 0; n = NEXT.get()) if (NEXT.compareAndSet(n, n + 1)) {
            OWN.work(JOBS[n & LIMIT - 1], false);
            DONE.incrementAndGet();
            if (TIMES) Times.own++;
        }
        long from = TIMES ? System.nanoTime() : 0;
        for (int spins = 0; DONE.get() - all < 0; ) if (++spins > 20000) Thread.yield();
        if (TIMES) Times.wait += System.nanoTime() - from;
    }

    /** The entities of a frame are over, or were left out: nobody works on players any more, and none is remembered. */
    public static void settle() {
        if (given != start) join();
        for (int n = start; n != given; n++) JOBS[n & LIMIT - 1] = null;
        start = given;
        for (int i = 0; i < ordered; i++) ORDER[i] = null;
        ordered = 0;
        open = staged = false;
    }

    /** After the last entity, before the armour of the others is drawn. */
    static void finish() {
        if (!open) return;
        open = staged = false;
        long from = TIMES ? System.nanoTime() : 0;
        join();
        long joined = TIMES ? System.nanoTime() : 0;
        EntityRenderDispatcher dispatcher = EntityRenderDispatcher.INSTANCE;
        if (again || EntityRenderDispatcher.offsetX != atX || EntityRenderDispatcher.offsetY != atY || EntityRenderDispatcher.offsetZ != atZ) {
            // Somebody moved the camera after the start of the frame.
            System.arraycopy(SEEN, 0, VIEW, 0, 12);
            DELTA = DELTA_NOW;
            atX = EntityRenderDispatcher.offsetX;
            atY = EntityRenderDispatcher.offsetY;
            atZ = EntityRenderDispatcher.offsetZ;
            USED.set(0);
            for (int i = 0; i < ordered; i++) if (!ORDER[i].hidden) OWN.work(ORDER[i], true);
            if (TIMES) Times.again++;
        } else for (int i = 0; i < ordered; i++) if (ORDER[i].behind && !ORDER[i].hidden) OWN.work(ORDER[i], true);
        inside = true;
        try {
            // After an error anywhere, what was worked out is not trusted: everybody the usual way.
            boolean fine = !broken && drawn();
            long after = TIMES ? System.nanoTime() : 0;
            for (int i = 0; i < ordered; i++) {
                Job j = ORDER[i];
                if (j.hidden && fine) nameOnly(j.look.renderer, j.player, DELTA);
                else if (j.usual || !fine) dispatcher.render(j.player, DELTA);
                else {
                    try { rest(dispatcher, j); }
                    catch (Throwable t) { report(t); }
                    if (VERIFY) Check.run(dispatcher, j);
                }
            }
            if (TIMES) Times.add(joined - from, after - joined, System.nanoTime() - after, ordered, given - start);
        } finally {
            inside = false;
            settle();
        }
    }

    private static final boolean TIMES = Boolean.getBoolean("gore.test.crowdTimes");

    /** Test only: where the game thread's time goes. */
    private static final class Times {
        static long stage, join, wait, draw, rest, own, again, players, staged;
        static int frames;

        static void add(long j, long d, long r, int n, int of) {
            join += j; draw += d; rest += r; players += n; staged += of;
            if (++frames < 5000) return;
            System.out.println("Gore crowd times, us per frame: stage " + us(stage) + ", join " + us(join) + " (waiting " + us(wait) + "), draw " + us(draw) + ", rest " + us(rest)
                    + "; players " + players / frames + " of " + staged / frames + ", " + own * 10 / frames / 10.0 + " worked out by the game thread, " + again + " frames twice");
            stage = join = wait = draw = rest = own = again = players = staged = frames = 0;
        }

        private static double us(long ns) { return ns / 100 / frames / 10.0; }
    }

    /** Whether a picture lies on the same parts as the one before it, like the second one of leather. */
    private static boolean twice(Job j, int run) {
        if (run < 1 || run >= j.runs) return false;
        int at = j.end[run - 1], before = run == 1 ? 0 : j.end[run - 2];
        return at < j.end[run] && before < at && j.row[at] == j.row[before] && j.mesh[at] == j.mesh[before];
    }

    /** The camera can be inside of somebody nearer than three blocks, who then has to be drawn with the inner sides. */
    private static final int CLOSE = Float.floatToRawIntBits(9f);
    /** Distance and place in ORDER. */
    private static final long[] NEAR = new long[LIMIT];

    /** False when it went wrong: then the game draws them, now and from now on. It must never end the game. */
    private static boolean drawn() {
        if (ordered == 0) return true;
        try {
            if (BREAK && frame > 2000) throw new IllegalStateException("test");
            draw();
            return true;
        } catch (Throwable t) {
            report(t);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glDepthMask(true);
            GL11.glDepthFunc(GL11.GL_LEQUAL);
            GL11.glAlphaFunc(GL11.GL_GREATER, 0.1f);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glEnable(GL11.GL_LIGHTING);
            return false;
        }
    }

    /** Test only: lets drawing fail once. */
    private static final boolean BREAK = Boolean.getBoolean("gore.test.crowdBreak");

    private static void draw() {
        if (USED.get() == 0) return;
        java.util.Arrays.fill(FIND, 0);
        pileCount = GLOW.parts = FLASH.parts = 0;
        for (int a = 0; a < 2; a++) ITEMS[a].parts = ITEM_GLOW[a].parts = OVER[a].parts = 0;
        int shades = 0, near = 0;
        for (int n = 0; n < ordered; n++) {
            Job j = ORDER[n];
            if (j.usual || j.hidden) continue;
            shades += j.shades;
            for (int i = 0; i < j.itemParts; i++) (i == 0 ? ITEMS : OVER)[j.atlas].add(j.first + j.row[j.parts + i], j.mesh[j.parts + i]);
            if (j.itemParts > 0 && j.itemGlows) ITEM_GLOW[j.atlas].add(j.first + j.row[j.parts], j.itemGlow);
            for (int i = 0; i < j.flashes; i++) FLASH.add(j.first + j.flash[i * 2], j.flash[i * 2 + 1]);
            double x = VIEW[0] * j.x + VIEW[1] * (j.y + 1.0) + VIEW[2] * j.z + VIEW[3], y = VIEW[4] * j.x + VIEW[5] * (j.y + 1.0) + VIEW[6] * j.z + VIEW[7],
                    z = VIEW[8] * j.x + VIEW[9] * (j.y + 1.0) + VIEW[10] * j.z + VIEW[11];
            NEAR[near++] = (long) Float.floatToRawIntBits((float) (x * x + y * y + z * z)) << 32 | n;
        }
        // Near ones first, and the skin before the armour, whose inside it hides: the card then leaves out much of what
        // ends up hidden.
        java.util.Arrays.sort(NEAR, 0, near);
        for (int armor = 0; armor < 2; armor++) for (int n = 0; n < near; n++) {
            Job j = ORDER[(int) NEAR[n]];
            for (int run = armor; run < (armor == 0 ? Math.min(1, j.runs) : j.runs); run++) {
                Pile pile = pile(j.picture[run], j.flashes > 0 || twice(j, run) || twice(j, run + 1) || NEAR[n] >>> 32 < CLOSE);
                pile.skin = run == 0;
                for (int i = run == 0 ? 0 : j.end[run - 1]; i < j.end[run]; i++) {
                    pile.add(j.first + j.row[i], j.mesh[i]);
                    if ((j.glow >> i & 1) != 0) (pile.whole ? GLOW : pile.glow()).add(j.first + j.row[i], j.mesh[i]);
                }
            }
        }
        NativeParts.send(ROWS, USED.get());
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL12.GL_RESCALE_NORMAL);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_LIGHTING);
        GL11.glDepthMask(true);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        try {
            boolean glows = false;
            for (int i = 0; i < pileCount; i++) {
                Pile pile = piles[i];
                Minecraft.getInstance().getTextureManager().bind(pile.picture);
                if (pile.whole) NativeParts.draw(pile.list, pile.parts, 1);
                else {
                    if (pile.skin) NativeParts.draw(pile.list, pile.parts, 1 | NativeParts.SOLID | NativeParts.CUT);
                    NativeParts.draw(pile.list, pile.parts, (pile.skin ? 1 | NativeParts.REST : 1) | NativeParts.CUT);
                }
                if (pile.glow != null && pile.glow.parts > 0) {
                    pile.cut = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D) << 8;
                    glows = true;
                }
            }
            if (glows || GLOW.parts > 0) {
                ArmorMerge.startGlow();
                for (int pass = 2; pass < 4; pass++) {
                    if (GLOW.parts > 0) NativeParts.draw(GLOW.list, GLOW.parts, pass);
                    for (int i = 0; i < pileCount; i++) {
                        Pile pile = piles[i];
                        if (pile.glow != null && pile.glow.parts > 0) NativeParts.draw(pile.glow.list, pile.glow.parts, pass | pile.cut);
                    }
                }
                ArmorMerge.endGlow();
            }
            for (int a = 0; a < 2; a++) if (ITEMS[a].parts > 0) items(a);
            if (FLASH.parts > 0) flash();
        } finally {
            GL11.glColor4f(1f, 1f, 1f, 1f);
            GL11.glDisable(GL12.GL_RESCALE_NORMAL);
            GL11.glEnable(GL11.GL_CULL_FACE);
            GL11.glPopMatrix();
        }
        if (shades > 0) shadows(shades);
    }

    /** Per atlas (blocks, items): the first pictures, what glows of them, and the second pictures. */
    private static final Pile[] ITEMS = {new Pile(), new Pile()}, ITEM_GLOW = {new Pile(), new Pile()}, OVER = {new Pile(), new Pile()};

    /** What ItemInHandRenderer sets around an item, once for all. */
    private static void items(int atlas) {
        TextureManager textures = Minecraft.getInstance().getTextureManager();
        Identifier picture = textures.getAtlas(atlas);
        textures.bind(picture);
        TextureUtil.m_23274534(false, false, 1f);
        NativeParts.draw(ITEMS[atlas].list, ITEMS[atlas].parts, 1);
        if (ITEM_GLOW[atlas].parts > 0) {
            GL11.glDepthFunc(GL11.GL_EQUAL);
            GL11.glDisable(GL11.GL_LIGHTING);
            textures.bind(StudioVisuals.GLINT);
            GL11.glEnable(GL11.GL_BLEND);
            GLX.blendFuncSeparate(768, 1, 1, 0);
            StudioVisuals.glint(false, false, 0.5f * 0.76f, 0.25f * 0.76f, 0.8f * 0.76f, 1f);
            GL11.glMatrixMode(GL11.GL_TEXTURE);
            for (int pass = 0; pass < 2; pass++) {
                GL11.glPushMatrix();
                GL11.glScalef(0.125f, 0.125f, 0.125f);
                float slide = Minecraft.getTime() % (pass == 0 ? 3000L : 4873L) / (pass == 0 ? 3000f : 4873f) * 8f;
                GL11.glTranslatef(pass == 0 ? slide : -slide, 0f, 0f);
                GL11.glRotatef(pass == 0 ? -50f : 10f, 0f, 0f, 1f);
                if (pass == 1 && Mod.GLINT_COLOR.enabled && Mod.GLINT_COLOR.get(2) != 0 && Mod.GLINT_COLOR.get(4) != 0)
                    StudioVisuals.glint(false, true, 1f, 1f, 1f, 1f);
                NativeParts.draw(ITEM_GLOW[atlas].list, ITEM_GLOW[atlas].parts, 6);
                GL11.glPopMatrix();
            }
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glEnable(GL11.GL_LIGHTING);
            GL11.glDepthFunc(GL11.GL_LEQUAL);
            textures.bind(picture);
        }
        if (OVER[atlas].parts > 0) NativeParts.draw(OVER[atlas].list, OVER[atlas].parts, 1);
        TextureUtil.resetTextureFilter();
    }

    /** The red over hurt players, as LivingEntityRenderer draws it: no pictures, only where the body is seen. */
    private static void flash() {
        GLX.activeTexture(GLX.GL_TEXTURE1);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GLX.activeTexture(GLX.GL_TEXTURE0);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(770, 771);
        GL11.glDepthFunc(GL11.GL_EQUAL);
        NativeParts.draw(FLASH.list, FLASH.parts, 1);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GLX.activeTexture(GLX.GL_TEXTURE1);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GLX.activeTexture(GLX.GL_TEXTURE0);
    }

    private static final Identifier SHADOW = new Identifier("textures/misc/shadow.png");
    private static ByteBuffer shadeRoom = ByteBuffer.allocateDirect(1 << 14).order(ByteOrder.nativeOrder());

    /** All shadows, with the camera's matrix in place. */
    private static void shadows(int quads) {
        if (shadeRoom.capacity() < quads * SHADE * 4) shadeRoom = ByteBuffer.allocateDirect(quads * SHADE * 8).order(ByteOrder.nativeOrder());
        shadeRoom.clear();
        IntBuffer ints = shadeRoom.asIntBuffer();
        for (int n = 0; n < ordered; n++) if (!ORDER[n].usual && !ORDER[n].hidden) ints.put(ORDER[n].shade, 0, ORDER[n].shades * SHADE);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(770, 771);
        Minecraft.getInstance().getTextureManager().bind(SHADOW);
        GL11.glDepthMask(false);
        NativeParts.corners(shadeRoom, quads);
        GL11.glColor4f(1f, 1f, 1f, 1f);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDepthMask(true);
    }

    /** True while renderMore shall leave out the held item, which is drawn already. */
    private static boolean itemDone;

    public static boolean itemDone() { return itemDone; }

    /** What the game thread still draws for a player: like the renderer, without body and armour. */
    private static void rest(EntityRenderDispatcher dispatcher, Job j) {
        RemoteClientPlayerEntity p = j.player;
        PlayerRenderer renderer = j.look.renderer;
        float delta = DELTA, lightU = j.light & 0xffff, lightV = j.light >>> 16;
        ArmorMerge.light(lightU, lightV);
        if (j.itemUsual || j.arrows || j.skull || j.cape) {
            GLX.multiTexCoord2f(GLX.GL_TEXTURE1, lightU, lightV);
            GL11.glColor4f(1f, 1f, 1f, 1f);
            GL11.glPushMatrix();
            GL11.glDisable(GL11.GL_CULL_FACE);
            HumanoidModel m = j.look.model;
            try {
                MATRIX.clear();
                for (int c = 0; c < 4; c++) for (int r = 0; r < 4; r++) MATRIX.put(r == 3 ? c == 3 ? 1f : 0f : (float) j.at[r * 4 + c]);
                MATRIX.flip();
                GL11.glLoadMatrix(MATRIX);
                GL11.glEnable(GL12.GL_RESCALE_NORMAL);
                GL11.glEnable(GL11.GL_ALPHA_TEST);
                m.attackAnimationProgress = j.swing;
                m.riding = m.isBaby = false;
                m.itemInRightHand = j.hand;
                m.sneaking = j.sneaking;
                m.aimingBow = j.bow;
                m.setupAnimation(j.progress, j.speed, j.bob, j.headTurn, j.pitch, SCALE, p);
                GL11.glDepthMask(true);
                itemDone = !j.itemUsual;
                ((PlayerRendererAccess) renderer).gore1710$renderMore(p, delta);
                if (j.itemUsual) remember(j);
            } catch (RuntimeException e) {
                report(e);
            } finally {
                itemDone = false;
                m.itemInRightHand = 0;
                m.sneaking = m.aimingBow = false;
            }
            GL11.glDisable(GL12.GL_RESCALE_NORMAL);
            GLX.multiTexCoord2f(GLX.GL_TEXTURE1, lightU, lightV);
            GLX.activeTexture(GLX.GL_TEXTURE1);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GLX.activeTexture(GLX.GL_TEXTURE0);
            GL11.glEnable(GL11.GL_CULL_FACE);
            GL11.glPopMatrix();
        }
        ((ArmorMerge.LaterName) renderer).gore1710$name(p, j.x, j.y, j.z);
        double y = p.prevY + (p.y - p.prevY) * delta - atY;
        if (j.burning) {
            GLX.multiTexCoord2f(GLX.GL_TEXTURE1, lightU, lightV);
            GL11.glColor4f(1f, 1f, 1f, 1f);
            renderer.postRender(p, j.x, y, j.z, j.turn, delta);
        }
        if (Mod.HITBOX.enabled || EntityRenderDispatcher.renderHitboxes) ((EntityDispatcherAccess) dispatcher).gore1710$renderHitbox(p, j.x, y, j.z, j.turn, delta);
    }

    /** Makes the shapes of a flat item for the helpers, who may not talk to the graphics card. */
    private static void remember(Job j) {
        RemoteClientPlayerEntity p = j.player;
        ItemStack stack = p.inventory.getSelectedItem();
        if (stack == null || p.fishingBobber != null) return;
        Item item = stack.getItem();
        if (item instanceof BlockItem) {
            Block block = ((BlockItemBlock) item).gore1710$block();
            if (block.getRenderLayer() != 0 || stack.getAtlasType() == 0 && BlockRenderer.isItem3d(block.getRenderType())) return;
        }
        if (glowEpoch != NativeParts.epoch) {
            int mesh = HeldItemLists.mesh(0f, 0f, 1f, 1f, 256, 256);
            if (mesh == 0) return;
            glowMesh = mesh;
            glowEpoch = NativeParts.epoch;
        }
        for (int i = 0; i < (item.isLayered() ? 2 : 1); i++) {
            Sprite sprite = p.getItemSprite(stack, i);
            if (sprite == null) return;
            Flat flat = FLATS.get(sprite);
            if (flat != null && flat.epoch == NativeParts.epoch && flat.u0 == sprite.getUMin() && flat.v0 == sprite.getVMin() && flat.u1 == sprite.getUMax()
                    && flat.v1 == sprite.getVMax()) continue;
            flat = new Flat();
            flat.u0 = sprite.getUMin(); flat.v0 = sprite.getVMin(); flat.u1 = sprite.getUMax(); flat.v1 = sprite.getVMax();
            flat.mesh = HeldItemLists.mesh(flat.u1, flat.v0, flat.u0, flat.v1, sprite.getWidth(), sprite.getHeight());
            flat.glow = HeldItemLists.glow(sprite.getWidth(), sprite.getHeight());
            if (flat.glow == 0) flat.glow = glowMesh;
            flat.epoch = NativeParts.epoch;
            FLATS.put(sprite, flat);
        }
        if (item instanceof PotionItem) LIQUIDS.putIfAbsent(stack.getMetadata(), item.getColorTint(stack, 0));
    }

    private static final class Helper extends Thread {
        volatile boolean asleep;

        Helper(int n) {
            super("Gore players " + n);
            setDaemon(true);
        }

        @Override public void run() {
            Hand hand = new Hand();
            for (int spins = 0; ; ) {
                int n = NEXT.get();
                if (n - given < 0) {
                    if (NEXT.compareAndSet(n, n + 1)) {
                        hand.work(JOBS[n & LIMIT - 1], false);
                        DONE.incrementAndGet();
                    }
                    spins = 0;
                } else if (++spins > 2000) {
                    asleep = true;
                    // Looked at again after saying so: whoever adds work after this sees that we sleep.
                    if (NEXT.get() - given >= 0) LockSupport.park(this);
                    asleep = false;
                    spins = 0;
                }
            }
        }
    }

    private static void wake(int most) {
        for (int i = 0; i < most && i < HELPERS.length; i++) {
            Helper helper = HELPERS[i];
            if (helper == null) {
                helper = HELPERS[i] = new Helper(i + 1);
                helper.setPriority(Thread.NORM_PRIORITY + 2); // the game thread, which waits for them, stands there too
                try { helper.start(); }
                catch (Throwable none) { report(none); } // the game thread does it all then
            } else if (helper.asleep) LockSupport.unpark(helper);
        }
    }

    private static void report(Throwable t) {
        if (broken) return;
        broken = true;
        System.err.println("[Gore] players are drawn the usual way after an error: " + t);
        t.printStackTrace();
    }

    /** False when another mod changes how players are drawn: it may not expect other threads, or do something we leave out. */
    private static boolean ownCode() {
        return ownCode(EntityRenderDispatcher.class, EntityRenderer.class, LivingEntityRenderer.class, PlayerRenderer.class, ItemInHandRenderer.class,
                Model.class, HumanoidModel.class, ModelPart.class);
    }

    static boolean ownCode(Class<?>... all) {
        boolean own = true;
        try {
            for (Class<?> type : all) for (Method method : type.getDeclaredMethods()) for (Annotation note : method.getAnnotations()) {
                if (!note.annotationType().getName().endsWith(".MixinMerged")) continue;
                String from = (String) note.annotationType().getMethod("mixin").invoke(note);
                // OSL, which ships with the client, only lets mods add renderers there.
                if (from.startsWith("dev.goreclient.") || from.startsWith("gg.gore.") || from.startsWith("org.taumc.") || from.startsWith("net.ornithemc.osl.")) continue;
                System.out.println("[Gore] players or particles are drawn the usual way: " + from + "." + method.getName());
                own = false;
            }
            return own;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            System.out.println("[Gore] players are drawn the usual way: " + e);
            return false;
        }
    }

    /** Test only: goes through the usual way for the same player without drawing, and compares every number. */
    public static final class Check {
        private static Job job;
        private static int at, run, item, players, parts, items, wrong;
        private static double worst;

        static void run(EntityRenderDispatcher dispatcher, Job j) {
            job = j;
            at = run = 0;
            item = 0;
            try { dispatcher.render(j.player, DELTA); }
            finally { job = null; }
            if (item != j.itemParts) wrong("item: " + item + " of " + j.itemParts);
            if (at != j.parts || run != j.runs) wrong("counts: " + at + " of " + j.parts + " parts, " + run + " of " + j.runs + " pictures");
            if (++players % 20000 == 0) System.out.println("Gore crowd check: players " + players + ", parts " + parts + ", items " + items + ", wrong " + wrong + ", furthest off " + worst);
        }

        private static void wrong(String what) {
            if (wrong++ < 10) System.out.println("Gore crowd check WRONG " + job + " " + what);
        }

        public static boolean on() { return VERIFY && job != null; }

        /** A model the usual way would draw now. */
        public static void model(Model any, float progress, float speed, float bob, float headTurn, float pitch, float scale, Identifier picture, int color) {
            any.setupAnimation(progress, speed, bob, headTurn, pitch, scale, job.player);
            boolean body = any == job.look.model;
            ModelPart[] all = seven((HumanoidModel) any);
            FloatBuffer b = MATRIX;
            b.clear();
            GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, b);
            double[] m = new double[12];
            for (int r = 0; r < 3; r++) for (int c = 0; c < 4; c++) m[r * 4 + c] = b.get(c * 4 + r);
            double[] want = new double[12];
            for (ModelPart part : all) {
                if (part.invisible || !part.visible) continue;
                parts++;
                if (at >= job.parts) { wrong("too many parts"); return; }
                turn(want, m, part.translateX + part.x * scale, part.translateY + part.y * scale, part.translateZ + part.z * scale, part.rotationX, part.rotationY, part.rotationZ, scale);
                int o = (job.first + job.row[at]) * INTS * 4;
                for (int i = 0; i < 12; i++) {
                    double off = Math.abs((float) want[i] - ROWS.getFloat(o + i * 4));
                    if (off > worst) worst = off;
                    if (!(off < 1e-4)) wrong("part " + at + " number " + i + " off by " + off);
                }
                if (ROWS.getInt(o + 48) != color) wrong("part " + at + " colour " + Integer.toHexString(ROWS.getInt(o + 48)) + " not " + Integer.toHexString(color));
                if (ROWS.getInt(o + 52) != ArmorMerge.lightNow()) wrong("part " + at + " light");
                BakedPart baked = BakedPart.of(part);
                if (baked == null || baked.mesh() != job.mesh[at]) wrong("part " + at + " mesh");
                at++;
            }
            if (run >= job.runs) wrong("too many pictures");
            else {
                Identifier have = job.picture[run];
                if (!have.equals(body ? job.player.getSkinTextureLocation() : picture)) wrong("picture " + have + " not " + picture);
                if (job.end[run++] != at) wrong("parts of " + have);
            }
        }

        /** An item the usual way would draw now, or its glow. True: do not. */
        static boolean item(int mesh, boolean glow) {
            if (job.itemUsual) return true;
            double[] m = new double[12];
            view(m);
            int n = glow ? 0 : item++;
            if (n >= job.itemParts) { wrong("too many items"); return true; }
            items++;
            int o = (job.first + job.row[job.parts + n]) * INTS * 4;
            for (int i = 0; i < 12; i++) {
                double off = Math.abs((float) m[i] - ROWS.getFloat(o + i * 4));
                if (off > worst) worst = off;
                if (!(off < 1e-4)) wrong("item number " + i + " off by " + off);
            }
            if ((glow ? glowMesh : job.mesh[job.parts + n]) != mesh) wrong("item mesh, glow " + glow);
            if (glow) {
                if (!job.itemGlows) wrong("glow of the item");
                return true;
            }
            ItemStack stack = job.player.inventory.getSelectedItem();
            int c = stack.getItem().getColorTint(stack, n);
            if (ROWS.getInt(o + 48) != (0xff000000 | c & 0xff00 | c >> 16 & 255 | (c & 255) << 16)) wrong("item colour");
            if (ROWS.getInt(o + 52) != ArmorMerge.lightNow()) wrong("item light");
            return true;
        }

        /** The glow the usual way would draw now, on the model before. */
        public static void glow(float time) {
            int from = run < 2 ? 0 : job.end[run - 2];
            for (int i = from; i < at; i++) {
                if ((job.glow >> i & 1) == 0) wrong("no glow on part " + i);
                if (ROWS.getFloat((job.first + job.row[i]) * INTS * 4 + 56) != time) wrong("time of the glow");
            }
        }
    }
}
