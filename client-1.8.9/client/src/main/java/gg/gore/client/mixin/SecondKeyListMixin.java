package gg.gore.client.mixin;

import gg.gore.client.studio.SecondKeys;
import net.minecraft.client.gui.screen.options.ControlsListWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Room for the second key box. */
@Mixin(ControlsListWidget.class)
abstract class SecondKeyListMixin {
    @ModifyConstant(method = "getRowWidth()I", constant = @Constant(intValue = 32), require = 1)
    private int gore$row(int more) { return more + SecondKeys.wider(); }

    @ModifyConstant(method = "getScrollbarPosition()I", constant = @Constant(intValue = 15), require = 1)
    private int gore$bar(int more) { return more + SecondKeys.wider() / 2; }
}
