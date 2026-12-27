package gg.gore.client.mixin;

import gg.gore.client.performance.GuiIconGeometry;
import gg.gore.client.performance.GuiIconStackGuard;
import java.nio.ByteOrder;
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
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Retain only the original GUI base-model vertices, at the original draw boundary. */
@Mixin(ItemRenderer.class)
abstract class GuiIconGeometryMixin {
    @Unique private static final String gore$p04GuiKey = "gore.performance.p04GuiIconGeometry";
    @Unique private static final boolean gore$p04GuiEnabled = Boolean.getBoolean(gore$p04GuiKey)
            && !Boolean.getBoolean(gore$p04GuiKey + ".forceOff")
            && ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN && GuiIconStackGuard.allowed();
    @Unique private final GuiIconGeometry gore$p04GuiCache = gore$p04GuiEnabled ? new GuiIconGeometry() : null;
    @Unique private BakedModel gore$p04GuiModel;
    @Unique private ItemStack gore$p04GuiStack;

    @Redirect(method = "renderGuiItemModel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/entity/ItemRenderer;renderItem(Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/resource/model/BakedModel;)V"), require = 1)
    private void gore$p04GuiScope(ItemRenderer owner, ItemStack stack, BakedModel model) {
        if (!gore$p04GuiEnabled) {
            owner.renderItem(stack, model);
            return;
        }
        BakedModel oldModel = gore$p04GuiModel;
        ItemStack oldStack = gore$p04GuiStack;
        gore$p04GuiModel = model;
        gore$p04GuiStack = stack;
        try {
            owner.renderItem(stack, model);
        } finally {
            gore$p04GuiModel = oldModel;
            gore$p04GuiStack = oldStack;
        }
    }

    @Inject(method = "render(Lnet/minecraft/client/resource/model/BakedModel;ILnet/minecraft/item/ItemStack;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/Direction;values()[Lnet/minecraft/util/math/Direction;"),
            cancellable = true, require = 1)
    private void gore$p04GuiBase(BakedModel model, int color, ItemStack stack, CallbackInfo ci) {
        if (!gore$p04GuiEnabled || stack == null || stack != gore$p04GuiStack
                || model != gore$p04GuiModel || color != -1 || model.getClass() != BasicBakedModel.class
                || !(model instanceof GuiIconModelAccess)) return;
        Tesselator tesselator = Tesselator.getInstance();
        BufferBuilder buffer = tesselator.getBuffer();
        if (!(buffer instanceof ParticleBufferAccess)) return;
        ParticleBufferAccess access = (ParticleBufferAccess) buffer;
        if (gore$p04GuiCache.append(buffer, model, ((GuiIconModelAccess) model).gore$p04GuiFaces(),
                model.getQuads(), access.gore$p05Building(), access.gore$p05Uncolored(),
                access.gore$p05ElementIndex(), access.gore$p05Ints())) {
            tesselator.end();
            ci.cancel();
        }
    }

    @Inject(method = "reload", at = @At("HEAD"), require = 1)
    private void gore$p04GuiReload(ResourceManager resources, CallbackInfo ci) {
        if (gore$p04GuiCache != null) gore$p04GuiCache.clear();
    }
}
