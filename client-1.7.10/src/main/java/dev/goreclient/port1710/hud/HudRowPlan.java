package dev.goreclient.port1710.hud;

/** One client-thread label per text widget. No font, game or layout references.
 * Widths are scratch only: remeasure each draw, including font reloads and bidi.
 */
final class HudRowPlan {
    private String previous;
    private static final int PLAIN=0, SEGMENTED=1, ARMOR_VERTICAL=2, ARMOR_ROW=3;
    private int mode;
    String[] armorCells;
    String[] lines;
    String[][] runs;
    int[] widths;

    void prepare(String label, boolean split) {
        prepare(label, split ? SEGMENTED : PLAIN);
    }

    // Cache only the armor text. Items, colors, item widths and visibility stay live.
    void prepareArmor(String label, boolean row) {
        prepare(label, row ? ARMOR_ROW : ARMOR_VERTICAL);
    }

    private void prepare(String label, int nextMode) {
        if (mode == nextMode && label.equals(previous)) return;
        String[] next = label.split("\\n", -1);
        String[][] chunks = null;
        String[] cells = null;
        if (nextMode == ARMOR_ROW || nextMode == ARMOR_VERTICAL) {
            // The original width and draw passes both dropped trailing empty cells.
            cells = label.split(nextMode == ARMOR_ROW ? "   " : "\n");
        } else {
            chunks = new String[next.length][];
            for (int i=0; i<next.length; i++) {
                chunks[i] = nextMode == SEGMENTED ? next[i].split("   ") : new String[]{next[i]};
            }
        }
        widths = new int[next.length];
        lines = next;
        runs = chunks;
        previous = label;
        armorCells = cells;
        mode = nextMode;
    }
}
