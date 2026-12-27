package gg.gore.client.performance.p05.weather;

import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

/** Prewarm on the ordinary loader's startup path, never on the first wet frame. */
public final class WeatherGeometryPreflight implements PreLaunchEntrypoint {
    @Override public void onPreLaunch(){WeatherGeometryGuard.preflight();}
}
