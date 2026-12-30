package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.GoreCosmetics;
import dev.goreclient.port1710.studio.GoreCloudCosmetics;
import net.minecraft.client.Minecraft;
import dev.goreclient.port1710.studio.CapeFlightPose;
import dev.goreclient.port1710.studio.StudioConfig;
import dev.goreclient.port1710.studio.StudioConfig.Mod;
import org.lwjgl.opengl.GL11;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.entity.PlayerRenderer;
import net.minecraft.client.resource.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.*;

/** 1.7.10 has no separate CapeLayer. The wardrobe is a render-time override. It never sets
 * a player's cape field, changes their network profile, or affects another client. */
@Mixin(PlayerRenderer.class)
abstract class LocalWardrobe {
    @Unique private final CapeFlightPose gore$flightPose = new CapeFlightPose();
    @Unique private float gore$flightWeight;

    @Redirect(method="renderMore(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;F)V",
        at=@At(value="INVOKE",remap=false,target="Lorg/lwjgl/opengl/GL11;glRotatef(FFFF)V",ordinal=5),
        require=1, allow=1)
    private void gore$pitch(float angle,float x,float y,float z,ClientPlayerEntity entity,
                            float delta){
        Mod m=Mod.CAPE_MOTION;
        boolean local = entity == Minecraft.getInstance().player;
        gore$flightWeight = local ? gore$flightPose.weight(entity, entity.world, entity.ticks,
                delta, entity.abilities.flying) : 0f;
        float neutral = 6f, motion = angle, ordinary = angle;
        if (m.enabled && (m.get(5)==0 || local)) {
            neutral = m.get(0);
            double t=(entity.ticks+delta)*m.get(4)*.0015+entity.getUuid().hashCode()%100;
            double wind=StudioConfig.reducedMotion?0:m.get(3)*.05*(1+Math.sin(t)+.3*Math.sin(2.6*t));
            double raw=neutral+(angle-6)*m.get(1)/100f+wind;
            motion=(float)raw;
            ordinary=(float)Math.max(0,Math.min(115,raw));
        }
        GL11.glRotatef(CapeFlightPose.pitch(ordinary,motion,neutral,gore$flightWeight),x,y,z);
    }

    @Unique
    private void gore$sway(float angle,float x,float y,float z,ClientPlayerEntity entity) {
        Mod m=Mod.CAPE_MOTION;
        if (m.enabled && (m.get(5)==0 || entity==Minecraft.getInstance().player)
                && Math.abs(angle)<180f) angle*=m.get(2)/100f;
        GL11.glRotatef(CapeFlightPose.sway(angle,gore$flightWeight),x,y,z);
    }

    @Redirect(method="renderMore(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;F)V",
        at=@At(value="INVOKE",remap=false,target="Lorg/lwjgl/opengl/GL11;glRotatef(FFFF)V",ordinal=6),
        require=1, allow=1)
    private void gore$roll(float angle,float x,float y,float z,ClientPlayerEntity entity,
                            float delta){
        gore$sway(angle,x,y,z,entity);
    }

    @Redirect(method="renderMore(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;F)V",
        at=@At(value="INVOKE",remap=false,target="Lorg/lwjgl/opengl/GL11;glRotatef(FFFF)V",ordinal=7),
        require=1, allow=1)
    private void gore$yaw(float angle,float x,float y,float z,ClientPlayerEntity entity,
                          float delta){
        gore$sway(angle,x,y,z,entity);
    }

    // Resolve once, in the existing draw only. Never modify a player/profile or add a layer.
    @Unique private ClientPlayerEntity gore1710$capeOwner;
    @Unique private Identifier gore1710$capeChoice;

    @Unique private void gore1710$clearCape() {
        gore1710$capeOwner=null;
        gore1710$capeChoice=null;
    }

    @Redirect(method="renderMore(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;F)V",
        at=@At(value="INVOKE",target="Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;hasCape()Z"),
        require=1,allow=1)
    private boolean gore1710$localLayer(ClientPlayerEntity entity) {
        gore1710$clearCape();
        if (!GoreCloudCosmetics.viewing()) return false;
        if (Mod.CAPE_MOTION.enabled && Mod.CAPE_MOTION.get(6)==0 && entity!=Minecraft.getInstance().player)
            return false;
        // Keep vanilla's own gates and avoid resolving a hidden player's texture.
        if (entity.isInvisible() || entity==Minecraft.getInstance().player && entity.hidesCape()) return entity.hasCape();
        Identifier chosen=gore1710$choose(entity);
        if (chosen==null) return entity.hasCape();
        gore1710$capeOwner=entity;
        gore1710$capeChoice=chosen;
        return true;
    }
    /** Servers translate the 1.8 skin parts into this flag in their own way. A look somebody shares says their cape is on. */
    @Redirect(method="renderMore(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;F)V",
        at=@At(value="INVOKE",target="Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;hidesCape()Z"),
        require=1,allow=1)
    private boolean gore1710$hidden(ClientPlayerEntity entity) {
        return entity.hidesCape() && (entity==Minecraft.getInstance().player || gore1710$capeOwner!=entity);
    }
    @Redirect(method="renderMore(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;F)V",
        at=@At(value="INVOKE",target="Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;getCapeTextureLocation()Lnet/minecraft/client/resource/Identifier;"),
        require=1,allow=1)
    private Identifier gore1710$localTexture(ClientPlayerEntity entity) {
        try {
            if (gore1710$capeOwner==entity && gore1710$capeChoice!=null) return gore1710$capeChoice;
            return entity.getCapeTextureLocation();
        } finally {
            gore1710$clearCape();
        }
    }
    // Also clear a skipped bind if a later visibility gate cancels this draw.
    @Inject(method="renderMore(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;F)V",
        at=@At("RETURN"),require=1)
    private void gore1710$finishCape(ClientPlayerEntity entity,float delta,CallbackInfo ci) {
        gore1710$clearCape();
    }
    @Unique
    private Identifier gore1710$choose(ClientPlayerEntity entity){
        Identifier chosen=GoreCosmetics.localTexture(entity);
        if(chosen==null)chosen=GoreCloudCosmetics.cape(Minecraft.getInstance(),entity);
        return chosen==null?dev.goreclient.port1710.studio.OptifineCapes.of(entity.getUuid(),entity.getName()):chosen;
    }
}
