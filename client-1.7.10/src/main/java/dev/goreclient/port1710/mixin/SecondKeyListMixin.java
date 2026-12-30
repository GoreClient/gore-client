package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.SecondKeys;
import net.minecraft.client.gui.screen.menu.options.ControlsListWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Room for the second key box. */
@Mixin(ControlsListWidget.class)
abstract class SecondKeyListMixin {
    @ModifyConstant(method = "getRowWidth()I", constant = @Constant(intValue = 32), require = 1)
    private int gore1710$row(int more) { return more + SecondKeys.wider(); }

    @ModifyConstant(method = "getScrollbarPosition()I", constant = @Constant(intValue = 15), require = 1)
    private int gore1710$bar(int more) { return more + SecondKeys.wider() / 2; }
}
