package dev.goreclient.port1710.studio;

/** 0..5 remain the original swatches. Custom colors use signed, opaque ARGB.
 * Keeping these domains disjoint permits every RGB value, including #000000. */
public final class StudioColors {
    private StudioColors() {}

    public static boolean valid(int code) {
        return (code >>> 24) == 255 || code >= 0 && code < StudioConfig.COLORS.length;
    }

    public static int argb(int code) {
        if ((code >>> 24) == 255) return code;
        return StudioConfig.COLORS[code >= 0 && code < StudioConfig.COLORS.length ? code : 0];
    }

    /** Preserve chat fade, spectator tint, and the native text renderer's
     * in-line formatting. White is the identity for every original color. */
    public static int tintText(int base, int code) {
        int rgb=argb(code);
        if(rgb==-1)return base;
        int r=(base>>16&255)*(rgb>>16&255)/255;
        int g=(base>>8&255)*(rgb>>8&255)/255;
        int b=(base&255)*(rgb&255)/255;
        return (base&0xff000000)|(r<<16)|(g<<8)|b;
    }

    public static int code(int rgb) {
        int opaque = 0xff000000 | rgb;
        for (int i=0; i<StudioConfig.COLORS.length; i++)
            if (StudioConfig.COLORS[i] == opaque) return i;
        return opaque;
    }

    public static String hex(int color) {
        return Integer.toHexString(argb(color)).substring(2).toUpperCase(java.util.Locale.ROOT);
    }
}
