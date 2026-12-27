package gg.gore.client.mixin;

import gg.gore.client.performance.PlayerCrowd;
import net.minecraft.client.entity.living.player.RemoteClientPlayerEntity;
import net.minecraft.entity.living.ArmorStandEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin({RemoteClientPlayerEntity.class, ArmorStandEntity.class})
abstract class PlayerCrowdJobMixin implements PlayerCrowd.Holder {
    @Unique private PlayerCrowd.Job gore$job;

    @Override public PlayerCrowd.Job gore$job() {
        PlayerCrowd.Job job = gore$job;
        return job != null ? job : (gore$job = new PlayerCrowd.Job());
    }
}
