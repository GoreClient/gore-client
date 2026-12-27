package dev.goreclient.port1710.studio;

/** One sample per frame, shared by the world and mouse. */
final class ZoomCamera {
    private boolean primary, secondary;
    private int configured, level, remainder, wheelStep;
    private int key, secondKey;
    private boolean toggleMode;
    private float from=1, target=1, value=1;
    private float fromWeight, weight;
    private long started, duration;

    void reset() {
        primary=secondary=false;
        from=target=value=1;
        fromWeight=weight=0;
        duration=0;
        remainder=wheelStep=0;
    }

    // Discard transient zoom state across worlds, focus changes, rebinds and disable.
    void cancel() {
        reset();
        configured=level=0;
    }

    boolean bindings(int currentKey,int alternateKey,boolean toggle) {
        if(key==currentKey && secondKey==alternateKey && toggleMode==toggle)return false;
        key=currentKey;
        secondKey=alternateKey;
        toggleMode=toggle;
        cancel();
        return true;
    }

    boolean active(){return primary || secondary;}
    boolean primaryActive(){return primary && !secondary;}
    float factor(){return value;}
    float sensitivity(boolean steady,int percent){
        if(weight==0)return 1;
        float gain=percent*.01f;
        if(steady)gain/=value;
        return 1+(gain-1)*weight;
    }

    // The game polls the wheel between samples. Check for a released hold, a queued
    // toggle-off or a newly pressed secondary key before taking this one event.
    boolean routeWheel(int delta,int step,boolean held,boolean toggleOff,boolean second) {
        if(second || (toggleMode?toggleOff:!held)){
            remainder=0;
            return false;
        }
        return wheel(delta,step);
    }

    boolean wheel(int delta,int step) {
        if(step!=wheelStep){wheelStep=step;remainder=0;}
        if(delta==0 || !primaryActive() || step<1 || step>5)return false;
        // Pylon reports multiples of 120. Native LWJGL can report partial detents.
        long total=(long)remainder+delta;
        long next=level+(total/120)*step;
        level=(int)Math.max(2L,Math.min(20L,next));
        remainder=(int)(total%120);
        if((level==20 && remainder>0)||(level==2 && remainder<0))remainder=0;
        return true;
    }

    void frame(long now,boolean held,boolean edge,boolean toggle,boolean second,
               int base,int alternate,boolean remember,int enterMs,int exitMs) {
        boolean press=toggle?primary^edge:held;
        if(configured!=base || (press&&!primary&&!remember)){
            level=base;
            configured=base;
            remainder=0;
        }
        if(!press || second)remainder=0;
        primary=press;
        secondary=second;
        float next=second?alternate:press?level:1;
        if(duration>0){
            float t=Math.min(1,Math.max(0,(float)(now-started)/duration));
            float blend=t*t*(3-2*t);
            value=from+(target-from)*blend;
            // Blend the input envelope too, not the distance to the newest wheel target.
            // A rapid retarget must not kick mouse sensitivity up or down.
            weight=fromWeight+((target>1?1:0)-fromWeight)*blend;
            if(t>=1){value=target;weight=target>1?1:0;duration=0;}
        }
        if(next!=target){
            from=value;
            fromWeight=weight;
            target=next;
            duration=(next>value?enterMs:exitMs)*1000000L;
            started=now;
            if(duration==0){value=next;weight=next>1?1:0;}
        }
    }
}
