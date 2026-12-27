package gg.gore.client.mixin;

import java.nio.IntBuffer;
import net.minecraft.client.render.vertex.BufferBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(BufferBuilder.class)
public interface ParticleBufferAccess {
    @Accessor("building") boolean gore$p05Building();
    @Accessor("uncolored") boolean gore$p05Uncolored();
    @Accessor("color") int gore$p05ElementIndex();
    @Accessor("offsetX") double gore$p05OffsetX();
    @Accessor("offsetY") double gore$p05OffsetY();
    @Accessor("offsetZ") double gore$p05OffsetZ();
    @Accessor("intBuffer") IntBuffer gore$p05Ints();
    @Accessor("vertexCount") void gore$vertexCount(int count);
    @Invoker("grow") void gore$grow(int ints);
}
