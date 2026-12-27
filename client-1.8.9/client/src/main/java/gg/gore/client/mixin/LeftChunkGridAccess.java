package gg.gore.client.mixin;

import net.minecraft.client.render.world.RenderChunkStorage;
import net.minecraft.client.render.world.WorldRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(WorldRenderer.class)
public interface LeftChunkGridAccess {
    @Accessor("chunkStorage") RenderChunkStorage gore$chunkGrid();
    @Accessor("chunkStorage") void gore$chunkGrid(RenderChunkStorage grid);
}
