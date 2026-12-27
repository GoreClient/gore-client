package dev.goreclient.port1710.mixin;

import net.minecraft.client.render.model.Polygon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Polygon.class)
public interface ModelFaceSide {
    @Accessor("flipNormal") boolean gore$flipsNormal();
}
