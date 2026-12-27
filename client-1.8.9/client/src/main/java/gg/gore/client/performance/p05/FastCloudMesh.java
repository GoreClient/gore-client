package gg.gore.client.performance.p05;

/** Retains the fast-cloud grid; only height, UV phase and color vary. */
public final strictfp class FastCloudMesh {
    public static final int VERTICES = 1024, WORDS = VERTICES * 6;
    private static final int[] AXIS = new int[17];
    private static final float[] UV = new float[17];
    static {
        for (int i = 0; i < AXIS.length; i++) {
            AXIS[i] = i * 32 - 256;
            UV[i] = AXIS[i] * (1f / 2048f);
        }
    }
    private final int[] data = new int[WORDS];
    private final int[] x = new int[17], z = new int[17], u = new int[17], v = new int[17];

    public int[] pack(float height, float scrollU, float scrollV, float r, float g, float b,
                      double ox, double oy, double oz) {
        int y = Float.floatToRawIntBits((float) ((double) height + oy));
        int color = ((int)(r*255f)&255) | (((int)(g*255f)&255)<<8)
                | (((int)(b*255f)&255)<<16) | (((int)(.8f*255f)&255)<<24);
        for (int i = 0; i < 17; i++) {
            x[i] = Float.floatToRawIntBits((float) (AXIS[i] + ox));
            z[i] = Float.floatToRawIntBits((float) (AXIS[i] + oz));
            u[i] = Float.floatToRawIntBits(UV[i] + scrollU);
            v[i] = Float.floatToRawIntBits(UV[i] + scrollV);
        }
        int at = 0;
        for (int i = 0; i < 16; i++) {
            int x0=x[i],x1=x[i+1],u0=u[i],u1=u[i+1];
            for (int j = 0; j < 16; j++) {
                int z0=z[j],z1=z[j+1],v0=v[j],v1=v[j+1];
                put(at, x0,y,z1,u0,v1,color);
                put(at+6, x1,y,z1,u1,v1,color);
                put(at+12,x1,y,z0,u1,v0,color);
                put(at+18,x0,y,z0,u0,v0,color);
                at += 24;
            }
        }
        return data;
    }
    private void put(int i,int x,int y,int z,int u,int v,int color) {
        data[i]=x;data[i+1]=y;data[i+2]=z;data[i+3]=u;data[i+4]=v;data[i+5]=color;
    }
}
