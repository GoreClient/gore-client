package gg.gore.client.hud;

import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.HitResult;

/** How far away the last hit was: from your eyes to the spot on the other one the crosshair was on, as the game itself measured it. Only shows, changes nothing. */
public final class Reach {
    private static double aimed=Double.NaN,last;
    private static Entity at;
    private static long when;
    private static double shown=Double.NaN;
    private static int look=-1;
    private static String text="";

    private Reach() {}

    /** Right after the game chose what the crosshair is on. */
    public static void picked(Minecraft game,float part){
        aimed=Double.NaN;at=null;
        HitResult hit=game.crosshairTarget;
        if(hit==null||hit.entity==null||hit.facePos==null||!(game.getCamera() instanceof LivingEntity)||!HudProfiles.get().enabled(HudProfiles.Widget.REACH))return;
        LivingEntity eyes=(LivingEntity)game.getCamera();
        Vec3d from=eyes.getEyePosition(part);
        aimed=Math.sqrt(from.squaredDistanceTo(hit.facePos));at=hit.entity;
    }
    public static void attacked(Entity target){
        if(target!=at||!(target instanceof LivingEntity)||Double.isNaN(aimed))return;
        last=aimed;when=System.nanoTime();if(when==0)when=1;
    }
    static String text(long now,int decimals,boolean unit,int hide){
        double value=when==0||hide>0&&now-when>hide*1000000000L?0:last;
        int style=decimals<<1|(unit?1:0);
        if(value!=shown||style!=look){
            shown=value;look=style;
            text=String.format(Locale.ROOT,"%."+decimals+"f",value)+(unit?" blocks":"");
        }
        return text;
    }
}
