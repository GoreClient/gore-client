package gg.gore.client.performance.p05;

import net.minecraft.client.render.vertex.BufferBuilder;

/** Bounded, strictly ordered icon commands for one owned vanilla status-bar pass. */
public final class StatusIconRun {
    private static final float UV = 1f / 256f;
    private final int[] commands;
    private final float[] depth;
    private int count;

    public StatusIconRun(int capacity) {
        if (capacity < 1 || capacity > 1024) throw new IllegalArgumentException("capacity");
        commands = new int[capacity * 6];
        depth = new float[capacity];
    }

    public boolean append(int x,int y,int u,int v,int width,int height,float z) {
        if (count == depth.length) return false;
        int i = count * 6;
        commands[i] = x; commands[i+1] = y;
        commands[i+2] = u; commands[i+3] = v;
        commands[i+4] = width; commands[i+5] = height;
        depth[count++] = z;
        return true;
    }

    public int size() { return count; }
    public void clear() { count = 0; }

    /** The caller owns the POSITION_TEX builder, GL state and original draw order. */
    public void emit(BufferBuilder b) {
        for (int n=0; n<count; n++) {
            int i=n*6;
            quad(b,commands[i],commands[i+1],commands[i+2],commands[i+3],
                    commands[i+4],commands[i+5],depth[n]);
        }
    }

    private static void quad(BufferBuilder b,int x,int y,int u,int v,int w,int h,float z) {
        // Match vanilla's integer additions before conversion, and float UV multiplication.
        b.vertex(x,y+h,z).texture(u*UV,(v+h)*UV).nextVertex();
        b.vertex(x+w,y+h,z).texture((u+w)*UV,(v+h)*UV).nextVertex();
        b.vertex(x+w,y,z).texture((u+w)*UV,v*UV).nextVertex();
        b.vertex(x,y,z).texture(u*UV,v*UV).nextVertex();
    }
}
