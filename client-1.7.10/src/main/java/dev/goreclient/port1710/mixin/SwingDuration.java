package dev.goreclient.port1710.mixin;

import net.minecraft.entity.living.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LivingEntity.class)
public interface SwingDuration {
    @Invoker("getArmSwingDuration") int gore$armSwingDuration();
}
