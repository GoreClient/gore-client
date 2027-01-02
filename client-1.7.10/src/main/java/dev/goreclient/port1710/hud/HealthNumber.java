package dev.goreclient.port1710.hud;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** The health the server sent, as a number: 20 is ten full hearts. Nothing is guessed in between. Made again only when it changes. */
final class HealthNumber {
    private static int health=-1,gold=-1,look=-1;
    private static String text="";

    private HealthNumber() {}

    static String text(float level,float absorption,int decimals,boolean golden,boolean label){
        int h=Float.floatToIntBits(level),g=golden?Float.floatToIntBits(absorption):0,l=decimals<<2|(golden?2:0)|(label?1:0);
        if(h!=health||g!=gold||l!=look){
            health=h;gold=g;look=l;
            text=(label?"Health  ":"")+number(golden?level+absorption:level,decimals);
        }
        return text;
    }
    /** Alive never reads as zero, also without decimals. */
    static String number(float level,int decimals){
        if(!(level>0)||Float.isInfinite(level))return BigDecimal.ZERO.setScale(decimals).toPlainString();
        BigDecimal n=new BigDecimal(Float.toString(level)).setScale(decimals,RoundingMode.HALF_UP);
        return (n.signum()==0?BigDecimal.ONE.movePointLeft(decimals).setScale(decimals):n).toPlainString();
    }
}
