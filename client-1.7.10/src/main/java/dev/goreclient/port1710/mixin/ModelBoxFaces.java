package dev.goreclient.port1710.mixin;

import net.minecraft.client.render.model.Box;
import net.minecraft.client.render.model.Polygon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Box.class)
public interface ModelBoxFaces {
    @Accessor("faces") Polygon[] gore$getFaces();
}
