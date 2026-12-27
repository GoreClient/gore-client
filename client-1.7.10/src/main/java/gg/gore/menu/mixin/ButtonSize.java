package gg.gore.menu.mixin;

import net.minecraft.client.gui.widget.ButtonWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ButtonWidget.class)
public interface ButtonSize {
    @Accessor("height") int gore$height();
    @Accessor("width") void gore$width(int width);
    @Accessor("height") void gore$height(int height);
}
