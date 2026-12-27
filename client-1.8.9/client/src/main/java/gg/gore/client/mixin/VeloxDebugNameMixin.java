package gg.gore.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Velox appends this label to F3's right-hand system info. */
@Pseudo
@Mixin(targets = "org.taumc.celeritas.impl.debug.CeleritasDebugStrings", remap = false)
abstract class VeloxDebugNameMixin {
    @ModifyConstant(method = "getStringsToRender", constant = @Constant(stringValue = "Celeritas"),
            remap = false, require = 0, allow = 1)
    private static String gore$rendererName(String original) {
        return "Velox";
    }
}
