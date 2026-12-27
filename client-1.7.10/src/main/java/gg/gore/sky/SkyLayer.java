package gg.gore.sky;

import java.util.BitSet;
import java.util.Locale;
import java.util.Properties;

/** A validated, immutable description, computed once on resource reload. */
final class SkyLayer {
    enum Blend { ADD, ALPHA, REPLACE, MULTIPLY, SCREEN, DODGE, BURN, SUBTRACT, OVERLAY }
    final Blend blend;
    final String source;
    final float x,y,z,speed;
    private final int weather, start, rise, plateauEnd, end, period;
    private final BitSet days;

    SkyLayer(String root, int n, Properties p) {
        // Never display a restricted layer outside its intended biome/height.
        check(!p.containsKey("biomes") && !p.containsKey("heights"));
        String dir = root + "/sky/world0/";
        String src = p.getProperty("source", "./sky"+n+".png").trim();
        if (src.startsWith("minecraft:")) src = src.substring(10);
        if (src.startsWith("./")) src = dir + src.substring(2);
        else if (src.startsWith("~/")) src = root + src.substring(1);
        else if (src.startsWith("assets/minecraft/")) src = src.substring(17);
        else if (src.indexOf('/') < 0) src = dir + src;
        check(src.length() <= 220 && src.matches("[a-zA-Z0-9_./ -]+\\.png"));
        for (String part : src.split("/",-1)) {
            check(!part.isEmpty() && !part.startsWith(".") && !part.endsWith(".") && part.trim().equals(part));
            check(!part.toLowerCase(Locale.ROOT).matches("(con|prn|aux|nul|com[1-9]|lpt[1-9])(\\..*)?"));
        }
        source = src;
        blend = Blend.valueOf(p.getProperty("blend","add").trim().toUpperCase(Locale.ROOT));
        String rotate = p.getProperty("rotate","true").trim();
        check("true".equalsIgnoreCase(rotate) || "false".equalsIgnoreCase(rotate));
        float rate = Float.parseFloat(p.getProperty("speed","1").trim());
        check(rate >= 0 && rate <= 1024);
        speed = Boolean.parseBoolean(rotate) ? rate : 0;
        String[] a = p.getProperty("axis","0 0 1").trim().split("\\s+");
        check(a.length == 3);
        double dx = Double.parseDouble(a[0]), dy = Double.parseDouble(a[1]), dz = Double.parseDouble(a[2]);
        double norm = Math.sqrt(dx*dx+dy*dy+dz*dz);
        check(norm > 1e-12 && Double.isFinite(norm));
        x = (float)(dx/norm); y = (float)(dy/norm); z = (float)(dz/norm);
        int w = 0;
        for(String term : p.getProperty("weather","clear").trim().split("\\s+")) {
            if ("clear".equals(term)) w |= 1;
            else if ("rain".equals(term)) w |= 2;
            else if ("thunder".equals(term)) w |= 4;
            else throw new IllegalArgumentException();
        }
        weather = w;
        period = Integer.parseInt(p.getProperty("daysLoop","8").trim());
        check(period >= 1 && period <= 4096);
        days = p.containsKey("days") ? new BitSet(period) : null;
        if (days != null) for(String token : p.getProperty("days").trim().split("\\s+")) {
            String[] span = token.split("-", -1);
            check(span.length <= 2);
            int lo = Integer.parseInt(span[0]), hi = Integer.parseInt(span[span.length-1]);
            check(lo >= 0 && lo <= hi && hi < period);
            days.set(lo,hi+1);
        }
        if ("false".equalsIgnoreCase(p.getProperty("fade","").trim()) ||
                !(p.containsKey("startFadeIn") || p.containsKey("endFadeIn") ||
                  p.containsKey("startFadeOut") || p.containsKey("endFadeOut"))) {
            start=0; rise=0; plateauEnd=end=24000;
        } else {
            start = time(p,"startFadeIn");
            rise = elapsed(time(p,"endFadeIn"),start);
            int stop = elapsed(time(p,"endFadeOut"),start);
            end = stop == 0 ? 24000 : stop;
            int out = p.containsKey("startFadeOut") ? elapsed(time(p,"startFadeOut"),start) : end-rise;
            plateauEnd = out == 0 && end == 24000 ? end : out;
            check(rise <= plateauEnd && plateauEnd <= end);
        }
    }

    float opacity(long day, double tick, float rain, float thunder) {
        if (days != null && !days.get((int)Math.floorMod(day - (tick < start ? 1 : 0),(long)period))) return 0;
        double t = tick-start;
        if (t < 0) t+=24000;
        if (t >= end) return 0;
        float light = t < rise ? (float)(t/rise) : t < plateauEnd ? 1f : (float)((end-t)/(end-plateauEnd));
        thunder = Math.min(thunder,rain);
        return light * (((weather&1)!=0 ? 1-rain:0) + ((weather&2)!=0 ? rain-thunder:0) + ((weather&4)!=0 ? thunder:0));
    }

    float degrees(long day, double tick, float celestial) {
        // Vanilla's eased angle wraps at noon, not at the world-day boundary (06:00).
        double turns = (day - (tick < 6000 ? 1 : 0) + (double)celestial) * speed;
        return (float)((turns-Math.floor(turns))*360.0);
    }

    static double displayedTick(float angle) {
        // Invert vanilla's solar easing only when the client's Time mod overrides the clock.
        double lo=0, hi=1;
        for(int i=0;i<20;i++) {
            double f=(lo+hi)*.5;
            if ((2*f+.5-.5*Math.cos(Math.PI*f))/3 < angle) lo=f; else hi=f;
        }
        return ((lo+hi)*12000 + 6000) % 24000;
    }

    private static int elapsed(int b,int a) {return Math.floorMod(b-a,24000);}
    private static int time(Properties p,String key) {
        String value = p.getProperty(key,"").trim();
        check(value.matches("[0-9]{1,2}:[0-9]{2}"));
        int i=value.indexOf(':'), h=Integer.parseInt(value.substring(0,i)), m=Integer.parseInt(value.substring(i+1));
        check((h<24 && m<60) || (h==24 && m==0));
        return ((h+18)%24)*1000 + m*1000/60;
    }
    private static void check(boolean ok) {if(!ok) throw new IllegalArgumentException();}
}
