package dev.goreclient.port1710.clips;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
import dev.goreclient.port1710.studio.WorldColor;

/** Time of day and colors of one piece, by turning the mods that already do that for one picture. */
final class Look {
    private final int[][] was = new int[2][];
    private final boolean time = Mod.TIME.enabled, color = Mod.WORLD_COLOR.enabled, blur = Mod.BLUR.enabled;

    Look(Project.Part part) {
        // The blur mod goes by the clock on the wall. A video has its own blur.
        if (Film.making()) Mod.BLUR.enabled = false;
        if (part.time >= 0) {
            was[0] = keep(Mod.TIME);
            Mod.TIME.enabled = true;
            Mod.TIME.fields[0].value = part.time / 60 % 24;
            Mod.TIME.fields[1].value = 0;
            Mod.TIME.fields[2].value = part.time % 60;
        }
        if (part.look >= 0 && part.look < WorldColor.LOOKS.length) {
            was[1] = keep(Mod.WORLD_COLOR);
            Mod.WORLD_COLOR.enabled = part.look > 0;
            WorldColor.look(part.look);
        }
    }
    private static int[] keep(Mod mod) {
        int[] v = new int[mod.fields.length];
        for (int i = 0; i < v.length; i++) v[i] = mod.fields[i].value;
        return v;
    }
    private static void give(Mod mod, int[] v) { if (v != null) for (int i = 0; i < v.length; i++) mod.fields[i].value = v[i]; }
    void back() {
        give(Mod.TIME, was[0]); give(Mod.WORLD_COLOR, was[1]);
        Mod.TIME.enabled = time; Mod.WORLD_COLOR.enabled = color; Mod.BLUR.enabled = blur;
    }
}
