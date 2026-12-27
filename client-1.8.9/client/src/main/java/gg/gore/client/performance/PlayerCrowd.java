package gg.gore.client.performance;

import gg.gore.client.mixin.EntityDispatcherAccess;
import gg.gore.client.mixin.LivingRendererAccess;
import gg.gore.client.mixin.EntityRendererAccess;
import gg.gore.client.overflow.ItemTransformOverrides;
import gg.gore.client.overflow.LegacyEyeHeight;
import gg.gore.client.overflow.OverflowSettings;
import gg.gore.client.studio.StudioConfig.Mod;
import gg.gore.client.studio.StudioVisuals;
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
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.RemoteClientPlayerEntity;
import net.minecraft.client.render.block.BlockLayer;
import net.minecraft.client.render.entity.ArmorStandRenderer;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.PlayerRenderer;
import net.minecraft.client.render.entity.layer.ArmorLayer;
import net.minecraft.client.render.entity.layer.CapeLayer;
import net.minecraft.client.render.entity.layer.Deadmou5Layer;
import net.minecraft.client.render.entity.layer.ItemInHandLayer;
import net.minecraft.client.render.entity.layer.StuckArrowLayer;
import net.minecraft.client.render.entity.layer.WornSkullLayer;
import net.minecraft.client.render.model.Model;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.model.PlayerModelPart;
import net.minecraft.client.render.model.entity.ArmorStandArmorModel;
import net.minecraft.client.render.model.entity.ArmorStandModel;
import net.minecraft.client.render.model.entity.HumanoidModel;
import net.minecraft.client.render.model.entity.PlayerModel;
import net.minecraft.client.render.platform.GLX;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.texture.TextureAtlas;
import net.minecraft.client.render.texture.TextureManager;
import net.minecraft.client.resource.model.BakedModel;
import net.minecraft.client.resource.model.BasicBakedModel;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.ArmorStandEntity;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.PotionItem;
import net.minecraft.item.SkullItem;
import net.minecraft.item.UseAction;
import net.minecraft.resource.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;
import org.lwjgl.opengl.GL11;

/**
 * Other players, worked out on several cores (Vulkan engine only). While the game goes through its entities, ordinary
 * players are only put on a list. Helper threads take them from there: pose, place, light, armour, and where each body
 * part is. Nothing in the world changes while a frame is drawn, so they may read it. After the last entity all of them
 * are drawn together, one draw per picture, and the game thread does what is left per player: held item, cape, shadow, name.
 *
 * The pose comes from the game's own setupAnimation, on models each thread has for itself. Everything unusual is drawn
 * the way it always was: hurt, dying, invisible, asleep and riding players, renderers with layers we do not know, and
 * everybody when another mod changes how players are drawn.
 *
 * Armour stands go the same way. One that is nothing but a name, as servers use them for floating text, is not worth a
 * thread: only its name is drawn, at once.
 */
public final class PlayerCrowd {
    /** Parts per player at most: 12 of the body, 10 of the armour, 10 more for leather, 4 of the held item. */
    private static final int LIMIT = 512, MOST = 36, INTS = 16;
    /** Pieces of ground a shadow can lie on, at most. */
    private static final int SHADES = 18, SHADE = 24;
    private static final float SCALE = 0.0625f;
    private static final boolean ENABLED = NativeParts.ON && !Boolean.getBoolean("gore.performance.playerCrowd.forceOff")
            && ownCode(EntityRenderDispatcher.class, EntityRenderer.class, LivingEntityRenderer.class, PlayerRenderer.class,
                    net.minecraft.client.render.entity.layer.AbstractArmorLayer.class, ArmorLayer.class, Model.class, HumanoidModel.class, PlayerModel.class, ModelPart.class);
    private static final boolean VERIFY = Boolean.getBoolean("gore.performance.playerCrowd.verify");

    private static final class Look {
        LivingEntityRenderer<LivingEntity> renderer;
        HumanoidModel model;
        boolean thin, fits;
        float shadowSize, shadowDarkness;
        int checked = -1;
        List<?> layers;
        ArmorLayer armor;
        ItemInHandLayer held;
        StuckArrowLayer arrows;
        CapeLayer cape;
        WornSkullLayer skull;
        /** Meshes of the body in the order they are drawn, and of the armour: 0 to 6 the wide one, 7 to 13 the one for trousers. */
        final int[] body = new int[12], worn = new int[14];
    }

    /** Added to RemoteClientPlayerEntity: what we know about a player stays with it. */
    public interface Holder { Job gore$job(); }

    public static final class Job {
        /** Not about an entity at all, but some particles. */
        ParticleCrowd.Piece piece;
        // From the game thread.
        LivingEntity who;
        /** The same, unless it is an armour stand. */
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
        final double[] at = new double[12];
        float progress, speed, bob, headTurn, pitch, swing;
        boolean sneaking, bow, burning, small;
        int hand;
        final float[] arm = new float[6], head = new float[6];
        boolean arrows, skull;
        /** The held item: parts after the last run, or the game thread has to draw it; then also remember its pose, if a shape is set. */
        boolean item, itemGlows, itemUsual;
        int itemParts;
        ItemLists.Shape shape;
        int pose;
        /** The shadow, four corners per quad as Models.text takes them. */
        final int[] shade = new int[SHADES * SHADE];
        int shades;

        void part(int row, int mesh) {
            this.row[parts] = row;
            this.mesh[parts++] = mesh;
        }

        void picture(Identifier id) {
            picture[runs] = id;
            end[runs++] = parts;
        }
    }

    /** What a thread needs to work players out. */
    private static final class Hand {
        final PlayerModel wide = new PlayerModel(0f, false), thin = new PlayerModel(0f, true);
        final HumanoidModel armor = new HumanoidModel(0f);
        final ModelPart[] wideParts = body(wide), thinParts = body(thin), armorParts = six(armor);
        final ArmorStandModel stand = new ArmorStandModel();
        final ArmorStandArmorModel standArmor = new ArmorStandArmorModel(0f);
        final ModelPart[] standParts = sticks(stand), standArmorParts = six(standArmor);
        /** Small ones have their head in one place and size and the rest in another. */
        final double[] smallHead = new double[12], smallBody = new double[12];
        final double[][] places = new double[MOST][];
        final int[] rows = new int[MOST * INTS];
        final float[] keys = new float[MOST * 6];
        final int[] colors = new int[MOST];
        final int[] tints = new int[MOST];
        final double[] arm = new double[12], hold = new double[12];
        final BlockPos.Mutable ground = new BlockPos.Mutable(), below = new BlockPos.Mutable();
        final IntBuffer out = ROWS.asIntBuffer();
        int count;

        void work(Job j, boolean all) {
            if (j.piece != null) {
                j.piece.work();
                return;
            }
            try { j.usual = !(j.player == null ? stand(j, all) : player(j, all)); }
            catch (Throwable t) {
                j.usual = true;
                report(t);
            }
        }

        /** Empties the job and says where the entity is; false: behind the camera. */
        private boolean near(Job j, LivingEntity p, boolean all) {
            float delta = DELTA;
            count = 0;
            j.rows = j.parts = j.runs = j.glow = j.itemParts = j.shades = 0;
            j.shape = null;
            j.x = p.prevX + (p.x - p.prevX) * delta - atX;
            j.y = p.prevY + (p.y - p.prevY) * delta - atY;
            j.z = p.prevZ + (p.z - p.prevZ) * delta - atZ;
            j.turn = p.lastYaw + (p.yaw - p.lastYaw) * delta;
            // The camera looks along -z.
            j.behind = !all && VIEW[8] * j.x + VIEW[9] * (j.y + 1.0) + VIEW[10] * j.z + VIEW[11] > 4.0;
            return !j.behind;
        }

        private void walk(Job j, LivingEntity p, float body) {
            float delta = DELTA;
            j.headTurn = turned(p.lastHeadYaw, p.headYaw, delta) - body;
            j.pitch = p.lastPitch + (p.pitch - p.lastPitch) * delta;
            j.bob = p.ticks + delta;
            float speed = p.lastWalkAnimationSpeed + (p.walkAnimationSpeed - p.lastWalkAnimationSpeed) * delta;
            j.progress = p.walkAnimationProgress - p.walkAnimationSpeed * (1f - delta);
            j.speed = speed > 1f ? 1f : speed;
            j.swing = p.getAttackAnimationProgress(delta);
            j.burning = p.isOnFire();
            j.light = j.burning ? 15728880 : p.getLightLevel(delta);
        }

        private void done(Job j) {
            j.rows = count;
            j.first = USED.getAndAdd(count);
            out.position(j.first * INTS);
            out.put(rows, 0, count * INTS);
        }

        private boolean stand(Job j, boolean all) {
            ArmorStandEntity p = (ArmorStandEntity) j.who;
            if (!near(j, p, all)) return true;
            if (p.deathTicks > 0 || p.damagedTimer > 0 || p.vehicle instanceof LivingEntity || p.isSneaking()) return false;
            boolean seen = !p.isInvisible();
            j.small = p.isBaby();
            j.sneaking = j.bow = false;
            float body = turned(p.lastBodyYaw, p.bodyYaw, DELTA);
            walk(j, p, body);
            if (j.small) j.progress *= 3f;
            place(j, 180f - body, 1.0);
            if (j.small) {
                resized(smallHead, j.at, 0.75, 1.0);
                resized(smallBody, j.at, 0.5, 1.5);
            }
            stand.setupAnimation(j.progress, j.speed, j.bob, j.headTurn, j.pitch, SCALE, p);
            keep(stand.rightArm, j.arm);
            keep(stand.head, j.head);
            if (seen) {
                for (int i = 0; i < standParts.length; i++) {
                    ModelPart part = standParts[i];
                    if (part.visible && !part.invisible) j.part(row(j, part, 0f, -1, 0, !j.small ? j.at : i == 0 ? smallHead : smallBody), j.look.body[i]);
                }
            }
            j.picture(ArmorStandRenderer.TEXTURE);
            standArmor.setupAnimation(j.progress, j.speed, j.bob, j.headTurn, j.pitch, SCALE, p);
            if (!armor(j, p, standArmorParts, 0f, 0)) return false;
            j.arrows = false;
            ItemStack item = p.getDisplayItemInHand();
            j.item = item != null;
            j.itemUsual = j.item && (j.small || !item(j, item, stand.rightArm));
            done(j);
            return true;
        }

        private boolean player(Job j, boolean all) {
            RemoteClientPlayerEntity p = j.player;
            float delta = DELTA;
            if (!near(j, p, all)) return true;
            if (p.deathTicks > 0 || p.vehicle != null || p.isInvisible() || p.isSleeping() || p.isBaby() || p.isSpectator()) return false;
            String name = p.getName();
            // Upside down, and ears.
            if (name == null || name.contains("Dinnerbone") || name.contains("Grumm") || name.equals("deadmau5")) return false;

            double floor = j.y;
            j.sneaking = p.isSneaking();
            if (j.sneaking) j.y -= 0.125;
            float body = turned(p.lastBodyYaw, p.bodyYaw, delta);
            walk(j, p, body);
            place(j, 180f - body, 0.9375f);

            ItemStack held = p.inventory.getSelectedItem();
            j.bow = false;
            j.hand = held == null ? 0 : 1;
            if (held != null && p.getItemUseTimer() > 0) {
                UseAction use = held.getUseAction();
                if (use == UseAction.BLOCK) j.hand = 3;
                else if (use == UseAction.BOW) j.bow = true;
            }
            PlayerModel model = j.look.thin ? thin : wide;
            pose(model, j);
            ModelPart[] parts = j.look.thin ? thinParts : wideParts;
            keep(model.rightArm, j.arm);
            keep(model.head, j.head);
            int tint = p.damagedTimer > 0 ? StudioVisuals.damage(p, delta) : 0;
            float shift = j.sneaking && !LegacyEyeHeight.isOldSneakModel() ? 0.2f : 0f;
            int[] mesh = j.look.body;
            for (int i = 0; i < 12; i++) if (i < 6 || p.isModelPartVisible(OUTER[i - 6])) j.part(row(j, parts[i], shift, -1, tint, j.at), mesh[i]);
            j.picture(j.skin);
            if (tint != 0 && !OverflowSettings.on(OverflowSettings.RED_ARMOR)) tint = 0;
            pose(armor, j);
            if (!armor(j, p, armorParts, shift, tint)) return false;
            // What sits on the head turns red as well; seldom enough to leave to the game.
            if (j.skull && p.damagedTimer > 0) return false;
            j.arrows = p.getStuckArrows() > 0;
            ItemStack item = p.getDisplayItemInHand();
            j.item = item != null;
            j.itemUsual = j.item && !item(j, item, model.rightArm);
            if (SHADOWS && !j.burning && !shadow(j, floor)) return false;
            done(j);
            return true;
        }

        /** Armour on parts that are already posed. */
        private boolean armor(Job j, LivingEntity p, ModelPart[] armorParts, float shift, int tint) {
            j.skull = false;
            for (int slot = 4; slot > 0; slot--) {
                ItemStack stack = p.getArmor(slot - 1);
                if (stack == null) continue;
                if (!(stack.getItem() instanceof ArmorItem)) {
                    j.skull = slot == 4 && (stack.getItem() instanceof SkullItem || stack.getItem() instanceof BlockItem);
                    if (slot == 4 && !j.skull && stack.getItem().getClass().getName().indexOf("net.minecraft") != 0) return false;
                    continue;
                }
                ArmorItem item = (ArmorItem) stack.getItem();
                int tier = item.getTier().ordinal(), inner = slot == 2 ? 1 : 0;
                boolean leather = tier == 0, glows = stack.hasEnchantments();
                if (tier >= PICTURES.length / 2) return false;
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
                        j.part(row(j, armorParts[i], shift, pass == 0 ? color : -1, tint, !j.small ? j.at : i == 0 ? smallHead : smallBody), j.look.worn[inner * 7 + i]);
                    }
                    j.picture(pass == 0 || !leather ? PICTURES[tier * 2 + inner] : OVERLAYS[inner]);
                }
            }
            return true;
        }

        /** The held item, if it is a plain model and we know how it is held. */
        private boolean item(Job j, ItemStack stack, ModelPart rightArm) {
            LivingEntity p = j.who;
            RemoteClientPlayerEntity player = j.player;
            if (player != null && player.fishingBobber != null) return false;
            Item item = stack.getItem();
            if (item instanceof BlockItem && ((BlockItem) item).getBlock().getRenderLayer() == BlockLayer.TRANSLUCENT) return false;
            BakedModel model = ItemTransformOverrides.drawnModel(p, stack);
            Integer liquid = null;
            if (item instanceof PotionItem && (liquid = LIQUIDS.get(stack.getMetadata())) == null) return false;
            if (model == null || model.getClass() != BasicBakedModel.class || model.isCustomRenderer()) return false;
            ItemLists.Shape shape = ((ItemLists.Holder) model).gore$shape();
            if (shape == null || !shape.ready()) return false;
            j.pose = player == null ? 4 : (j.sneaking && !LegacyEyeHeight.isOldSneakModel() ? 1 : 0) | (player.getItemUseTimer() > 0 && stack.getUseAction() == UseAction.BLOCK ? 2 : 0);
            ItemLists.Held held = shape.held[j.pose];
            if (held == null || held.item != item || held.settings != settings) {
                j.shape = shape;
                return false;
            }
            int[] meshes = shape.meshes;
            if (meshes.length > 4) return false;
            float[] a = j.arm;
            turn(arm, j.at, rightArm.translateX + (a[0] + (j.look.thin ? 1f : 0f)) * SCALE, rightArm.translateY + a[1] * SCALE, rightArm.translateZ + a[2] * SCALE, a[3], a[4], a[5], 1.0);
            double[] h = held.at;
            for (int r = 0; r < 12; r += 4) {
                double x = arm[r], y = arm[r + 1], z = arm[r + 2];
                for (int c = 0; c < 4; c++) hold[r + c] = x * h[c] + y * h[4 + c] + z * h[8 + c];
                hold[r + 3] += arm[r + 3];
            }
            for (int i = 0; i < meshes.length; i++) {
                int tint = shape.tints[i], c = tint == -1 ? -1 : liquid != null ? tint > 0 ? -1 : liquid : item.getDisplayColor(stack, tint) | 0xff000000;
                int o = count * INTS;
                for (int k = 0; k < 12; k++) rows[o + k] = bits(hold[k]);
                rows[o + 12] = c & 0xff00ff00 | c >> 16 & 255 | (c & 255) << 16;
                rows[o + 13] = j.light;
                rows[o + 14] = rows[o + 15] = 0;
                j.row[j.parts + i] = count++;
                j.mesh[j.parts + i] = meshes[i];
            }
            j.itemParts = meshes.length;
            j.itemGlows = stack.hasEnchantments();
            return true;
        }

        /** The round shadow on the blocks below, as EntityRenderer draws it. */
        private boolean shadow(Job j, double floor) {
            RemoteClientPlayerEntity p = j.player;
            double dx = p.x - atX, dy = p.y - atY, dz = p.z - atZ;
            float size = j.look.shadowSize, strength = (float) ((1.0 - (dx * dx + dy * dy + dz * dz) / 256.0) * j.look.shadowDarkness);
            if (size <= 0f || strength <= 0f || NEAR_SHADOWS && j.x * j.x + floor * floor + j.z * j.z > 24.0 * 24.0) return true;
            World world = p.world;
            double wx = p.prevX + (p.x - p.prevX) * DELTA, wy = p.prevY + (p.y - p.prevY) * DELTA, wz = p.prevZ + (p.z - p.prevZ) * DELTA;
            int x0 = MathHelper.floor(wx - size), x1 = MathHelper.floor(wx + size), y0 = MathHelper.floor(wy - size), y1 = MathHelper.floor(wy),
                    z0 = MathHelper.floor(wz - size), z1 = MathHelper.floor(wz + size);
            double ox = j.x - wx, oy = floor - wy, oz = j.z - wz;
            for (int bz = z0; bz <= z1; bz++) for (int by = y0; by <= y1; by++) for (int bx = x0; bx <= x1; bx++) {
                below.set(bx, by - 1, bz);
                Block block = world.getBlockState(below).getBlock();
                if (block.getRenderType() == -1 || !block.isCube()) continue;
                ground.set(bx, by, bz);
                if (world.getRawBrightness(ground) <= 3) continue;
                double alpha = (strength - (floor - (by + oy)) / 2.0) * 0.5 * world.getBrightness(ground);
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

        /** The row of a part; parts that move together (a sleeve and its arm, a boot and its leg) share one. */
        private int row(Job j, ModelPart part, float shift, int color, int tint, double[] at) {
            float tx = part.translateX + part.x * SCALE, ty = part.translateY + part.y * SCALE + shift, tz = part.translateZ + part.z * SCALE;
            float rx = part.rotationX, ry = part.rotationY, rz = part.rotationZ;
            float[] k = keys;
            for (int i = 0, o = 0; i < count; i++, o += 6)
                if (places[i] == at && colors[i] == color && tints[i] == tint && k[o] == tx && k[o + 1] == ty && k[o + 2] == tz && k[o + 3] == rx && k[o + 4] == ry && k[o + 5] == rz) return i;
            int o = count * 6;
            k[o] = tx; k[o + 1] = ty; k[o + 2] = tz; k[o + 3] = rx; k[o + 4] = ry; k[o + 5] = rz;
            colors[count] = color;
            tints[count] = tint;
            places[count] = at;
            turn(hold, at, tx, ty, tz, rx, ry, rz, SCALE);
            for (int i = 0, to = count * INTS; i < 12; i++) rows[to + i] = bits(hold[i]);
            rows[count * INTS + 12] = color;
            rows[count * INTS + 13] = j.light;
            rows[count * INTS + 14] = Float.floatToRawIntBits(j.bob);
            rows[count * INTS + 15] = tint;
            return count++;
        }
    }

    private static final PlayerModelPart[] OUTER = {PlayerModelPart.HAT, PlayerModelPart.LEFT_PANTS_LEG, PlayerModelPart.RIGHT_PANTS_LEG,
            PlayerModelPart.LEFT_SLEEVE, PlayerModelPart.RIGHT_SLEEVE, PlayerModelPart.JACKET};
    /** Which parts (see six) a piece covers: boots, trousers, chest, helmet. */
    private static final int[] WORN = {0, 0b0110000, 0b0110010, 0b0001110, 0b1000001};
    private static final Identifier[] PICTURES = new Identifier[ArmorItem.Tier.values().length * 2], OVERLAYS = new Identifier[2];
    static {
        for (ArmorItem.Tier tier : ArmorItem.Tier.values()) for (int inner = 0; inner < 2; inner++)
            PICTURES[tier.ordinal() * 2 + inner] = new Identifier("textures/models/armor/" + tier.getKey() + "_layer_" + (inner + 1) + ".png");
        for (int inner = 0; inner < 2; inner++) OVERLAYS[inner] = new Identifier("textures/models/armor/leather_layer_" + (inner + 1) + "_overlay.png");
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
    /** Of the armour stands, and whether they go this way at all. */
    private static final Look STAND = new Look();
    private static final boolean STANDS = ENABLED && !Boolean.getBoolean("gore.performance.standCrowd.forceOff")
            && ownCode(ArmorStandRenderer.class, ArmorStandModel.class, ArmorStandArmorModel.class);
    private static int frame;
    private static final double[] VIEW = new double[12];
    private static final FloatBuffer MATRIX = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer();

    private PlayerCrowd() {}

    private static int helpers() {
        int threads = Runtime.getRuntime().availableProcessors();
        return threads >= 8 ? 3 : threads >= 6 ? 2 : threads >= 4 ? 1 : 0;
    }

    private static ModelPart[] body(PlayerModel m) {
        return new ModelPart[]{m.head, m.body, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg, m.hat, m.leftPants, m.rightPants, m.leftSleeve, m.rightSleeve, m.jacket};
    }

    private static ModelPart[] six(HumanoidModel m) {
        return new ModelPart[]{m.head, m.body, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg, m.hat};
    }

    private static ModelPart[] sticks(ArmorStandModel m) {
        return new ModelPart[]{m.head, m.body, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg, m.hat, m.rightBodyStick, m.leftBodyStick, m.shoulderStick, m.basePlate};
    }

    /** at, resized, then moved up. */
    private static void resized(double[] to, double[] at, double size, double up) {
        for (int r = 0; r < 12; r += 4) {
            to[r] = at[r] * size;
            to[r + 1] = at[r + 1] * size;
            to[r + 2] = at[r + 2] * size;
            to[r + 3] = at[r + 3] + to[r + 1] * up;
        }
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

    private static void give(float[] from, ModelPart part) {
        part.x = from[0]; part.y = from[1]; part.z = from[2];
        part.rotationX = from[3]; part.rotationY = from[4]; part.rotationZ = from[5];
    }

    /** From the player to the eye: what the renderer does with the matrix before it draws the body. */
    private static void place(Job j, float turn, double k) {
        double angle = turn * Math.PI / 180.0, s = Math.sin(angle) * k, c = Math.cos(angle) * k;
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
    private static int settings;
    private static boolean staged, again;
    private static final Job[] ORDER = new Job[LIMIT], PIECES = new Job[64];
    private static int ordered;
    private static long looked;

    static void view(double[] to) {
        MATRIX.clear();
        GlStateManager.getFloat(GL11.GL_MODELVIEW_MATRIX, MATRIX);
        for (int r = 0; r < 3; r++) for (int c = 0; c < 4; c++) to[r * 4 + c] = MATRIX.get(c * 4 + r);
    }

    /**
     * As soon as the camera of a frame is set: the helpers start on all players around, while the game thread goes through
     * the ground. Who of them is really drawn turns out later.
     */
    public static void stage(float delta) {
        staged = false;
        Minecraft game = Minecraft.getInstance();
        Entity camera = game.getCamera();
        if (!ENABLED || broken || camera == null || game.world == null || !RenderOptions.Feature.MODELS.enabled()) return;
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
        EntityRenderDispatcher dispatcher = game.getEntityRenderDispatcher();
        SHADOWS = game.options.renderClouds && dispatcher.shouldRenderShadow();
        NEAR_SHADOWS = RenderOptions.Feature.SHADOWS.enabled();
        settings = (Mod.ANIMATIONS.enabled ? 1 : 0) | (OverflowSettings.on(OverflowSettings.THIRD_PERSON) ? 2 : 0);
        long now = System.nanoTime();
        if (now - looked > 50_000_000L) looked = now;
        List<PlayerEntity> all = game.world.players;
        int n = given;
        for (int i = 0; i < all.size() && n - start < LIMIT; i++) {
            PlayerEntity one = all.get(i);
            if (one.getClass() != RemoteClientPlayerEntity.class) continue;
            RemoteClientPlayerEntity p = (RemoteClientPlayerEntity) one;
            Job j = ((Holder) p).gore$job();
            // The list can have somebody twice, around a death for one. Two threads must never work on the same player.
            if (j.frame == frame) continue;
            if (j.looked != looked) {
                j.looked = looked;
                EntityRenderer<?> renderer = dispatcher.getRenderer(p);
                j.look = renderer != null && renderer.getClass() == PlayerRenderer.class ? look((PlayerRenderer) renderer) : null;
                j.skin = p.getSkinTextureLocation();
                j.cape = p.hasInfo();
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
            n = add(j, p, n);
        }
        if (STANDS && stands(dispatcher)) {
            List<Entity> entities = game.world.entities;
            for (int i = 0, size = entities.size(); i < size && n - start < LIMIT; i++) {
                Entity one = entities.get(i);
                if (one.getClass() != ArmorStandEntity.class) continue;
                ArmorStandEntity p = (ArmorStandEntity) one;
                if (p.isInvisible() && bare(p) || !p.shouldRender(atX, atY, atZ)) continue;
                Job j = ((Holder) p).gore$job();
                if (j.frame == frame) continue;
                j.look = STAND;
                n = add(j, p, n);
            }
        }
        staged = some;
        if (HELPERS.length == 0) return;
        for (int i = 0, all1 = n - start < LIMIT - 64 ? ParticleCrowd.stage(camera, delta, VIEW) : 0; i < all1; i++) {
            Job j = PIECES[i];
            if (j == null) j = PIECES[i] = new Job();
            j.piece = ParticleCrowd.piece(i);
            JOBS[n++ & LIMIT - 1] = j;
        }
        given = n;
        if (n != start) wake(n - start > 8 ? HELPERS.length : 1);
        if (TIMES) Times.stage += System.nanoTime() - from;
    }

    private static int add(Job j, LivingEntity p, int n) {
        if (p.ticks == 0) {
            p.prevX = p.x;
            p.prevY = p.y;
            p.prevZ = p.z;
        }
        j.who = p;
        some = true;
        if (hidden(j)) return n;
        if (HELPERS.length == 0) {
            // Nobody to work ahead: only those who are drawn, at the end.
            j.behind = true;
            return n + 1;
        }
        JOBS[n++ & LIMIT - 1] = j;
        if (n - start == 4) {
            given = n; // enough to be worth a second thread
            wake(1);
        }
        return n;
    }

    /** Whether the renderer of armour stands is the game's, looked at once a frame. */
    @SuppressWarnings("unchecked")
    private static boolean stands(EntityRenderDispatcher dispatcher) {
        Look look = STAND;
        if (look.checked == frame) return look.fits;
        look.checked = frame;
        look.fits = false;
        EntityRenderer<?> renderer = dispatcher.getRenderer(ArmorStandEntity.class);
        if (renderer == null || renderer.getClass() != ArmorStandRenderer.class) return false;
        look.renderer = (LivingEntityRenderer<LivingEntity>) (LivingEntityRenderer<?>) renderer;
        Model model = look.renderer.getModel();
        if (model.getClass() != ArmorStandModel.class) return false;
        look.model = (HumanoidModel) model;
        look.armor = null; look.held = null; look.skull = null;
        List<?> layers = ((LivingRendererAccess) renderer).gore$layers();
        for (int i = 0; i < layers.size(); i++) {
            Object layer = layers.get(i);
            Class<?> type = layer.getClass();
            if (type.getSuperclass() == ArmorLayer.class && type.getClassLoader() == ArmorLayer.class.getClassLoader() && look.armor == null) look.armor = (ArmorLayer) layer;
            else if (type == ItemInHandLayer.class && look.held == null) look.held = (ItemInHandLayer) layer;
            else if (type == WornSkullLayer.class && look.skull == null) look.skull = (WornSkullLayer) layer;
            else return false;
        }
        if (look.armor == null || look.held == null || look.skull == null) return false;
        Model outer = look.armor.getModel(1), inner = look.armor.getModel(2);
        if (outer.getClass() != ArmorStandArmorModel.class || inner.getClass() != ArmorStandArmorModel.class) return false;
        return look.fits = ((EntityRendererAccess) renderer).gore$shadowSize() == 0f && meshes(sticks((ArmorStandModel) model), look.body, 0)
                && meshes(six((HumanoidModel) outer), look.worn, 0) && meshes(six((HumanoidModel) inner), look.worn, 7);
    }

    private static boolean bare(ArmorStandEntity p) {
        ItemStack[] all = p.getEquipment();
        for (int i = 0; i < all.length; i++) if (all[i] != null) return false;
        return true;
    }

    /** Floating text: an armour stand nobody sees, with nothing on. False when there is more to it. */
    private static boolean text(EntityRenderDispatcher dispatcher, ArmorStandEntity p) {
        if (!p.isInvisible() || !bare(p) || p.isOnFire() || Mod.HITBOX.enabled || !p.isInvisibleTo(Minecraft.getInstance().player) || !stands(dispatcher)) return false;
        if (VERIFY || !p.isCustomNameVisible()) return !VERIFY;
        if (p.ticks == 0) {
            p.prevX = p.x;
            p.prevY = p.y;
            p.prevZ = p.z;
        }
        EntityDispatcherAccess at = (EntityDispatcherAccess) dispatcher;
        int light = p.getLightLevel(DELTA_NOW);
        GLX.multiTexCoord2f(GLX.GL_TEXTURE1, light & 0xffff, light >>> 16);
        GlStateManager.color4f(1f, 1f, 1f, 1f);
        STAND.renderer.renderNameTag(p, p.prevX + (p.x - p.prevX) * DELTA_NOW - at.gore$offsetX(), p.prevY + (p.y - p.prevY) * DELTA_NOW - at.gore$offsetY(),
                p.prevZ + (p.z - p.prevZ) * DELTA_NOW - at.gore$offsetZ());
        return true;
    }

    /** Before the first entity. */
    static void begin(float delta) {
        DELTA_NOW = delta;
        if (!staged) stage(delta);
        if (!staged) return;
        view(SEEN);
        again = delta != DELTA || !java.util.Arrays.equals(SEEN, VIEW);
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
    private static void nameOnly(EntityRenderDispatcher dispatcher, LivingEntityRenderer<LivingEntity> renderer, LivingEntity p, float delta) {
        EntityDispatcherAccess at = (EntityDispatcherAccess) dispatcher;
        int light = p.isOnFire() ? 15728880 : p.getLightLevel(delta);
        ArmorMerge.light(light & 0xffff, light >>> 16);
        GLX.multiTexCoord2f(GLX.GL_TEXTURE1, light & 0xffff, light >>> 16);
        GlStateManager.color4f(1f, 1f, 1f, 1f);
        renderer.renderNameTag(p, p.prevX + (p.x - p.prevX) * delta - at.gore$offsetX(), p.prevY + (p.y - p.prevY) * delta - at.gore$offsetY() - (p.isSneaking() ? 0.125 : 0.0),
                p.prevZ + (p.z - p.prevZ) * delta - at.gore$offsetZ());
    }

    /** The same for those who are drawn the usual way. */
    @SuppressWarnings("unchecked")
    private static boolean alone(EntityRenderDispatcher dispatcher, Entity entity, float delta) {
        if (entity.getClass() != RemoteClientPlayerEntity.class) return false;
        RemoteClientPlayerEntity p = (RemoteClientPlayerEntity) entity;
        if (!Walls.hide(((Holder) p).gore$job(), p)) return false;
        EntityRenderer<?> renderer = dispatcher.getRenderer(p);
        if (renderer == null || renderer.getClass() != PlayerRenderer.class) return false;
        nameOnly(dispatcher, (LivingEntityRenderer<LivingEntity>) (LivingEntityRenderer<?>) renderer, p, delta);
        return true;
    }

    /** Puts a player on the list; false when it has to be drawn the usual way. */
    public static boolean take(EntityRenderDispatcher dispatcher, Entity entity, float delta, boolean plainBox, boolean outline) {
        if (inside || plainBox || outline || !(entity instanceof Holder)) return false;
        if (!ENABLED || broken) return alone(dispatcher, entity, delta);
        Job j = ((Holder) entity).gore$job();
        if (!open || j.frame != frame || j.wanted) return STANDS && !broken && entity.getClass() == ArmorStandEntity.class && text(dispatcher, (ArmorStandEntity) entity);
        j.wanted = true;
        j.hidden = j.player != null && Walls.hide(j, j.player);
        ORDER[ordered++] = j;
        return true;
    }

    @SuppressWarnings("unchecked")
    private static Look look(PlayerRenderer renderer) {
        Look free = LOOKS[0];
        for (Look look : LOOKS) {
            if ((Object) look.renderer == renderer) return look;
            if (look.checked < free.checked) free = look;
        }
        free.renderer = (LivingEntityRenderer<LivingEntity>) (LivingEntityRenderer<?>) renderer;
        free.checked = -1;
        return free;
    }

    /** Once a frame: is this still the renderer of the plain game, and which meshes do its parts have? */
    private static void check(Look look) {
        look.checked = frame;
        look.fits = false;
        PlayerRenderer renderer = (PlayerRenderer) (LivingEntityRenderer<?>) look.renderer;
        if (renderer.getModel().getClass() != PlayerModel.class) return;
        look.model = renderer.getModel();
        look.thin = look.model.rightArm.y == 2.5f;
        look.armor = null; look.held = null; look.arrows = null; look.cape = null; look.skull = null;
        List<?> layers = ((LivingRendererAccess) renderer).gore$layers();
        for (int i = 0; i < layers.size(); i++) {
            Object layer = layers.get(i);
            Class<?> type = layer.getClass();
            if (type == ArmorLayer.class && look.armor == null) look.armor = (ArmorLayer) layer;
            else if (type == ItemInHandLayer.class && look.held == null) look.held = (ItemInHandLayer) layer;
            else if (type == StuckArrowLayer.class && look.arrows == null) look.arrows = (StuckArrowLayer) layer;
            else if (type == CapeLayer.class && look.cape == null) look.cape = (CapeLayer) layer;
            else if (type == WornSkullLayer.class && look.skull == null) look.skull = (WornSkullLayer) layer;
            else if (type != Deadmou5Layer.class) return;
        }
        if (look.armor == null || look.held == null || look.arrows == null || look.cape == null || look.skull == null) return;
        Model outer = look.armor.getModel(1), inner = look.armor.getModel(2);
        if (outer.getClass() != HumanoidModel.class || inner.getClass() != HumanoidModel.class) return;
        look.shadowSize = ((EntityRendererAccess) renderer).gore$shadowSize();
        look.shadowDarkness = ((EntityRendererAccess) renderer).gore$shadowDarkness();
        look.fits = meshes(body((PlayerModel) look.model), look.body, 0) && meshes(six((HumanoidModel) outer), look.worn, 0) && meshes(six((HumanoidModel) inner), look.worn, 7);
    }

    private static boolean meshes(ModelPart[] parts, int[] to, int at) {
        for (ModelPart part : parts) {
            if (!LiveModelBatch.plain(part)) return false;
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
    private static final Pile GLOW = new Pile();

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
        EntityRenderDispatcher dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
        EntityDispatcherAccess at = (EntityDispatcherAccess) dispatcher;
        if (again || at.gore$offsetX() != atX || at.gore$offsetY() != atY || at.gore$offsetZ() != atZ) {
            // Somebody moved the camera after the start of the frame.
            System.arraycopy(SEEN, 0, VIEW, 0, 12);
            DELTA = DELTA_NOW;
            atX = at.gore$offsetX();
            atY = at.gore$offsetY();
            atZ = at.gore$offsetZ();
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
                if (j.hidden && fine) nameOnly(dispatcher, j.look.renderer, j.who, DELTA);
                else if (j.usual || !fine) dispatcher.render(j.who, DELTA);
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
            GlStateManager.matrixMode(GL11.GL_MODELVIEW);
            GlStateManager.depthMask(true);
            GlStateManager.depthFunc(GL11.GL_LEQUAL);
            GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1f);
            GlStateManager.disableBlend();
            GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GlStateManager.enableLighting();
            return false;
        }
    }

    /** Test only: lets drawing fail once. */
    private static final boolean BREAK = Boolean.getBoolean("gore.test.crowdBreak");

    private static void draw() {
        if (USED.get() == 0) return;
        java.util.Arrays.fill(FIND, 0);
        pileCount = GLOW.parts = 0;
        ITEMS.parts = ITEM_GLOW.parts = 0;
        int shades = 0, near = 0;
        for (int n = 0; n < ordered; n++) {
            Job j = ORDER[n];
            if (j.usual || j.hidden) continue;
            shades += j.shades;
            for (int i = 0; i < j.itemParts; i++) {
                ITEMS.add(j.first + j.row[j.parts + i], j.mesh[j.parts + i]);
                if (j.itemGlows) ITEM_GLOW.add(j.first + j.row[j.parts + i], j.mesh[j.parts + i]);
            }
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
                Pile pile = pile(j.picture[run], twice(j, run) || twice(j, run + 1) || NEAR[n] >>> 32 < CLOSE);
                pile.skin = run == 0;
                for (int i = run == 0 ? 0 : j.end[run - 1]; i < j.end[run]; i++) {
                    pile.add(j.first + j.row[i], j.mesh[i]);
                    if ((j.glow >> i & 1) != 0) (pile.whole ? GLOW : pile.glow()).add(j.first + j.row[i], j.mesh[i]);
                }
            }
        }
        NativeParts.send(ROWS, USED.get());
        GlStateManager.pushMatrix();
        GlStateManager.loadIdentity();
        GlStateManager.disableCull();
        GlStateManager.enableRescaleNormal();
        GlStateManager.enableAlphaTest();
        GlStateManager.disableBlend();
        GlStateManager.enableLighting();
        GlStateManager.depthMask(true);
        GlStateManager.depthFunc(GL11.GL_LEQUAL);
        try {
            boolean glows = false;
            for (int i = 0; i < pileCount; i++) {
                Pile pile = piles[i];
                if (pile.parts == 0) continue;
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
            if (ITEMS.parts > 0) items();
        } finally {
            GlStateManager.clearColor();
            GlStateManager.color4f(1f, 1f, 1f, 1f);
            GlStateManager.disableRescaleNormal();
            GlStateManager.enableCull();
            GlStateManager.popMatrix();
        }
        if (shades > 0) shadows(shades);
    }

    private static final Pile ITEMS = new Pile(), ITEM_GLOW = new Pile();

    /** What ItemRenderer sets around an item, once for all. */
    private static void items() {
        TextureManager textures = Minecraft.getInstance().getTextureManager();
        textures.bind(TextureAtlas.BLOCKS_LOCATION);
        textures.get(TextureAtlas.BLOCKS_LOCATION).pushFilter(false, false);
        GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1f);
        GlStateManager.enableBlend();
        GlStateManager.blendFuncSeparate(770, 771, 1, 0);
        NativeParts.draw(ITEMS.list, ITEMS.parts, 1);
        if (ITEM_GLOW.parts > 0) {
            GlStateManager.depthMask(false);
            GlStateManager.depthFunc(GL11.GL_EQUAL);
            GlStateManager.disableLighting();
            GlStateManager.blendFunc(GL11.GL_SRC_COLOR, GL11.GL_ONE);
            textures.bind(StudioVisuals.GLINT);
            GlStateManager.matrixMode(GL11.GL_TEXTURE);
            for (int pass = 0; pass < 2; pass++) {
                GlStateManager.pushMatrix();
                GlStateManager.scalef(8f, 8f, 8f);
                float slide = Minecraft.getTime() % (pass == 0 ? 3000L : 4873L) / (pass == 0 ? 3000f : 4873f) / 8f;
                GlStateManager.translatef(pass == 0 ? slide : -slide, 0f, 0f);
                GlStateManager.rotatef(pass == 0 ? -50f : 10f, 0f, 0f, 1f);
                int c = StudioVisuals.itemGlint(-8372020, pass == 1);
                GL11.glColor4ub((byte) (c >> 16), (byte) (c >> 8), (byte) c, (byte) (c >> 24));
                NativeParts.draw(ITEM_GLOW.list, ITEM_GLOW.parts, 6);
                GlStateManager.popMatrix();
            }
            GlStateManager.matrixMode(GL11.GL_MODELVIEW);
            GlStateManager.blendFunc(770, 771);
            GlStateManager.enableLighting();
            GlStateManager.depthFunc(GL11.GL_LEQUAL);
            GlStateManager.depthMask(true);
            textures.bind(TextureAtlas.BLOCKS_LOCATION);
        }
        GlStateManager.disableBlend();
        textures.bind(TextureAtlas.BLOCKS_LOCATION);
        textures.get(TextureAtlas.BLOCKS_LOCATION).popFilter();
    }

    private static final Identifier SHADOW = new Identifier("textures/misc/shadow.png");
    private static ByteBuffer shadeRoom = ByteBuffer.allocateDirect(1 << 14).order(ByteOrder.nativeOrder());

    /** All shadows, with the camera's matrix in place. */
    private static void shadows(int quads) {
        if (shadeRoom.capacity() < quads * SHADE * 4) shadeRoom = ByteBuffer.allocateDirect(quads * SHADE * 8).order(ByteOrder.nativeOrder());
        shadeRoom.clear();
        IntBuffer ints = shadeRoom.asIntBuffer();
        for (int n = 0; n < ordered; n++) if (!ORDER[n].usual && !ORDER[n].hidden) ints.put(ORDER[n].shade, 0, ORDER[n].shades * SHADE);
        GlStateManager.enableBlend();
        GlStateManager.blendFunc(770, 771);
        Minecraft.getInstance().getTextureManager().bind(SHADOW);
        GlStateManager.depthMask(false);
        NativeParts.corners(shadeRoom, quads);
        GlStateManager.clearColor();
        GlStateManager.color4f(1f, 1f, 1f, 1f);
        GlStateManager.disableBlend();
        GlStateManager.depthMask(true);
    }

    /** What the game thread still draws for a player: like the renderer, without body and armour. */
    private static void rest(EntityRenderDispatcher dispatcher, Job j) {
        LivingEntity p = j.who;
        RemoteClientPlayerEntity player = j.player;
        Look look = j.look;
        float delta = DELTA;
        boolean cape = player != null && j.cape;
        ArmorMerge.light(j.light & 0xffff, j.light >>> 16);
        if (j.itemUsual || j.arrows || j.skull || cape) {
            GLX.multiTexCoord2f(GLX.GL_TEXTURE1, j.light & 0xffff, j.light >>> 16);
            GlStateManager.color4f(1f, 1f, 1f, 1f);
            GlStateManager.pushMatrix();
            GlStateManager.disableCull();
            try {
                MATRIX.clear();
                for (int c = 0; c < 4; c++) for (int r = 0; r < 4; r++) MATRIX.put(r == 3 ? c == 3 ? 1f : 0f : (float) j.at[r * 4 + c]);
                MATRIX.flip();
                GL11.glLoadMatrix(MATRIX);
                GlStateManager.enableRescaleNormal();
                GlStateManager.enableAlphaTest();
                HumanoidModel m = look.model;
                if (player != null) {
                    // A part that is switched off holds its arrows and its item somewhere else.
                    m.setVisible(true);
                    ModelPart[] parts = body((PlayerModel) m);
                    for (int i = 6; i < 12; i++) parts[i].visible = player.isModelPartVisible(OUTER[i - 6]);
                }
                m.attackAnimationProgress = j.swing;
                m.riding = false;
                m.isBaby = player == null && j.small;
                m.itemInLeftHand = 0;
                m.itemInRightHand = j.hand;
                m.sneaking = j.sneaking;
                m.aimingBow = j.bow;
                if (cape || j.arrows) m.setupAnimation(j.progress, j.speed, j.bob, j.headTurn, j.pitch, SCALE, p);
                else {
                    give(j.arm, m.rightArm);
                    give(j.head, m.head);
                }
                GlStateManager.depthMask(true);
                if (j.itemUsual) look.held.render(p, j.progress, j.speed, delta, j.bob, j.headTurn, j.pitch, SCALE);
                if (j.arrows) look.arrows.render(player, j.progress, j.speed, delta, j.bob, j.headTurn, j.pitch, SCALE);
                if (cape) look.cape.render(player, j.progress, j.speed, delta, j.bob, j.headTurn, j.pitch, SCALE);
                if (j.skull) look.skull.render(p, j.progress, j.speed, delta, j.bob, j.headTurn, j.pitch, SCALE);
                if (j.shape != null) remember(j);
                ItemStack item = p.getDisplayItemInHand();
                if (item != null && item.getItem() instanceof PotionItem) LIQUIDS.putIfAbsent(item.getMetadata(), item.getItem().getDisplayColor(item, 0) | 0xff000000);
                GlStateManager.disableRescaleNormal();
            } catch (RuntimeException e) {
                report(e);
            }
            GLX.multiTexCoord2f(GLX.GL_TEXTURE1, j.light & 0xffff, j.light >>> 16);
            GlStateManager.activeTexture(GLX.GL_TEXTURE1);
            GlStateManager.enableTexture();
            GlStateManager.activeTexture(GLX.GL_TEXTURE0);
            GlStateManager.enableCull();
            GlStateManager.popMatrix();
        }
        look.renderer.renderNameTag(p, j.x, j.y, j.z);
        double y = j.sneaking ? j.y + 0.125 : j.y;
        if (j.burning) {
            GLX.multiTexCoord2f(GLX.GL_TEXTURE1, j.light & 0xffff, j.light >>> 16);
            GlStateManager.color4f(1f, 1f, 1f, 1f);
            look.renderer.postRender(p, j.x, y, j.z, j.turn, delta);
        }
        if (Mod.HITBOX.enabled || dispatcher.shouldRenderHitboxes()) ((EntityDispatcherAccess) dispatcher).gore$renderHitbox(p, j.x, y, j.z, j.turn, delta);
    }

    /** Set while remember() asks the game how an item is held. */
    private static ItemLists.Shape asked;
    private static double[] answer;
    private static int answers;

    /** Lets the game go through the held item once more, with an arm that is nowhere, to see where the item ends up in the hand. */
    private static void remember(Job j) {
        HumanoidModel m = j.look.model;
        ModelPart arm = m.rightArm;
        asked = j.shape;
        answer = null;
        answers = 0;
        GlStateManager.pushMatrix();
        try {
            GlStateManager.loadIdentity();
            arm.x = j.look.thin ? -1f : 0f;
            arm.y = arm.z = arm.rotationX = arm.rotationY = arm.rotationZ = 0f;
            j.look.held.render(j.who, j.progress, j.speed, DELTA, j.bob, j.headTurn, j.pitch, SCALE);
        } finally {
            asked = null;
            GlStateManager.popMatrix();
            give(j.arm, arm);
        }
        if (answer == null || answers != 1) return; // stays with the usual way
        ItemLists.Held held = new ItemLists.Held();
        held.item = j.who.getDisplayItemInHand().getItem();
        held.settings = settings;
        held.at = answer;
        j.shape.held[j.pose] = held;
    }

    /** From ItemLists: an item would be drawn now. True: do not. */
    static boolean asks(ItemLists.Shape shape, boolean item) {
        if (asked == null) return VERIFY && Check.on() && Check.item(shape, item);
        if (!item) return true;
        answers++;
        if (shape == asked) view(answer = new double[12]);
        return true;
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

    /** False when another mod changes how these are drawn: it may not expect other threads, or do something we leave out. */
    static boolean ownCode(Class<?>... all) {
        boolean own = true;
        try {
            for (Class<?> type : all) for (Method method : type.getDeclaredMethods()) for (Annotation note : method.getAnnotations()) {
                if (!note.annotationType().getName().endsWith(".MixinMerged")) continue;
                String from = (String) note.annotationType().getMethod("mixin").invoke(note);
                // OSL, which ships with the client, only lets mods add renderers there.
                if (from.startsWith("gg.gore.") || from.startsWith("org.taumc.") || from.startsWith("net.ornithemc.osl.")) continue;
                System.out.println("[Gore] players, armour stands or particles are drawn the usual way: " + from + "." + method.getName());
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
        private static int at, run, item, players, stands, parts, items, wrong;
        private static double worst;

        static void run(EntityRenderDispatcher dispatcher, Job j) {
            job = j;
            at = 0;
            run = j.player == null && j.who.isInvisible() ? 1 : 0;
            item = 0;
            try { dispatcher.render(j.who, DELTA); }
            finally { job = null; }
            if (item != j.itemParts) wrong("item: " + item + " of " + j.itemParts);
            if (at != j.parts || run != j.runs) wrong("counts: " + at + " of " + j.parts + " parts, " + run + " of " + j.runs + " pictures");
            if (++players % 20000 == 0) System.out.println("Gore crowd check: players " + players + ", stands " + stands + ", parts " + parts + ", items " + items + ", wrong " + wrong + ", furthest off " + worst);
        }

        private static void wrong(String what) {
            if (wrong++ < 10) System.out.println("Gore crowd check WRONG " + job + " " + what);
        }

        public static boolean on() { return VERIFY && job != null; }

        /** A model the usual way would draw now. */
        public static void model(Model any, float progress, float speed, float bob, float headTurn, float pitch, float scale, Identifier picture, int color) {
            any.setupAnimation(progress, speed, bob, headTurn, pitch, scale, job.who);
            boolean stand = any instanceof ArmorStandModel, body = stand || any instanceof PlayerModel;
            ModelPart[] all = stand ? sticks((ArmorStandModel) any) : body ? body((PlayerModel) any) : six((HumanoidModel) any);
            if (stand) stands++;
            FloatBuffer b = MATRIX;
            b.clear();
            GlStateManager.getFloat(GL11.GL_MODELVIEW_MATRIX, b);
            double[] m = new double[12];
            for (int r = 0; r < 3; r++) for (int c = 0; c < 4; c++) m[r * 4 + c] = b.get(c * 4 + r);
            float shift = job.who.isSneaking() && !LegacyEyeHeight.isOldSneakModel() ? 0.2f : 0f;
            double[] want = new double[12], head = m, rest = m;
            if (((HumanoidModel) any).isBaby) {
                resized(head = new double[12], m, 0.75, 1.0);
                resized(rest = new double[12], m, 0.5, 1.5);
            }
            for (ModelPart part : all) {
                if (part.invisible || !part.visible) continue;
                parts++;
                if (at >= job.parts) { wrong("too many parts"); return; }
                turn(want, part == all[0] ? head : rest, part.translateX + part.x * scale, part.translateY + part.y * scale + shift, part.translateZ + part.z * scale, part.rotationX, part.rotationY, part.rotationZ, scale);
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
                if (!have.equals(stand ? ArmorStandRenderer.TEXTURE : body ? job.player.getSkinTextureLocation() : picture)) wrong("picture " + have + " not " + picture);
                if (job.end[run++] != at) wrong("parts of " + have);
            }
        }

        /** An item the usual way would draw now, or its glow. */
        static boolean item(ItemLists.Shape shape, boolean plain) {
            if (job.itemUsual || !plain) return true;
            if (job.skull && item >= job.itemParts) return false; // the block on the head
            double[] m = new double[12];
            view(m);
            for (int k = 0; k < shape.meshes.length; k++, item++) {
                items++;
                if (item >= job.itemParts) { wrong("too many items"); return true; }
                int o = (job.first + job.row[job.parts + item]) * INTS * 4;
                for (int i = 0; i < 12; i++) {
                    double off = Math.abs((float) m[i] - ROWS.getFloat(o + i * 4));
                    if (off > worst) worst = off;
                    if (!(off < 1e-4)) wrong("item number " + i + " off by " + off);
                }
                if (job.mesh[job.parts + item] != shape.meshes[k]) wrong("item mesh");
                ItemStack stack = job.who.getDisplayItemInHand();
                int c = shape.tints[k] == -1 ? -1 : stack.getItem().getDisplayColor(stack, shape.tints[k]) | 0xff000000;
                if (ROWS.getInt(o + 48) != (c & 0xff00ff00 | c >> 16 & 255 | (c & 255) << 16)) wrong("item colour");
                if (ROWS.getInt(o + 52) != ArmorMerge.lightNow()) wrong("item light");
            }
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
