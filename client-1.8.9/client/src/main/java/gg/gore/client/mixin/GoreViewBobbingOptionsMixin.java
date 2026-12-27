package gg.gore.client.mixin;

import gg.gore.client.studio.MinimalViewBobbing;
import java.io.BufferedReader;
import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.VideoOptionsScreen;
import net.minecraft.client.options.GameOptions;
import net.minecraft.client.resource.language.I18n;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Adds a third state to the stock View Bobbing row, not a second toggle. */
@Mixin(GameOptions.class)
abstract class GoreViewBobbingOptionsMixin implements MinimalViewBobbing {
    @Unique private static final String GORE_BOB_KEY = "goreMinimalViewBobbing:";
    @Shadow private Minecraft minecraft;
    @Shadow public boolean viewBobbing;
    @Unique private boolean gore$minimalBobbing;

    @Override
    public boolean gore$minimalViewBobbing() {
        return viewBobbing && gore$minimalBobbing;
    }

    // The stock click flips its boolean first. Only normal On -> Off in the
    // Video Options UI is intercepted; On -> Minimal -> Off -> On is the cycle.
    @Inject(method = "set(Lnet/minecraft/client/options/GameOptions$Option;I)V",
        at = @At(value = "FIELD", target = "Lnet/minecraft/client/options/GameOptions;viewBobbing:Z",
            opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER), require = 1, allow = 1)
    private void gore$cycleBobbing(GameOptions.Option option, int step, CallbackInfo ci) {
        if (option != GameOptions.Option.VIEW_BOBBING) return;
        gore$minimalBobbing = minecraft != null && minecraft.screen instanceof VideoOptionsScreen
            && !viewBobbing && !gore$minimalBobbing;
        viewBobbing |= gore$minimalBobbing;
    }

    @Inject(method = "getAsString(Lnet/minecraft/client/options/GameOptions$Option;)Ljava/lang/String;",
        at = @At("RETURN"), cancellable = true)
    private void gore$minimalLabel(GameOptions.Option option, CallbackInfoReturnable<String> cir) {
        if (option == GameOptions.Option.VIEW_BOBBING && gore$minimalViewBobbing()) {
            cir.setReturnValue(I18n.translate(option.getName()) + ": Minimal");
        }
    }

    @Inject(method = "load()V", at = @At("HEAD"))
    private void gore$clearSavedBobbing(CallbackInfo ci) {
        gore$minimalBobbing = false;
    }

    @Redirect(method = "load()V", at = @At(value = "INVOKE",
        target = "Ljava/io/BufferedReader;readLine()Ljava/lang/String;"), require = 1, allow = 1)
    private String gore$readSavedBobbing(BufferedReader reader) throws IOException {
        String line = reader.readLine();
        if (line != null && line.startsWith(GORE_BOB_KEY)) {
            gore$minimalBobbing = line.equals(GORE_BOB_KEY + "true");
        }
        return line;
    }

    // Persist the extra bit alongside the original bobView record in the
    // existing save. Older clients see ordinary bobbing on, not a new value.
    @ModifyArg(method = "save()V", slice = @Slice(
        from = @At(value = "FIELD", target = "Lnet/minecraft/client/options/GameOptions;viewBobbing:Z", opcode = Opcodes.GETFIELD),
        to = @At(value = "FIELD", target = "Lnet/minecraft/client/options/GameOptions;anaglyph:Z", opcode = Opcodes.GETFIELD)),
        at = @At(value = "INVOKE", target = "Ljava/io/PrintWriter;println(Ljava/lang/String;)V"), index = 0, require = 1, allow = 1)
    private String gore$saveBobbingPreference(String line) {
        return gore$minimalViewBobbing() ? line + System.lineSeparator() + GORE_BOB_KEY + "true" : line;
    }
}
