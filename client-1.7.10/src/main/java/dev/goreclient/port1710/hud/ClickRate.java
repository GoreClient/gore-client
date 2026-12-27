package dev.goreclient.port1710.hud;

import java.lang.ref.WeakReference;

/** Counts original left and right mouse presses in a rolling one-second window. */
public final class ClickRate {
    private static final int HISTORY = 128;
    private static final long SECOND = 1_000_000_000L;
    public static final ClickRate GAME = new ClickRate();
    private final long[][] events = {new long[HISTORY], new long[HISTORY]};
    private final int[] next = new int[2];
    private final int[] lengths = new int[2];
    private WeakReference<Object> world = new WeakReference<>(null);
    private int lastLeft=-1,lastRight=-1,lastFormat=-1,lastDivider=-1;
    private static final String[] DIVIDERS={" | "," / "," : ","  "};
    private String cached,lastGap;

    // Formats 0..2 are both, left, right. Add 3 for numbers only.
    String label(Object activeWorld,long now,int format,int divider,int hideSeconds) {
        return label(activeWorld,now,format,divider,hideSeconds,"");
    }

    String label(Object activeWorld,long now,int format,int divider,int hideSeconds,String custom) {
        changeWorld(activeWorld);
        String gap=custom.isEmpty()?DIVIDERS[divider]:custom;
        int side=format%3;
        if(hideSeconds>0 && !(side!=2 && recent(0,now,hideSeconds) || side!=1 && recent(1,now,hideSeconds)))return "";
        int left=side==2?0:count(activeWorld,0,now);
        int right=side==1?0:count(activeWorld,1,now);
        if(lastLeft==left && lastRight==right && lastFormat==format && lastDivider==divider && gap.equals(lastGap))return cached;
        lastLeft=left;lastRight=right;lastFormat=format;lastDivider=divider;
        lastGap=gap;
        if(side==1)cached=format<3?left+" LCPS":Integer.toString(left);
        else if(side==2)cached=format<3?right+" RCPS":Integer.toString(right);
        else cached=format<3?left+" L"+gap+right+" R CPS":left+gap+right;
        return cached;
    }

    private boolean recent(int button,long now,int seconds) {
        return lengths[button]>0 && now-events[button][(next[button]+HISTORY-1)%HISTORY]<seconds*SECOND;
    }

    public void press(Object activeWorld, int button, long now) {
        if (button != 0 && button != 1) return;
        changeWorld(activeWorld);
        events[button][next[button]] = now;
        next[button] = (next[button] + 1) % HISTORY;
        if (lengths[button] < HISTORY) lengths[button]++;
    }

    int count(Object activeWorld, int button, long now) {
        changeWorld(activeWorld);
        int count = 0;
        for (int index = 0; index < lengths[button]; index++) {
            int position = (next[button] + HISTORY - 1 - index) % HISTORY;
            if (now - events[button][position] >= SECOND) break;
            count++;
        }
        return count;
    }

    private void changeWorld(Object activeWorld) {
        if (world.get() == activeWorld) return;
        world = new WeakReference<>(activeWorld);
        lengths[0] = lengths[1] = 0;
        next[0] = next[1] = 0;
    }
}
