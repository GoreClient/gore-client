package dev.goreclient.port1710.studio;

import net.minecraft.client.render.vertex.Tesselator;

public interface ParticleStyle {
    int COUNT=12;
    void gore$group(int group);
    /** The size it is drawn with. */
    float gore$size();
    void gore$renderStyled(Tesselator buffer,float delta,float rx,float ry,float rz,float ux,float uz);

    static int group(String type) {
        if(type==null)return -1;
        switch(type){
            case "crit": case "magicCrit":return 0;
            case "spell": case "instantSpell": case "mobSpell": case "mobSpellAmbient": case "witchMagic":return 1;
            case "explode": case "largeexplode": case "hugeexplosion":return 2;
            case "smoke": case "largesmoke":return 3;
            case "townaura": case "suspended": case "depthsuspend": case "dripLava": case "dripWater":return 4;
            case "flame": case "lava":return 5;
            case "portal":return 6;
            case "bubble": case "splash": case "wake":return 7;
            case "reddust":return 8;
            case "fireworksSpark":return 9;
            case "heart": case "note":return 10;
            default:return type.startsWith("iconcrack_")||type.startsWith("blockcrack_")||type.startsWith("blockdust_")?11:-1;
        }
    }
}
