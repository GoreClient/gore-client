package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
import dev.goreclient.port1710.studio.StudioHitboxes;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.entity.Entity;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderDispatcher.class)
abstract class HitboxPass {
    // GETSTATIC here, not the instance flag used by the 1.8.9 dispatcher.
    @Redirect(method="render(Lnet/minecraft/entity/Entity;DDDFFZ)Z",at=@At(value="FIELD",opcode=Opcodes.GETSTATIC,
        target="Lnet/minecraft/client/render/entity/EntityRenderDispatcher;renderHitboxes:Z"),require=1,allow=1)
    private boolean gore1710$show(){
        return Mod.HITBOX.enabled || EntityRenderDispatcher.renderHitboxes;
    }

    @Inject(method="renderHitbox(Lnet/minecraft/entity/Entity;DDDFF)V",at=@At("HEAD"),cancellable=true)
    private void gore1710$style(Entity entity,double x,double y,double z,float yaw,float delta,CallbackInfo ci){
        if(!Mod.HITBOX.enabled)return;
        ci.cancel();
        StudioHitboxes.draw(entity,x,y,z,delta);
    }
}
