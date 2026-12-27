package gg.gore.client.mixin;

import gg.gore.client.studio.StudioInput;
import gg.gore.client.studio.StudioConfig.Mod;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.client.options.KeyBinding;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(LocalClientPlayerEntity.class)
abstract class StudioSprintMixin {
    @Redirect(method="mobTick",at=@At(value="INVOKE",target="Lnet/minecraft/client/options/KeyBinding;isPressed()Z"))
    private boolean gore$sprint(KeyBinding key){
        return key.isPressed() || Mod.SPRINT.enabled && StudioInput.sprint
            && net.minecraft.client.Minecraft.getInstance().screen==null;
    }
}
