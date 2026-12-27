package dev.goreclient.port1710.studio;

public final class VisualMath {
    private VisualMath() {}
    public static int wheel(int delta,int slot,boolean reverse,boolean stop) {
        if (reverse) delta=delta==Integer.MIN_VALUE?Integer.MAX_VALUE:-delta;
        return stop && (delta>0&&slot==0 || delta<0&&slot==8) ? 0:delta;
    }
    public static float nightVision(float vanilla,int percent,boolean steady) {
        return (steady?1f:vanilla)*percent/100f;
    }
}
