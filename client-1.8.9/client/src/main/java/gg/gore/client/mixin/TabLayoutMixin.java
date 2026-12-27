package gg.gore.client.mixin;

import com.google.common.collect.Ordering;
import gg.gore.client.performance.p05.AsciiWidthOwner;
import gg.gore.client.performance.p05.TabOrderCache;
import java.util.List;
import net.minecraft.client.gui.overlay.PlayerTabOverlay;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.client.render.TextRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerTabOverlay.class)
abstract class TabLayoutMixin {
    @Unique private static final boolean gore$p05TabOrderEnabled = Boolean.getBoolean("gore.performance.p05TabOrder")
            && !Boolean.getBoolean("gore.performance.p05TabOrder.forceOff");
    @Unique private static final boolean gore$p05TabWidthsEnabled = Boolean.getBoolean("gore.performance.p05TabWidths")
            && !Boolean.getBoolean("gore.performance.p05TabWidths.forceOff");
    @Unique private TabOrderCache gore$p05TabCache;
    @Unique private AsciiWidthOwner gore$p05TabWidthCache;

    @Redirect(method = "render", at = @At(value = "INVOKE",
            target = "Lcom/google/common/collect/Ordering;sortedCopy(Ljava/lang/Iterable;)Ljava/util/List;", remap = false))
    private List<PlayerInfo> gore$p05TabOrder(Ordering<PlayerInfo> comparator, Iterable<PlayerInfo> input) {
        if (!gore$p05TabOrderEnabled) return comparator.sortedCopy(input);
        if (gore$p05TabCache == null) gore$p05TabCache = new TabOrderCache();
        return gore$p05TabCache.get(comparator, input);
    }

    @Redirect(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/TextRenderer;getWidth(Ljava/lang/String;)I"))
    private int gore$p05TabWidth(TextRenderer text, String value) {
        if ((!gore$p05TabWidthsEnabled && !AsciiWidthOwner.ENABLED) || text.getClass() != TextRenderer.class) return text.getWidth(value);
        if (gore$p05TabWidthCache == null) gore$p05TabWidthCache = new AsciiWidthOwner();
        return gore$p05TabWidthCache.measure(text, value, gore$p05TabWidthsEnabled);
    }

    @Inject(method = "setVisible", at = @At("HEAD"))
    private void gore$p05TabVisibility(boolean visible, CallbackInfo ci) {
        if (!visible) gore$p05ClearTab();
    }

    @Inject(method = "reset", at = @At("HEAD"))
    private void gore$p05TabReset(CallbackInfo ci) { gore$p05ClearTab(); }

    @Unique private void gore$p05ClearTab() {
        if (gore$p05TabCache != null) gore$p05TabCache.clear();
        if (gore$p05TabWidthCache != null) gore$p05TabWidthCache.clear();
    }
}
