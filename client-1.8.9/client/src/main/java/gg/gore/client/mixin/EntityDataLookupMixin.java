package gg.gore.client.mixin;

import java.util.Map;
import java.util.concurrent.locks.ReadWriteLock;
import net.minecraft.entity.data.SyncedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/**
 * Health, flags, names and the like are read many times per entity per frame, each through a lock and a hash map.
 * Entries are added once and never replaced or removed, so the found one can be kept by its number (0 to 31).
 */
@Mixin(SyncedData.class)
abstract class EntityDataLookupMixin {
    @Shadow private ReadWriteLock lock;
    @Unique private final SyncedData.Entry[] gore$byNumber = new SyncedData.Entry[32];

    @Shadow @org.spongepowered.asm.mixin.Final private Map entries;

    /** @author Gore @reason See above. */
    @Overwrite
    private SyncedData.Entry getEntry(int id) {
        boolean known = id >= 0 && id < 32;
        SyncedData.Entry entry = known ? gore$byNumber[id] : null;
        if (entry != null) return entry;
        lock.readLock().lock();
        try {
            entry = (SyncedData.Entry) entries.get(id);
        } finally {
            lock.readLock().unlock();
        }
        if (known) gore$byNumber[id] = entry;
        return entry;
    }
}
