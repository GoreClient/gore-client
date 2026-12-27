package gg.gore.menu.mixin;

import gg.gore.menu.PauseMenu;
import net.minecraft.client.gui.screen.menu.GameMenuScreen;
import net.minecraft.client.gui.screen.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The Esc menu in Gore's look. The game keeps its buttons, their clicks and every way out. */
@Mixin(GameMenuScreen.class)
abstract class GorePauseMixin extends Screen {
    @Unique private PauseMenu gore$pause;

    @Inject(method="init()V", at=@At("RETURN"))
    private void gore$init(CallbackInfo ci) { gore$pause = PauseMenu.create(minecraft, this, buttons); }

    @Inject(method="render(IIF)V", at=@At("HEAD"), cancellable=true)
    private void gore$paint(int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (gore$pause == null) return;
        ci.cancel();
        gore$pause.render(mouseX, mouseY);
    }
}
