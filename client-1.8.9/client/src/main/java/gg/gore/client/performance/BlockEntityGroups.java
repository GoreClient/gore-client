package gg.gore.client.performance;

import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.block.entity.BannerBlockEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.block.entity.EnchantingTableBlockEntity;
import net.minecraft.block.entity.EnderChestBlockEntity;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.block.entity.SkullBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.block.entity.BlockEntityRenderDispatcher;
import net.minecraft.util.math.BlockPos;

/**
 * Rejects all block entities of a 16-block section at once when none is near enough or on screen. What is left is drawn
 * one by one as before, with its own tests. Off: -Dgore.performance.blockEntityGroups=false
 *
 * <p>Recording a section's signs into one display list was tried here and was about 4% slower on a GTX 1060.</p>
 */
public final class BlockEntityGroups implements Predicate<List<BlockEntity>> {
    private static final boolean ENABLED = !"false".equals(System.getProperty("gore.performance.blockEntityGroups"));
    private static final double RANGE = 4096.0; // BlockEntity's squared view distance
    private static final IdentityHashMap<List<BlockEntity>, Group> GROUPS = new IdentityHashMap<>();
    private static Object world;
    private static boolean installed;
    private static long frame;

    private static final class Group {
        boolean bounded = true;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        long seen;
    }

    private BlockEntityGroups() {}

    /** Hooks into the renderer's block entity pass. Renderers without the hook keep drawing one by one. */
    private static void install() {
        if (!ENABLED) return;
        try {
            Class.forName("org.taumc.velox.blockentity.BlockEntityLists").getField("drawer").set(null, new BlockEntityGroups());
        } catch (ReflectiveOperationException | LinkageError absent) {
            // another renderer
        }
    }

    /** Whether nothing in the list needs drawing. */
    @Override
    public boolean test(List<BlockEntity> list) {
        if (!BlockEntityVisibility.inWorldPass() || !RenderOptions.Feature.BLOCK_ENTITIES.enabled()) return false;
        Group group = GROUPS.get(list);
        if (group == null) GROUPS.put(list, group = scan(list));
        group.seen = frame;
        if (!group.bounded) return false;
        BlockEntityRenderDispatcher dispatcher = BlockEntityRenderDispatcher.INSTANCE;
        // The dispatcher measures to the middle of each block.
        double x = away(dispatcher.cameraX, group.minX + 0.5, group.maxX + 0.5),
            y = away(dispatcher.cameraY, group.minY + 0.5, group.maxY + 0.5),
            z = away(dispatcher.cameraZ, group.minZ + 0.5, group.maxZ + 0.5);
        return x * x + y * y + z * z >= RANGE || !BlockEntityVisibility.boxVisible(group.minX - 1.0, group.minY - 1.0,
            group.minZ - 1.0, group.maxX + 2.0, group.maxY + 2.0, group.maxZ + 2.0);
    }

    private static double away(double at, double low, double high) {
        return at < low ? low - at : at > high ? at - high : 0;
    }

    private static Group scan(List<BlockEntity> list) {
        Group group = new Group();
        for (BlockEntity entity : list) {
            Class<?> type = entity == null ? null : entity.getClass();
            boolean known = type == SignBlockEntity.class || type == ChestBlockEntity.class || type == EnderChestBlockEntity.class
                || type == EnchantingTableBlockEntity.class || type == SkullBlockEntity.class || type == BannerBlockEntity.class;
            if (!known || entity.getSquaredViewDistance() != RANGE || !BlockEntityVisibility.vanillaRenderer(entity)) {
                group.bounded = false;
                break;
            }
            BlockPos pos = entity.getPos();
            group.minX = Math.min(group.minX, pos.getX());
            group.minY = Math.min(group.minY, pos.getY());
            group.minZ = Math.min(group.minZ, pos.getZ());
            group.maxX = Math.max(group.maxX, pos.getX());
            group.maxY = Math.max(group.maxY, pos.getY());
            group.maxZ = Math.max(group.maxZ, pos.getZ());
        }
        return group;
    }

    /** Once per frame, before anything is drawn. */
    public static void onRenderBegin(Minecraft game) {
        if (!installed) {
            installed = true;
            install();
        }
        if (world != game.world) {
            world = game.world;
            GROUPS.clear();
        }
        // Sections get a new list whenever they are rebuilt: drop those that were not looked at for a while.
        if ((++frame & 255) == 0) {
            Iterator<Group> all = GROUPS.values().iterator();
            while (all.hasNext()) if (frame - all.next().seen >= 1024) all.remove();
        }
    }
}
