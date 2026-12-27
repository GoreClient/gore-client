package dev.goreclient.port1710.mixin;

import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.entity.PlayerRenderer;
import net.minecraft.client.render.model.entity.HumanoidModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** For PlayerCrowd. */
@Mixin(PlayerRenderer.class)
public interface PlayerRendererAccess {
    @Accessor("player") HumanoidModel gore1710$player();
    @Accessor("armor1") HumanoidModel gore1710$armor1();
    @Accessor("armor2") HumanoidModel gore1710$armor2();
    @Invoker("renderMore") void gore1710$renderMore(ClientPlayerEntity player, float tickDelta);
}
