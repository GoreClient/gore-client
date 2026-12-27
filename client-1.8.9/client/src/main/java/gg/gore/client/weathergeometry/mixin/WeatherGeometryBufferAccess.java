package gg.gore.client.weathergeometry.mixin;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.VertexFormatElement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(BufferBuilder.class)
public interface WeatherGeometryBufferAccess {
    @Accessor(value="f_01127491",remap=false) VertexFormatElement gore$weatherCurrentElement();
}
