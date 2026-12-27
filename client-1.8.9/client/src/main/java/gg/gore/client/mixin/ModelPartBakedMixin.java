package gg.gore.client.mixin;

import gg.gore.client.performance.BakedPart;
import net.minecraft.client.render.model.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** A place on every model part for its prepared shape. */
@Mixin(ModelPart.class)
abstract class ModelPartBakedMixin implements BakedPart.Holder {
    @Unique private BakedPart gore$bakedPart;

    @Override public BakedPart gore$baked() { return gore$bakedPart; }
    @Override public void gore$baked(BakedPart part) { gore$bakedPart = part; }
}
