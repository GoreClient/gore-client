package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.PlayerCrowd;
import net.minecraft.client.entity.living.player.RemoteClientPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** What PlayerCrowd knows about a player. */
@Mixin(RemoteClientPlayerEntity.class)
abstract class PlayerCrowdJobMixin implements PlayerCrowd.Holder {
    @Unique private PlayerCrowd.Job gore1710$job;

    @Override public PlayerCrowd.Job gore1710$job() {
        PlayerCrowd.Job job = gore1710$job;
        return job != null ? job : (gore1710$job = new PlayerCrowd.Job());
    }
}
