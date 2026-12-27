package gg.gore.client.mixin;

import gg.gore.client.performance.RetainedItemRun;
import gg.gore.client.performance.ItemRunStackGuard;
import java.nio.ByteOrder;
import java.util.List;
import net.minecraft.client.render.entity.ItemRenderer;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.resource.manager.ResourceManager;
import net.minecraft.client.resource.model.BakedQuad;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Preserve outer ItemRenderer ownership and decline unaudited mod stacks. */
@Mixin(ItemRenderer.class)
abstract class ItemRunCacheAdapterMixin {
    @Unique private static final String gore$p04RunKey="gore.performance.p04ItemRuns";
    @Unique private static final boolean gore$p04Runs=Boolean.getBoolean(gore$p04RunKey)
            && !Boolean.getBoolean(gore$p04RunKey+".forceOff")
            && ByteOrder.nativeOrder()==ByteOrder.LITTLE_ENDIAN && ItemRunStackGuard.allowed();
    @Unique private final RetainedItemRun gore$p04RunCache=gore$p04Runs?new RetainedItemRun():null;

    @Inject(method="renderQuads(Lnet/minecraft/client/render/vertex/BufferBuilder;Ljava/util/List;ILnet/minecraft/item/ItemStack;)V",
            at=@At("HEAD"),cancellable=true)
    private void gore$p04AppendRun(BufferBuilder buffer,List<BakedQuad> quads,int color,ItemStack stack,CallbackInfo ci){
        if(!gore$p04Runs || buffer.getClass()!=BufferBuilder.class || !(buffer instanceof ParticleBufferAccess))return;
        ParticleBufferAccess access=(ParticleBufferAccess)buffer;
        if(gore$p04RunCache.append(buffer,quads,color,stack,access.gore$p05Building(),
                access.gore$p05Uncolored(),access.gore$p05ElementIndex(),access.gore$p05Ints()))ci.cancel();
    }

    @Inject(method="reload",at=@At("HEAD"))
    private void gore$p04InvalidateRuns(ResourceManager resources,CallbackInfo ci){
        if(gore$p04RunCache!=null)gore$p04RunCache.clear();
    }
}
