package dev.goreclient.port1710.studio;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.sound.instance.SimpleSoundInstance;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.mob.monster.Monster;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.client.resource.Identifier;

/**
 * A sound when a hit lands on your sword block, so it did only half. The idea is from Fireball Fight Utils by FlxmeMC (MIT), the way
 * of telling is our own: the server says you were hurt, and your sword was up when it looked, which is one trip there and back ago.
 */
public final class BlockhitSound {
    public static final String[] NAMES={"Pling","Ding","Click","Anvil","Arrow hit"};
    private static final Identifier[] SOUNDS={new Identifier("note.pling"),new Identifier("random.orb"),new Identifier("random.click"),
        new Identifier("random.anvil_land"),new Identifier("random.successful_hit")};
    private static final int KEPT=64,REST=4;
    private static long raised;      // one bit for each of the last ticks, the newest lowest
    private static int rest,played;
    private static Object where;

    private BlockhitSound() {}

    public static void tick(Minecraft game){
        PlayerEntity player=game.player;
        if(!Mod.BLOCKHIT_SOUND.enabled||player==null||player.world!=where){raised=0;rest=0;where=player==null?null:player.world;if(player==null)return;}
        raised=raised<<1|(player.isSwordBlocking()?1:0);
        if(rest>0)rest--;
    }
    /** The server: somebody was hurt. */
    public static void hurt(Minecraft game,Entity who){
        if(!Mod.BLOCKHIT_SOUND.enabled||who==null||who!=game.player||rest>0)return;
        boolean now=game.player.isSwordBlocking();
        if(!wasRaised(raised,now,delay(game))||!struck(game.player))return;
        rest=REST;played++;
        play(game);
    }
    /** A tick early or late still counts: the trip is never the same twice. */
    static boolean wasRaised(long raised,boolean now,int ago){
        if(now&&ago<=1)return true;
        int from=Math.max(0,Math.min(KEPT-3,ago-1));
        return (raised>>>from&7)!=0;
    }
    private static int delay(Minecraft game){ return game.isIntegratedServerRunning()?0:Math.min(KEPT,Saturation.delay(game,game.player)-1); }

    /** Falls, fire and poison hurt too, and a sword does not stop those. */
    private static boolean struck(PlayerEntity player){
        for(Object o:player.world.entities){
            Entity e=(Entity)o;
            if(e==player)continue;
            double far=e.squaredDistanceTo(player);
            if(e instanceof PlayerEntity){if(far<49&&(((PlayerEntity)e).armSwinging||((PlayerEntity)e).attackAnimationProgress>0))return true;}
            else if(e instanceof LivingEntity){if(far<9&&e instanceof Monster)return true;}
            else if((e instanceof ArrowEntity||e instanceof ProjectileEntity)&&far<16)return true;
        }
        return false;
    }
    public static void play(Minecraft game){
        PlayerEntity p=game.player;
        game.getSoundManager().play(new SimpleSoundInstance(SOUNDS[Mod.BLOCKHIT_SOUND.get(0)],Mod.BLOCKHIT_SOUND.get(1)/100F,
            Mod.BLOCKHIT_SOUND.get(2)/100F,(float)p.x,(float)p.y,(float)p.z));
    }
}
