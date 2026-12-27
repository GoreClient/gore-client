package dev.goreclient.port1710.studio;

import dev.goreclient.port1710.studio.StudioConfig.Mod;

/** Explicit client-only presets. Does not change the cape, online share or legacy on/off choices. */
public final class MotionPresets {
    private static final int[][] CAPE={{6,100,100,0,100},{10,75,60,20,80},{8,120,110,35,120}};
    private static final int[][] HAND={{100,100,40},{65,60,55},{120,120,35}};

    private MotionPresets(){}

    public static boolean cape(int preset){
        return apply(Mod.CAPE_MOTION,0,CAPE,preset);
    }
    public static boolean hand(int preset){
        return apply(Mod.ANIMATIONS,6,HAND,preset);
    }
    /** These are the values in use now. */
    public static boolean using(boolean cape,int preset){
        Mod mod=cape?Mod.CAPE_MOTION:Mod.ANIMATIONS;
        int[] values=(cape?CAPE:HAND)[preset];
        for(int i=0;i<values.length;i++)if(mod.fields[(cape?0:6)+i].value!=values[i])return false;
        return true;
    }
    private static boolean apply(Mod mod,int from,int[][] sets,int preset){
        if(preset<0||preset>=sets.length)return false;
        int[] values=sets[preset],prior=new int[values.length];
        for(int i=0;i<prior.length;i++){
            StudioConfig.Field field=mod.fields[from+i];
            if(values[i]<field.low||values[i]>field.high)return false;
            prior[i]=field.value;
        }
        for(int i=0;i<values.length;i++)mod.fields[from+i].value=values[i];
        if(StudioConfig.save())return true;
        for(int i=0;i<prior.length;i++)mod.fields[from+i].value=prior[i];
        return false;
    }
}
