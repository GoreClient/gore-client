package dev.goreclient.port1710.mixin;

import net.minecraft.block.Block;
import net.minecraft.item.BlockItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(BlockItem.class)
public interface BlockItemBlock {
    @Accessor("block") Block gore1710$block();
}
