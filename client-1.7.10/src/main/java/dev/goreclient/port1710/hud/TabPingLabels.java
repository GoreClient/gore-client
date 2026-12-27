package dev.goreclient.port1710.hud;

/**
 * Decimal ping text for the optional numeric Tab display, called on the GUI
 * owner thread. No player, server or font references, or cached measurements.
 */
public final class TabPingLabels {
    private static final String[] COMMON = new String[256];

    private TabPingLabels() {}

    public static String get(int latency) {
        if (latency < 0) return "-";
        if (latency >= COMMON.length) return Integer.toString(latency);
        String label = COMMON[latency];
        if (label == null) {
            label = Integer.toString(latency);
            COMMON[latency] = label;
        }
        return label;
    }
}
