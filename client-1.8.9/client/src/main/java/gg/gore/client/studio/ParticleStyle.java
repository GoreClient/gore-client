package gg.gore.client.studio;

import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.entity.Entity;
import net.minecraft.entity.particle.ParticleType;

/** Bucket indices are persisted. The first five retain their original settings. */
public interface ParticleStyle {
    int COUNT=12;
    void gore$group(int group);
    /** The size it is drawn with. */
    float gore$size();
    void gore$renderStyled(BufferBuilder buffer,Entity camera,float delta,float rx,float ry,float rz,float ux,float uz);

    static int group(ParticleType type){
        if(type==null)return -1;
        if(type==ParticleType.CRIT||type==ParticleType.CRIT_MAGIC)return 0;
        if(type==ParticleType.SPELL||type==ParticleType.SPELL_INSTANT||type==ParticleType.SPELL_MOB
            ||type==ParticleType.SPELL_MOB_AMBIENT||type==ParticleType.SPELL_WITCH)return 1;
        if(type==ParticleType.EXPLOSION_NORMAL||type==ParticleType.EXPLOSION_LARGE||type==ParticleType.EXPLOSION_HUGE)return 2;
        if(type==ParticleType.SMOKE_NORMAL||type==ParticleType.SMOKE_LARGE)return 3;
        if(type==ParticleType.TOWN_AURA||type==ParticleType.SUSPENDED||type==ParticleType.SUSPENDED_DEPTH
            ||type==ParticleType.DRIP_LAVA||type==ParticleType.DRIP_WATER)return 4;
        if(type==ParticleType.FLAME||type==ParticleType.LAVA)return 5;
        if(type==ParticleType.PORTAL)return 6;
        if(type==ParticleType.WATER_SPLASH||type==ParticleType.WATER_BUBBLE||type==ParticleType.WATER_DROP
            ||type==ParticleType.WATER_WAKE)return 7;
        if(type==ParticleType.REDSTONE)return 8;
        if(type==ParticleType.FIREWORKS_SPARK)return 9;
        if(type==ParticleType.HEART||type==ParticleType.NOTE)return 10;
        if(type==ParticleType.BLOCK_CRACK||type==ParticleType.BLOCK_DUST||type==ParticleType.ITEM_CRACK)return 11;
        return -1;
    }
}
