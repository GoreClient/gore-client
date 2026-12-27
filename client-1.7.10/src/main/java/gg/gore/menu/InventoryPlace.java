package gg.gore.menu;

/** Where the inventory goes while a potion effect is on. All numbers are GUI pixels. */
public final class InventoryPlace {
    /** The effect list is 120 wide. It may cover this much of the inventory's edge, which stops before the first slot. */
    static final int LIST = 120, EDGE = 8;
    private InventoryPlace() {}
    /** The middle. On a very narrow window as close to it as the list allows, never further right than the game's own place. */
    public static int left(int width, int inventory, int games) {
        return Math.min(games, Math.max((width - inventory) / 2, LIST - EDGE));
    }
    /** How far left of the inventory the list starts. The game says 124; less when that would be off the screen. */
    public static int gap(int games, int left) { return Math.max(0, Math.min(games, left)); }
}
