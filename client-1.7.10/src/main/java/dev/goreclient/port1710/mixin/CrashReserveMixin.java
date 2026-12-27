package dev.goreclient.port1710.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Vanilla sets 10 MiB aside for showing its out-of-memory screen. 2 MiB is enough for that. */
@Mixin(Minecraft.class)
abstract class CrashReserveMixin {
    @ModifyConstant(method = "<clinit>", constant = @Constant(intValue = 10485760), require = 1, allow = 1)
    private static int gore$reserve(int bytes) { return 2097152; }
}
