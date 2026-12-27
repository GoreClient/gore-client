package gg.gore.client.mixin;

import net.minecraft.entity.data.SyncedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Whether an entity sneaks, burns, is small or has a name is asked many times per entity and frame, each time through a
 * lock and a map. The entries of an entity are never replaced, only what is in them, so they are kept in a plain list.
 */
@Mixin(SyncedData.class)
abstract class SyncedDataFastMixin {
    @Unique private static final boolean gore$on = !Boolean.getBoolean("gore.performance.fastEntityData.forceOff");
    @Unique private final SyncedData.Entry[] gore$known = new SyncedData.Entry[32];

    @Inject(method = "getEntry(I)Lnet/minecraft/entity/data/SyncedData$Entry;", at = @At("HEAD"), cancellable = true, require = 1)
    private void gore$known(int id, CallbackInfoReturnable<SyncedData.Entry> callback) {
        if (!gore$on || id < 0 || id >= 32) return;
        SyncedData.Entry entry = gore$known[id];
        if (entry != null) callback.setReturnValue(entry);
    }

    @Inject(method = "getEntry(I)Lnet/minecraft/entity/data/SyncedData$Entry;", at = @At("RETURN"), require = 1)
    private void gore$keep(int id, CallbackInfoReturnable<SyncedData.Entry> callback) {
        if (gore$on && id >= 0 && id < 32) gore$known[id] = callback.getReturnValue();
    }
}
