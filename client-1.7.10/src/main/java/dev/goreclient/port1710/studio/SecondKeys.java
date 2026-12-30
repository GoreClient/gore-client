package dev.goreclient.port1710.studio;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Properties;
import net.minecraft.client.Minecraft;
import net.minecraft.client.options.KeyBinding;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/** A second key or mouse button for each of Minecraft's own controls. An action never has a second key without a first one. */
public final class SecondKeys {
    /** The controls that both versions have, for the launcher's list of shared settings. */
    public static final String[] SHARED = {"attack", "use", "forward", "left", "back", "right", "jump", "sneak", "sprint", "drop",
        "inventory", "chat", "playerlist", "pickItem", "command", "screenshot", "togglePerspective", "smoothCamera", "fullscreen",
        "hotbar.1", "hotbar.2", "hotbar.3", "hotbar.4", "hotbar.5", "hotbar.6", "hotbar.7", "hotbar.8", "hotbar.9"};
    private static final Map<KeyBinding, Integer> KEYS = new IdentityHashMap<>();
    /** The key that is being chosen is the second one. */
    public static boolean choosing;
    /** The mouse is on a second key box. */
    public static boolean hovered;
    private SecondKeys() {}

    private static String name(KeyBinding binding) {
        String name = binding.getName();
        return "keys.second." + (name.startsWith("key.") ? name.substring(4) : name);
    }
    static void load() { KEYS.clear(); }
    static void save(Properties values) {
        for (Map.Entry<KeyBinding, Integer> one : KEYS.entrySet()) {
            String name = name(one.getKey());
            if (one.getValue() != 0 || values.containsKey(name)) values.setProperty(name, one.getValue().toString());
        }
    }

    public static int of(KeyBinding binding) {
        Integer key = KEYS.get(binding);
        if (key == null) {
            try { key = StudioConfig.readInt(name(binding), 0, -100, 255); }
            catch (NumberFormatException damaged) { key = 0; }
            KEYS.put(binding, key);
        }
        return key;
    }
    private static void put(KeyBinding binding, int key) {
        if (of(binding) == key) return;
        KEYS.put(binding, key);
        StudioConfig.save();
    }
    public static void clear(KeyBinding binding) { put(binding, 0); }

    /** A key was chosen in Minecraft's controls. */
    public static void choose(Minecraft game, KeyBinding binding, int key) {
        int first = binding.getKeyCode(), second = of(binding);
        if (choosing && first != 0) {
            if (key != first && key <= 255) put(binding, key);
        } else {
            if (key == 0 && second != 0) key = second;          // the second one moves up
            if (key == second) clear(binding);
            game.options.setKeyCode(binding, key);
        }
        choosing = false;
    }

    public static boolean down(int key) {
        return key > 0 && key < Keyboard.KEYBOARD_SIZE && Keyboard.isCreated() && Keyboard.isKeyDown(key)
            || key < 0 && Mouse.isCreated() && key >= -100 && key + 100 < Mouse.getButtonCount() && Mouse.isButtonDown(key + 100);
    }
    public static boolean matches(KeyBinding binding, int key) {
        return key != 0 && (binding.getKeyCode() == key || of(binding) == key);
    }

    /** The first key of the action that this is the second key of, for the places where Minecraft compares keys by itself. */
    public static int first(int key) {
        Minecraft game = Minecraft.getInstance();
        if (key == 0 || key == Keyboard.KEY_ESCAPE || game.options == null || game.options.keyBindings == null) return key;
        KeyBinding found = null;
        for (KeyBinding one : game.options.keyBindings) {
            if (one.getKeyCode() == key) return key;
            if (found == null && of(one) == key) found = one;
        }
        return found == null || found.getKeyCode() == 0 ? key : found.getKeyCode();
    }
    /** The same for a mouse button inside of a container. Left and right click stay what they are there. */
    public static int firstButton(int button) {
        if (button < 2 || button > 99) return button;
        int now = first(button - 100) + 100;
        return now == 0 || now == 1 ? button : now;
    }

    /** Another action has this key as well. */
    public static boolean shared(KeyBinding binding, int key) {
        for (KeyBinding one : Minecraft.getInstance().options.keyBindings) if (one != binding && matches(one, key)) return true;
        return false;
    }

    /** How wide a key box is, so that two of them fit. */
    public static int box() {
        Minecraft game = Minecraft.getInstance();
        return game.screen != null && game.screen.width < 400 ? 58 : 75;
    }
    /** How much wider a row is than Minecraft's. */
    public static int wider() { return 2 * box() - 79; }
}
