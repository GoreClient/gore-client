package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
import dev.goreclient.port1710.studio.StudioInput;
import org.spongepowered.asm.mixin.Unique;
import net.minecraft.world.World;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.world.dimension.Dimension;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(World.class)
abstract class SkyTime {
    @Unique private long gore$cycleStart=Long.MIN_VALUE;
    @Unique private int gore$lastRate;
    @Unique private double gore$cycleOffset;
    @Unique private long gore$lastSecond=Long.MIN_VALUE;
    @Unique private double gore$localSky;

    @Inject(method="getMoonPhase()I",at=@At("HEAD"),cancellable=true,require=1,allow=1)
    private void gore$phase(CallbackInfoReturnable<Integer> result){
        if((Object)this instanceof ClientWorld&&Mod.TIME.enabled&&Mod.TIME.get(4)>0)
            result.setReturnValue(Mod.TIME.get(4)-1);
    }
    @Inject(method="getRain(F)F",at=@At("HEAD"),cancellable=true,require=1,allow=1)
    private void gore$precipitation(float delta,CallbackInfoReturnable<Float> ci){
        if((Object)this instanceof ClientWorld && Mod.WEATHER.enabled)
            ci.setReturnValue(Mod.WEATHER.get(0)/100f);
    }
    @Inject(method="getThunder(F)F",at=@At("HEAD"),cancellable=true,require=1,allow=1)
    private void gore$storm(float delta,CallbackInfoReturnable<Float> ci){
        if((Object)this instanceof ClientWorld && Mod.WEATHER.enabled)
            ci.setReturnValue(Mod.WEATHER.get(0)*Mod.WEATHER.get(1)/10000f);
    }
    @Redirect(method="getTimeOfDay(F)F",at=@At(value="INVOKE",
        target="Lnet/minecraft/world/dimension/Dimension;getTimeOfDay(JF)F"),require=1,allow=1)
    private float gore1710$time(Dimension dimension,long time,float delta){
        if(!((Object)this instanceof ClientWorld)||!Mod.TIME.enabled){
            gore$cycleStart=Long.MIN_VALUE;
            return dimension.getTimeOfDay(time,delta);
        }
        int mode=Mod.TIME.get(1);
        double sky=(Mod.TIME.get(0)+18)*1000+Mod.TIME.get(2)*1000.0/60;
        if(mode==1){
            long tick=((World)(Object)this).getTime();
            int rate=Mod.TIME.get(3);
            if(gore$cycleStart==Long.MIN_VALUE||tick<gore$cycleStart){
                gore$cycleStart=tick;gore$cycleOffset=0;
            }else if(rate!=gore$lastRate){
                gore$cycleOffset=(gore$cycleOffset+(tick-gore$cycleStart)*gore$lastRate*.01)%24000;
                gore$cycleStart=tick;
            }
            gore$lastRate=rate;
            sky+=gore$cycleOffset+(tick-gore$cycleStart+(double)delta)*rate*.01;
        }else{
            gore$cycleStart=Long.MIN_VALUE;
            if(mode==2){
                long second=System.currentTimeMillis()/1000;
                if(second!=gore$lastSecond){
                    gore$lastSecond=second;
                    gore$localSky=java.time.LocalTime.now().toSecondOfDay()/3.6+18000;
                }
                sky=gore$localSky;
            }
        }
        sky=(sky+StudioInput.skyOffset()*1000)%24000;
        return dimension.getTimeOfDay((long)sky,(float)(sky-(long)sky));
    }
}
