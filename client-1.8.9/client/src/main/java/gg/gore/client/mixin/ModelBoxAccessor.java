package gg.gore.client.mixin;

import net.minecraft.client.render.model.Box;
import net.minecraft.client.render.model.Polygon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Box.class)
public interface ModelBoxAccessor {
    @Accessor("faces") Polygon[] gore$getFaces();
}
