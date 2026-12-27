package dev.goreclient.port1710.hud;

/** Geometry and telemetry rules shared by the live HUD and its verifier. */
final class HudWidgetMath {
    static final int KEY_WIDTH = 74, KEY_HEIGHT = 58;
    static final int COMPASS_WIDTH = 138, COMPASS_HEIGHT = 27;
    private static final String[] COMPASS_POINTS = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};

    private HudWidgetMath() {}

    private static String two(int n) { return n < 10 ? "0" + n : Integer.toString(n); }

    static String clock(int hour,int minute,int second,int format) {
        boolean twelve=(format&1)!=0;
        String h=twelve?Integer.toString((hour+11)%12+1):two(hour);
        return h+":"+two(minute)+((format&2)!=0?":"+two(second):"")+(twelve?(hour<12?" AM":" PM"):"");
    }

    static String elapsed(long seconds,boolean showSeconds) {
        return seconds/3600+":"+two((int)(seconds/60%60))+(showSeconds?":"+two((int)(seconds%60)):"");
    }

    static int remaining(int max, int damage) {
        if (max <= 0) return 0;
        return max - Math.max(0, Math.min(max, damage));
    }

    static int percent(int max, int left) {
        if (max <= 0) return 0;
        return (int) ((100L * Math.max(0, Math.min(max, left)) + max / 2) / max);
    }

    static int horizontalSpeedTenths(double dx, double dz) {
        // One tick is 1/20 s. Suppress discontinuities too large for ordinary movement.
        double distance = Math.hypot(dx, dz);
        return Double.isFinite(distance) && distance <= 8 ? (int) Math.round(distance * 200) : 0;
    }

    static double heading(float previous, float current, float delta) {
        if (!Float.isFinite(current)) return 0;
        if (!Float.isFinite(previous)) return wrap(current);
        double t = Float.isFinite(delta) ? Math.max(0, Math.min(1, delta)) : 1;
        double start = wrap(previous);
        double turn = wrap(wrap(current) - start + 180) - 180;
        return wrap(start + turn * t);
    }

    private static double wrap(double angle) {
        double turn = angle % 360;
        return turn < 0 ? turn + 360 : turn;
    }

    static int compassTick(double heading) {
        return (int) Math.floor(heading / 15) * 15;
    }

    static int compassX(double heading, int tick) {
        return COMPASS_WIDTH / 2 + (int) Math.round((tick - heading) * 1.22);
    }

    static String direction(int tick) {
        return tick % 45 == 0 ? COMPASS_POINTS[Math.floorMod(tick / 45, 8)] : "";
    }
}
