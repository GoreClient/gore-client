package gg.gore.client.performance;

import gg.gore.client.mixin.EntityRendererAccess;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.mob.MobEntity;
import net.minecraft.resource.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;

/**
 * The round shadows of mobs, dropped items and everything else that is not on PlayerCrowd's list: gathered while the
 * entities are drawn, then drawn together. What the ground is like is looked up once a tick for every block.
 */
public final class GroundShadows {
    private static final boolean ON = NativeParts.ON && !Boolean.getBoolean("gore.performance.groundShadows.forceOff");
    private static final Identifier PICTURE = new Identifier("textures/misc/shadow.png");
    private static final int QUAD = 24, TABLE = 4096;
    private static final BlockPos.Mutable PLACE = new BlockPos.Mutable();
    private static final long[] KEYS = new long[TABLE];
    private static final int[] TICKS = new int[TABLE];
    private static final Block[] BLOCKS = new Block[TABLE];
    private static final float[] LIGHTS = new float[TABLE];
    private static int[] data = new int[256 * QUAD];
    private static int quads;
    private static boolean open;
    private static ByteBuffer room = ByteBuffer.allocateDirect(1 << 14).order(ByteOrder.nativeOrder());

    private GroundShadows() {}

    /** Before the first entity. */
    static void begin() {
        open = ON;
        quads = 0;
    }

    private static int at(World world, int x, int y, int z) {
        long key = (long) x << 38 ^ (long) (z & 0x3ffffff) << 12 ^ y & 0xfff;
        int at = (x * 31 + z) * 31 + y & TABLE - 1;
        if (KEYS[at] != key || TICKS[at] != EntityLight.tick) {
            Block block = world.getBlockState(PLACE.set(x, y - 1, z)).getBlock();
            PLACE.set(x, y, z);
            boolean lies = block.getRenderType() != -1 && world.getRawBrightness(PLACE) > 3 && block.isCube();
            BLOCKS[at] = lies ? block : null;
            if (lies) LIGHTS[at] = world.getBrightness(PLACE);
            KEYS[at] = key;
            TICKS[at] = EntityLight.tick;
        }
        return at;
    }

    /** From EntityRenderer.renderShadow. False: it has to draw the shadow itself. */
    public static boolean add(EntityRenderer<?> renderer, Entity entity, double x, double y, double z, float strength, float delta) {
        if (!open) return false;
        World world = entity.world;
        float size = ((EntityRendererAccess) renderer).gore$shadowSize();
        if (entity instanceof MobEntity) {
            size *= ((MobEntity) entity).getShadowScale();
            if (((MobEntity) entity).isBaby()) size *= 0.5f;
        }
        double wx = entity.prevX + (entity.x - entity.prevX) * delta, wy = entity.prevY + (entity.y - entity.prevY) * delta, wz = entity.prevZ + (entity.z - entity.prevZ) * delta;
        double up = 0.0, ox = x - wx, oy = y - wy, oz = z - wz;
        int x0 = MathHelper.floor(wx - size), x1 = MathHelper.floor(wx + size), y0 = MathHelper.floor(wy + up - size), y1 = MathHelper.floor(wy + up),
                z0 = MathHelper.floor(wz - size), z1 = MathHelper.floor(wz + size);
        for (int bz = z0; bz <= z1; bz++) for (int by = y0; by <= y1; by++) for (int bx = x0; bx <= x1; bx++) {
            int at = at(world, bx, by, bz);
            Block block = BLOCKS[at];
            if (block == null) continue;
            double alpha = (strength - (y + up - (by + oy)) / 2.0) * 0.5 * LIGHTS[at];
            if (alpha < 0.0) continue;
            if (alpha > 1.0) alpha = 1.0;
            double ax = bx + block.getMinX() + ox, cx = bx + block.getMaxX() + ox, h = by + block.getMinY() + oy + 0.015625,
                    az = bz + block.getMinZ() + oz, cz = bz + block.getMaxZ() + oz;
            // Only as far as the round picture goes: left of it the engine paints white (see `text` there), for the lines under a text.
            ax = Math.max(ax, x - size); cx = Math.min(cx, x + size); az = Math.max(az, z - size); cz = Math.min(cz, z + size);
            if (ax >= cx || az >= cz) continue;
            float u0 = (float) ((x - ax) / 2.0 / size + 0.5), u1 = Math.max(1e-4f, (float) ((x - cx) / 2.0 / size + 0.5)),
                    v0 = (float) ((z - az) / 2.0 / size + 0.5), v1 = (float) ((z - cz) / 2.0 / size + 0.5);
            int color = (int) ((float) alpha * 255f) << 24 | 0xffffff, o = quads++ * QUAD;
            if (o + QUAD > data.length) data = java.util.Arrays.copyOf(data, data.length * 2);
            corner(o, ax, h, az, u0, v0, color);
            corner(o + 6, ax, h, cz, u0, v1, color);
            corner(o + 12, cx, h, cz, u1, v1, color);
            corner(o + 18, cx, h, az, u1, v0, color);
        }
        return true;
    }

    private static void corner(int o, double x, double y, double z, float u, float v, int color) {
        int[] to = data;
        to[o] = Float.floatToRawIntBits((float) x);
        to[o + 1] = Float.floatToRawIntBits((float) y);
        to[o + 2] = Float.floatToRawIntBits((float) z);
        to[o + 3] = Float.floatToRawIntBits(u);
        to[o + 4] = Float.floatToRawIntBits(v);
        to[o + 5] = color;
    }

    /** After the last entity, with the camera's matrix in place. */
    static void finish() {
        open = false;
        int n = quads;
        quads = 0;
        if (n == 0) return;
        if (room.capacity() < n * QUAD * 4) room = ByteBuffer.allocateDirect(n * QUAD * 8).order(ByteOrder.nativeOrder());
        room.clear();
        room.asIntBuffer().put(data, 0, n * QUAD);
        GlStateManager.enableBlend();
        GlStateManager.blendFunc(770, 771);
        Minecraft.getInstance().getTextureManager().bind(PICTURE);
        GlStateManager.depthMask(false);
        NativeParts.corners(room, n);
        GlStateManager.clearColor();
        GlStateManager.color4f(1f, 1f, 1f, 1f);
        GlStateManager.disableBlend();
        GlStateManager.depthMask(true);
    }
}
