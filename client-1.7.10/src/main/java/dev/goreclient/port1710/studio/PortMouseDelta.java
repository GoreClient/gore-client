package dev.goreclient.port1710.studio;

/** One source per camera frame. Vanilla deltas are still drained, never added. */
final class PortMouseDelta {
    static final long STALE_NS=250_000_000L;
    private boolean warm;
    private int missed;
    private long since, last, lastMiss;
    int x,y;
    void reset(){warm=false;missed=0;since=0;last=0;x=y=0;}
    boolean sample(long now,int vanillaX,int vanillaY,long rawX,long rawY){
        x=vanillaX;y=vanillaY;
        if(!warm||now-last>STALE_NS||now<last){
            // Never replay movement accumulated in menus, across a world switch,
            // during driver detection, or while Minecraft did not have focus.
            if(!warm){x=0;y=0;} // Slow frames still get current vanilla input.
            warm=true;missed=0;last=now;return true;
        }
        last=now;
        if(rawX>65535||rawX< -65535||rawY>65535||rawY< -65535)return false;
        if(rawX!=0||rawY!=0){missed=0;}
        else if(vanillaX!=0||vanillaY!=0){
            if(missed==0||now-lastMiss>STALE_NS){since=now;missed=0;}
            lastMiss=now;
            missed++;
            if((missed>=4 && now-since>=120_000_000L)||now-since>=STALE_NS)return false;
        }
        x=(int)rawX;y=-(int)rawY; // Windows +Y is down. LWJGL +Y is up.
        return true;
    }
}
