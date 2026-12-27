package dev.goreclient.port1710.studio;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
import net.minecraft.entity.living.LivingEntity;

/** Eases only the drawn camera back up after sneaking. The player's real height is never touched. */
public final class SneakEase {
    private static Object camera;
    private static float shown,before,now;
    private SneakEase(){}

    public static void tick(LivingEntity view){
        if(view==null||view!=camera){camera=view;shown=before=now=0;return;}
        before=now;
        float real=view.eyeHeightSneakOffset;
        shown=next(shown,real,Mod.ANIMATIONS.enabled?Mod.ANIMATIONS.get(8)*.01f:.4f);
        now=shown-real;
    }
    /** How far the eyes are drawn lowered. Sneaking holds 0.2; the game itself keeps 40% of it each tick after. */
    static float next(float shown,float real,float keep){
        if(real>=.2f||Math.abs(keep-.4f)<.001f)return real;
        float left=shown*keep;
        return left<.0005f?0:left;
    }
    /** Extra distance on top of what the game lowers, negative when the camera returns faster. */
    public static float extra(LivingEntity view,float delta){return view==camera?before+(now-before)*delta:0;}
}
