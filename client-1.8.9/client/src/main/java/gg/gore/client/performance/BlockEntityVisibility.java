package gg.gore.client.performance;

import net.minecraft.block.entity.BannerBlockEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.block.entity.EnchantingTableBlockEntity;
import net.minecraft.block.entity.EnderChestBlockEntity;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.block.entity.SkullBlockEntity;
import net.minecraft.client.render.FrustumCuller;
import net.minecraft.client.render.block.entity.BannerRenderer;
import net.minecraft.client.render.block.entity.BlockEntityRenderDispatcher;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.client.render.block.entity.ChestRenderer;
import net.minecraft.client.render.block.entity.EnchantingTableRenderer;
import net.minecraft.client.render.block.entity.EnderChestRenderer;
import net.minecraft.client.render.block.entity.SignRenderer;
import net.minecraft.client.render.block.entity.SkullRenderer;
import net.minecraft.util.math.BlockPos;

public final class BlockEntityVisibility {
    private static FrustumCuller frustum;

    private BlockEntityVisibility() {}

    static boolean inWorldPass() { return frustum != null; }

    public static FrustumCuller setFrustum(FrustumCuller current) {
        FrustumCuller previous = frustum;
        frustum = current;
        return previous;
    }

    static boolean boxVisible(double x0, double y0, double z0, double x1, double y1, double z1) {
        return frustum == null || frustum.isVisible(x0, y0, z0, x1, y1, z1);
    }

    /** Whether the entity is a kind that stays within one block of its own, drawn by vanilla's own renderer. */
    static boolean vanillaRenderer(BlockEntity entity) {
        return bounded(BlockEntityRenderDispatcher.INSTANCE, entity);
    }

    public static boolean isOutside(BlockEntityRenderDispatcher dispatcher, BlockEntity entity) {
        if (frustum == null || entity == null || !bounded(dispatcher, entity)) return false;
        BlockPos pos = entity.getPos();
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        // Include double chests, animated lids and books, banner cloth, and sign text.
        return !frustum.isVisible(x - 1.0, y - 1.0, z - 1.0, x + 2.0, y + 2.0, z + 2.0);
    }

    private static boolean bounded(BlockEntityRenderDispatcher dispatcher, BlockEntity entity) {
        Class<?> type = entity.getClass();
        Class<?> expected;
        if (type == SignBlockEntity.class) expected = SignRenderer.class;
        else if (type == BannerBlockEntity.class) expected = BannerRenderer.class;
        else if (type == ChestBlockEntity.class) expected = ChestRenderer.class;
        else if (type == EnderChestBlockEntity.class) expected = EnderChestRenderer.class;
        else if (type == EnchantingTableBlockEntity.class) expected = EnchantingTableRenderer.class;
        else if (type == SkullBlockEntity.class) expected = SkullRenderer.class;
        else return false;
        BlockEntityRenderer<?> renderer = dispatcher.getRenderer(entity);
        return renderer != null && renderer.getClass() == expected;
    }
}
