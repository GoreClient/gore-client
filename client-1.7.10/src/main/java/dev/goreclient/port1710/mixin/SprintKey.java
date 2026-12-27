package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
import dev.goreclient.port1710.studio.StudioInput;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.InputClientPlayerEntity;
import net.minecraft.client.options.KeyBinding;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(InputClientPlayerEntity.class)
abstract class SprintKey {
    @Redirect(method="mobTick()V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/options/KeyBinding;isPressed()Z"),require=2,allow=2)
    private boolean gore1710$readSprint(KeyBinding key){
        Minecraft game=Minecraft.getInstance();
        return key.isPressed() || (Mod.SPRINT.enabled && StudioInput.sprint && game.player==(Object)this
            && game.focused && game.screen==null && key==game.options.sprintKey);
    }
}
