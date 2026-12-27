package gg.gore.client.mixin;

import gg.gore.client.performance.WholeItemModel;
import gg.gore.client.performance.WholeItemModelStackGuard;
import net.minecraft.client.render.entity.ItemRenderer;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.Tesselator;
import net.minecraft.client.resource.manager.ResourceManager;
import net.minecraft.client.resource.model.BasicBakedModel;
import net.minecraft.client.resource.model.BakedModel;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** One early whole-model transaction; on success the older list/GUI callbacks are unreachable. */
@Mixin(ItemRenderer.class)
abstract class WholeItemModelMixin {
    @Unique private static final String gore$p06WholeItemKey = "gore.performance.p06WholeItemModel";
    @Unique private static final boolean gore$p06WholeItemEnabled = Boolean.getBoolean(gore$p06WholeItemKey)
            && !Boolean.getBoolean(gore$p06WholeItemKey + ".forceOff") && WholeItemModelStackGuard.allowed();
    @Unique private final WholeItemModel gore$p06WholeItemCache = gore$p06WholeItemEnabled ? new WholeItemModel() : null;

    @Inject(method = "render(Lnet/minecraft/client/resource/model/BakedModel;ILnet/minecraft/item/ItemStack;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/vertex/BufferBuilder;begin(ILnet/minecraft/client/render/vertex/VertexFormat;)V",
                    shift = At.Shift.AFTER), cancellable = true, require = 1)
    private void gore$p06WholeItemBase(BakedModel model, int color, ItemStack stack, CallbackInfo ci) {
        if (!gore$p06WholeItemEnabled || color != -1 || stack == null || model == null
                || model.getClass() != BasicBakedModel.class || !(model instanceof GuiIconModelAccess)) return;
        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buffer = tess.getBuffer();
        if (!(buffer instanceof ParticleBufferAccess)) return;
        ParticleBufferAccess access = (ParticleBufferAccess)buffer;
        if (gore$p06WholeItemCache.append(buffer, model, ((GuiIconModelAccess)model).gore$p04GuiFaces(),
                model.getQuads(), color, stack, access.gore$p05Building(), access.gore$p05Uncolored(),
                access.gore$p05ElementIndex(), access.gore$p05Ints())) {
            tess.end();
            ci.cancel();
        }
    }
    @Inject(method = "reload", at = @At("HEAD"), require = 1)
    private void gore$p06WholeItemReload(ResourceManager resources, CallbackInfo ci) {
        if (gore$p06WholeItemCache != null) gore$p06WholeItemCache.clear();
    }
}
