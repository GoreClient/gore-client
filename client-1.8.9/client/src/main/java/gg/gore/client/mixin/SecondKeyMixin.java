package gg.gore.client.mixin;

import gg.gore.client.studio.SecondKeys;
import java.util.List;
import net.minecraft.client.options.KeyBinding;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The second key of an action does the same as the first. Letting go of one while the other is held changes nothing. */
@Mixin(KeyBinding.class)
abstract class SecondKeyMixin {
    @Shadow @Final private static List<KeyBinding> ALL;
    @Shadow private boolean pressed;
    @Shadow private int clickCount;

    @Inject(method = "click(I)V", at = @At("RETURN"), require = 1)
    private static void gore$click(int code, CallbackInfo callback) {
        if (code == 0 || code < -100) return;   // below -100: the mouse only moved
        for (Object one : ALL) if (SecondKeys.of((KeyBinding) one) == code) ((SecondKeyMixin) one).clickCount++;
    }

    @Inject(method = "set(IZ)V", at = @At("RETURN"), require = 1)
    private static void gore$set(int code, boolean down, CallbackInfo callback) {
        if (code == 0 || code < -100) return;   // below -100: the mouse only moved
        for (Object one : ALL) {
            KeyBinding binding = (KeyBinding) one;
            int second = SecondKeys.of(binding);
            if (second == 0) continue;
            if (second == code) ((SecondKeyMixin) one).pressed = down || SecondKeys.down(binding.getKeyCode());
            else if (!down && binding.getKeyCode() == code && SecondKeys.down(second)) ((SecondKeyMixin) one).pressed = true;
        }
    }
}
