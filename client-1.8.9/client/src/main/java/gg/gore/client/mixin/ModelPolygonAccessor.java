package gg.gore.client.mixin;

import net.minecraft.client.render.model.Polygon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Polygon.class)
public interface ModelPolygonAccessor {
    @Accessor("flipNormal") boolean gore$flipsNormal();
}
