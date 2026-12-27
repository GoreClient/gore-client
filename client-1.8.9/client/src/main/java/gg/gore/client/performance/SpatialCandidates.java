package gg.gore.client.performance;

/** Pure flat candidate filter; never called by live entity rendering. */
public final class SpatialCandidates {
    private SpatialCandidates() {}
    public static boolean visible(float[][] planes, double x0,double y0,double z0,double x1,double y1,double z1) {
        if (!(bounded(x0) && bounded(y0) && bounded(z0) && bounded(x1)
                && bounded(y1) && bounded(z1) && x0 <= x1 && y0 <= y1 && z0 <= z1)) return true;
        for (float[] p : planes) {
            if (!(Float.isFinite(p[0]) && Float.isFinite(p[1]) && Float.isFinite(p[2]) && Float.isFinite(p[3]))) continue;
            double x=p[0]<0?x0:x1, y=p[1]<0?y0:y1, z=p[2]<0?z0:z1;
            double d=p[0]*x+p[1]*y+p[2]*z+p[3];
            // Vanilla considers exact plane contact outside. NaN/overflow conservatively retained.
            if (Double.isFinite(d) && d <= 0) return false;
        }
        return true;
    }

    // More than enough for Minecraft coordinates; avoids overflow even with maximum finite float plane coefficients.
    private static boolean bounded(double n) { return Double.isFinite(n) && Math.abs(n) <= 1e100; }

    public static int filter(float[][] planes, double[] flat, int count, int[] indices) {
        if (count<0 || count>flat.length/6 || count>indices.length) throw new IllegalArgumentException("bounds");
        int out=0;
        for(int i=0;i<count;i++) {
            int p=i*6;
            if(visible(planes,flat[p],flat[p+1],flat[p+2],flat[p+3],flat[p+4],flat[p+5])) indices[out++]=i;
        }
        return out;
    }
}
