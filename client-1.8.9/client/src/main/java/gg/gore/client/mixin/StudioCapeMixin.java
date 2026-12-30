package gg.gore.client.mixin;

import gg.gore.client.studio.CapeFlightPose;
import gg.gore.client.studio.GoreCosmetics;
import gg.gore.client.studio.StudioConfig;
import gg.gore.client.studio.StudioConfig.Mod;
import net.minecraft.client.render.platform.GlStateManager;
import gg.gore.client.studio.GoreCloudCosmetics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.render.entity.layer.CapeLayer;
import net.minecraft.resource.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Preserve vanilla eligibility, the selected texture and opt-in peer sharing. */
@Mixin(CapeLayer.class)
abstract class StudioCapeMixin {
    @Unique private final CapeFlightPose gore$flightPose = new CapeFlightPose();
    @Unique private float gore$flightWeight;

    @Redirect(method="render(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;FFFFFFF)V",
        at=@At(value="INVOKE",target="Lnet/minecraft/client/render/platform/GlStateManager;rotatef(FFFF)V",ordinal=0),
        require=1, allow=1)
    private void gore$pitch(float angle,float x,float y,float z,ClientPlayerEntity entity,
                            float stride,float amount,float delta,float age,float yaw,float pitch,float scale){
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
        GlStateManager.rotatef(CapeFlightPose.pitch(ordinary,motion,neutral,gore$flightWeight),x,y,z);
    }

    @Unique
    private void gore$sway(float angle,float x,float y,float z,ClientPlayerEntity entity) {
        Mod m=Mod.CAPE_MOTION;
        if (m.enabled && (m.get(5)==0 || entity==Minecraft.getInstance().player)
                && Math.abs(angle)<180f) angle*=m.get(2)/100f;
        GlStateManager.rotatef(CapeFlightPose.sway(angle,gore$flightWeight),x,y,z);
    }

    @Redirect(method="render(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;FFFFFFF)V",
        at=@At(value="INVOKE",target="Lnet/minecraft/client/render/platform/GlStateManager;rotatef(FFFF)V",ordinal=1),
        require=1, allow=1)
    private void gore$roll(float angle,float x,float y,float z,ClientPlayerEntity entity,
                            float stride,float amount,float delta,float age,float yaw,float pitch,float scale){
        gore$sway(angle,x,y,z,entity);
    }

    @Redirect(method="render(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;FFFFFFF)V",
        at=@At(value="INVOKE",target="Lnet/minecraft/client/render/platform/GlStateManager;rotatef(FFFF)V",ordinal=2),
        require=1, allow=1)
    private void gore$yaw(float angle,float x,float y,float z,ClientPlayerEntity entity,
                          float stride,float amount,float delta,float age,float yaw,float pitch,float scale){
        gore$sway(angle,x,y,z,entity);
    }

    /** A 1.7 player has no skin parts, so a server may pass their cape on as switched off. A look they share says it is on. */
    @Redirect(method = "render(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;FFFFFFF)V",
            at = @At(value = "INVOKE", target =
                "Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;isModelPartVisible(Lnet/minecraft/client/render/model/PlayerModelPart;)Z"),
            require = 1, allow = 1)
    private boolean gore$capePart(ClientPlayerEntity entity, net.minecraft.client.render.model.PlayerModelPart part) {
        Minecraft game=Minecraft.getInstance();
        return entity.isModelPartVisible(part) || entity!=game.player && entity.world==game.world
                && GoreCloudCosmetics.viewing() && GoreCloudCosmetics.cape(game,entity.getUuid())!=null;
    }

    // Resolve once, in the existing draw only. Never modify a player/profile or add a layer.
    @Unique private ClientPlayerEntity gore$capeOwner;
    @Unique private Identifier gore$capeChoice;

    @Unique private void gore$clearCape() {
        gore$capeOwner=null;
        gore$capeChoice=null;
    }

    @Redirect(method = "render(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;FFFFFFF)V",
            at = @At(value = "INVOKE", target =
                "Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;getCapeTextureLocation()Lnet/minecraft/resource/Identifier;", ordinal = 0),
            require = 1, allow = 1)
    private Identifier gore$checkCape(ClientPlayerEntity entity) {
        gore$clearCape();
        Minecraft game=Minecraft.getInstance();
        if (!GoreCloudCosmetics.viewing()) return null;
        if (Mod.CAPE_MOTION.enabled && Mod.CAPE_MOTION.get(6)==0 && entity!=game.player) return null;
        Identifier chosen=GoreCosmetics.localTexture(entity);
        if (chosen==null && entity!=game.player && entity.world==game.world)
            chosen=GoreCloudCosmetics.cape(game,entity.getUuid());
        // Like OptiFine, before the cape of the account.
        if (chosen==null) chosen=gg.gore.client.studio.OptifineCapes.of(entity.getUuid(),entity.getName());
        // Native includes a provider override when it supplies the ordinary texture getter.
        if (chosen==null) chosen=entity.getCapeTextureLocation();
        if (chosen!=null) {
            gore$capeChoice=chosen;
            gore$capeOwner=entity;
        }
        return chosen;
    }

    @Redirect(method = "render(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;FFFFFFF)V",
            at = @At(value = "INVOKE", target =
                "Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;getCapeTextureLocation()Lnet/minecraft/resource/Identifier;", ordinal = 1),
            require = 1, allow = 1)
    private Identifier gore$bindCape(ClientPlayerEntity entity) {
        try {
            if (gore$capeOwner==entity && gore$capeChoice!=null) return gore$capeChoice;
            return entity.getCapeTextureLocation();
        } finally {
            gore$clearCape();
        }
    }
}
