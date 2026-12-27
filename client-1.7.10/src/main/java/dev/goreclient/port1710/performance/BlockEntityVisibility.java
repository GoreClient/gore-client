package dev.goreclient.port1710.performance;

import net.minecraft.block.entity.*;
import net.minecraft.client.render.Culler;
import net.minecraft.client.render.FrustumCuller;
import net.minecraft.client.render.block.entity.*;

/** The world pass draws every loaded block entity in range. Skip those that are wholly off screen. */
public final class BlockEntityVisibility {
    private static FrustumCuller frustum;

    private BlockEntityVisibility() {}

    public static void begin(Culler culler) {
        frustum = RenderOptions.Feature.BLOCK_ENTITIES.enabled() && culler instanceof FrustumCuller ? (FrustumCuller) culler : null;
    }
    public static void end() { frustum = null; }

    public static boolean isOutside(BlockEntityRenderDispatcher dispatcher, BlockEntity entity) {
        if (frustum == null || entity == null || !bounded(dispatcher, entity)) return false;
        int x = entity.x, y = entity.y, z = entity.z;
        // Include double chests, animated lids and books, and sign text.
        return !frustum.isVisible(x - 1.0, y - 1.0, z - 1.0, x + 2.0, y + 2.0, z + 2.0);
    }

    /** Only kinds that stay within one block of their own, drawn by the game's own renderer. */
    private static boolean bounded(BlockEntityRenderDispatcher dispatcher, BlockEntity entity) {
        Class<?> type = entity.getClass();
        Class<?> expected;
        if (type == SignBlockEntity.class) expected = SignRenderer.class;
        else if (type == ChestBlockEntity.class) expected = ChestRenderer.class;
        else if (type == EnderChestBlockEntity.class) expected = EnderChestRenderer.class;
        else if (type == EnchantingTableBlockEntity.class) expected = EnchantingTableRenderer.class;
        else if (type == SkullBlockEntity.class) expected = SkullRenderer.class;
        else return false;
        BlockEntityRenderer renderer = dispatcher.getRenderer(entity);
        return renderer != null && renderer.getClass() == expected;
    }
}
