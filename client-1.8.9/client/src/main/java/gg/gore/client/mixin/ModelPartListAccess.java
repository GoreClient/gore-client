package gg.gore.client.mixin;

import net.minecraft.client.render.model.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ModelPart.class)
public interface ModelPartListAccess {
    @Accessor("compiled")
    boolean gore$isCompiled();

    @Accessor("glList")
    int gore$list();
}
