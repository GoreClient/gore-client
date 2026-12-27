package gg.gore.client.mixin;

import gg.gore.client.performance.ItemLists;
import net.minecraft.client.resource.model.BasicBakedModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(BasicBakedModel.class)
abstract class ItemListShapeMixin implements ItemLists.Holder {
    @Unique private ItemLists.Shape gore$itemShape;

    @Override public ItemLists.Shape gore$shape() { return gore$itemShape; }
    @Override public void gore$shape(ItemLists.Shape shape) { gore$itemShape = shape; }
}
