package gg.gore.client.mixin;

import java.util.List;
import net.minecraft.client.resource.model.BasicBakedModel;
import net.minecraft.client.resource.model.BakedQuad;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Inspect the actual list owner before calling any potentially custom List methods. */
@Mixin(BasicBakedModel.class)
public interface GuiIconModelAccess {
    @Accessor("culledFaces")
    List<List<BakedQuad>> gore$p04GuiFaces();
}
