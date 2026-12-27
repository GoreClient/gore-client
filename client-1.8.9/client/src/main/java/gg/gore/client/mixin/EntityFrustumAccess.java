package gg.gore.client.mixin;

import net.minecraft.client.render.FrustumCuller;
import net.minecraft.client.render.FrustumData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(FrustumCuller.class)
public interface EntityFrustumAccess {
    @Accessor("frustum") FrustumData gore$p04FrustumData();
    @Accessor("offsetX") double gore$p04OffsetX();
    @Accessor("offsetY") double gore$p04OffsetY();
    @Accessor("offsetZ") double gore$p04OffsetZ();
}
