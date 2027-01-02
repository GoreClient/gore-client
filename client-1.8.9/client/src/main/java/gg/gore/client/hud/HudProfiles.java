package gg.gore.client.hud;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Properties;

/** Profile changes and disk access run on the client thread, outside HUD rendering. */
public final class HudProfiles {
    public enum Widget {
        FPS("FPS"), COORDINATES("Coordinates"), DIRECTION("Direction"), HEAP("JVM memory"),
        PING("Ping"), CPS("Clicks per second"), SATURATION("Saturation"),
        EFFECTS("Potion effects"), POTIONS("Potion counter"), SPRINT("Sprint indicator"),
        ARMOR("Armor Status"), SPEED("Speed"), KEYSTROKES("Keystrokes", true), COMPASS("Compass", true),
        BIOME("Biome"), ENTITIES("Entity count"), CLOCK("Local clock"), GAME_CLOCK("World clock"),
        SESSION("Play time"), SERVER("Server name"), RESOURCE_PACK("Resource pack"),
        HELD_COUNT("Held item count"), FREE_SLOTS("Inventory space"), DAY("World day"), CHUNK("Chunk position"), CUSTOM_TEXT("Custom text"), PARTY("Party members"),
        MEDIA("Media player", true), HEALTH("Health"),
        CUSTOM_TEXT_2("Custom text 2"), CUSTOM_TEXT_3("Custom text 3"), CUSTOM_TEXT_4("Custom text 4"), CUSTOM_TEXT_5("Custom text 5"), CUSTOM_TEXT_6("Custom text 6"), CUSTOM_TEXT_7("Custom text 7"), CUSTOM_TEXT_8("Custom text 8"), REACH("Reach");
        // Append only: layout keys in StudioConfig use the original ordinals.

        public final String label;
        final boolean live;

        /** One of the player's own texts. */
        public boolean ownText() { return this == CUSTOM_TEXT || ordinal() >= CUSTOM_TEXT_2.ordinal() && ordinal() <= CUSTOM_TEXT_8.ordinal(); }

        /** The next own text is offered once the one before it is on. */
        public boolean offered() {
            if (this == CUSTOM_TEXT || !ownText() || INSTANCE.enabled(this)) return true;
            return INSTANCE.enabled(this == CUSTOM_TEXT_2 ? CUSTOM_TEXT : values()[ordinal() - 1]);
        }

        Widget(String label) {
            this(label, false);
        }

        Widget(String label, boolean live) {
            this.label = label;
            this.live = live;
        }
    }

    public enum Profile {
        // Keep the first three disk keys and layout indexes for upgrades.
        STANDARD("Default"), PVP("Layout 2"), DIAGNOSTICS("Layout 3"),
        FOUR("Layout 4"), FIVE("Layout 5"), SIX("Layout 6");

        public final String label;

        Profile(String label) {
            this.label = label;
        }
    }

    private static final Widget[] EMPTY = new Widget[0];
    private static final HudProfiles INSTANCE = new HudProfiles(Paths.get("config", "gore-hud.properties"));
    private final Path file;
    private final gg.gore.client.studio.KeptSettings kept;
    private final EnumMap<Profile, EnumSet<Widget>> saved = new EnumMap<>(Profile.class);
    private final EnumMap<Profile, String> names = new EnumMap<>(Profile.class);
    private Profile current = Profile.STANDARD;
    private Widget[] active = EMPTY, text = EMPTY, live = EMPTY;
    private boolean countClicks;

    HudProfiles(Path file) {
        this.file = file.toAbsolutePath();
        this.kept = new gg.gore.client.studio.KeptSettings(file);
        for(Profile p : Profile.values()) saved.put(p, EnumSet.noneOf(Widget.class));
        names.put(Profile.STANDARD, Profile.STANDARD.label);
    }

    public static HudProfiles get() {
        return INSTANCE;
    }

    public static void load() {
        try {
            INSTANCE.kept.read(INSTANCE::read);
        } catch (IOException | IllegalArgumentException error) {
            System.err.println("Gore: could not read HUD profiles: " + error.getMessage());
        }
    }

    void read() throws IOException {
        if (!Files.exists(file)) return;
        Properties properties = new Properties();
        try (InputStream stream = Files.newInputStream(file)) {
            // Reject pathological local inputs before Properties allocates for them.
            byte[] bytes = new byte[8193];
            int count = 0;
            int read;
            while (count < bytes.length && (read = stream.read(bytes, count, bytes.length - count)) > 0) {
                count += read;
            }
            if (count == bytes.length) throw new IOException("HUD profile exceeds 8 KiB");
            properties.load(new java.io.ByteArrayInputStream(bytes, 0, count));
        }
        if (!"1".equals(properties.getProperty("format"))) {
            throw new IOException("unsupported HUD profile version");
        }
        Profile selected = Profile.valueOf(properties.getProperty("active", Profile.STANDARD.name()));
        for (Profile profile : Profile.values()) {
            boolean legacy = !properties.containsKey("name.STANDARD") && profile.ordinal() < 3;
            String name = properties.getProperty("name." + profile.name(), "").trim();
            if (!name.isEmpty() && name.length() <= 20) names.put(profile, name);
            else if (legacy || profile == selected) names.put(profile, profile.label);
            if (legacy && profile == Profile.PVP) saved.get(profile).addAll(EnumSet.of(Widget.FPS, Widget.DIRECTION));
            if (legacy && profile == Profile.DIAGNOSTICS) saved.get(profile).addAll(EnumSet.range(Widget.FPS, Widget.CPS));
            EnumSet<Widget> widgets = saved.get(profile);
            for (Widget widget : Widget.values()) {
                String value = properties.getProperty(key(profile, widget));
                if ("true".equals(value)) widgets.add(widget);
                if ("false".equals(value)) widgets.remove(widget);
            }
        }
        activate(selected);
    }

    public Profile current() {
        return current;
    }

    public String name(Profile profile) { return names.getOrDefault(profile, profile.label); }
    public boolean exists(Profile profile) { return names.containsKey(profile); }
    public Profile available() {
        for (Profile p : Profile.values()) if (!exists(p)) return p;
        return null;
    }
    public String checkedName(Profile profile, String input) throws IOException {
        String value = input.trim();
        if (value.isEmpty() || value.length() > 20 || value.indexOf('§') >= 0
                || value.chars().anyMatch(Character::isISOControl))
            throw new IOException("Enter a profile name of 1 to 20 characters");
        for (Profile p : names.keySet()) if (p != profile && value.equalsIgnoreCase(name(p)))
            throw new IOException("That profile name is already in use");
        return value;
    }

    public void saveName(Profile profile,String input) throws IOException {
        String value=checkedName(profile,input);
        boolean creating = !exists(profile);
        String previous = names.put(profile, value);
        try { write(creating ? profile : current); }
        catch (IOException e) {
            if (creating) names.remove(profile); else names.put(profile, previous);
            throw e;
        }
        if (creating) activate(profile);
    }

    public void create(Profile slot,String name,EnumSet<Widget> enabled) throws IOException {
        if(slot==null||exists(slot))throw new IOException("Choose an empty profile slot");
        EnumSet<Widget> prior=saved.put(slot,enabled.clone());
        try { saveName(slot,name); }
        catch(IOException failure){saved.put(slot,prior);throw failure;}
    }

    public void delete(Profile profile) throws IOException {
        if(profile==Profile.STANDARD||!exists(profile))throw new IOException("Cannot remove this profile");
        Profile selected=current==profile?Profile.STANDARD:current;
        String name=names.remove(profile);
        EnumSet<Widget> prior=saved.put(profile,EnumSet.noneOf(Widget.class));
        try {write(selected);}
        catch(IOException failure){names.put(profile,name);saved.put(profile,prior);throw failure;}
        activate(selected);
    }

    public boolean enabled(Widget widget) {
        return saved.get(current).contains(widget);
    }

    /** What a profile shows, also one that is not in use. */
    public EnumSet<Widget> widgets(Profile profile) { return saved.get(profile).clone(); }

    // The overlay reuses the array until a setting changes.
    Widget[] active() {
        return active;
    }

    Widget[] text() { return text; }
    Widget[] live() { return live; }

    public boolean countsClicks() {
        return countClicks;
    }

    public void select(Profile profile) throws IOException {
        if (profile == current) return;
        if (!exists(profile)) { saveName(profile,profile.label); return; }
        write(profile);
        activate(profile);
    }

    public void toggle(Widget widget) throws IOException {
        EnumSet<Widget> widgets = saved.get(current);
        boolean enabled = !widgets.remove(widget);
        if (enabled) widgets.add(widget);
        try {
            write(current);
        } catch (IOException error) {
            if (enabled) widgets.remove(widget);
            else widgets.add(widget);
            throw error;
        }
        activate(current);
    }

    private void activate(Profile profile) {
        current = profile;
        EnumSet<Widget> enabled = saved.get(profile);
        active = enabled.toArray(EMPTY);
        EnumSet<Widget> animated = EnumSet.noneOf(Widget.class);
        for (Widget widget : active) if (widget.live) animated.add(widget);
        live = animated.toArray(EMPTY);
        if (live.length == 0) text = active;
        else {
            EnumSet<Widget> sampled = enabled.clone();
            sampled.removeAll(animated);
            text = sampled.toArray(EMPTY);
        }
        countClicks = enabled.contains(Widget.CPS) || enabled.contains(Widget.KEYSTROKES);
    }

    private static String key(Profile profile, Widget widget) {
        return profile.name() + "." + widget.name();
    }

    private void write(Profile profile) throws IOException {
        Properties properties = new Properties();
        properties.setProperty("format", "1");
        properties.setProperty("active", profile.name());
        for (Profile preset : Profile.values()) {
            if (exists(preset)) properties.setProperty("name." + preset.name(),name(preset));
            for (Widget widget : Widget.values()) {
                properties.setProperty(key(preset, widget), Boolean.toString(saved.get(preset).contains(widget)));
            }
        }
        kept.beforeSave();
        Files.createDirectories(file.getParent());
        Path staging = Files.createTempFile(file.getParent(), ".gore-hud-", ".tmp");
        try {
            try (OutputStream stream = Files.newOutputStream(staging)) {
                properties.store(stream, "Gore HUD profiles");
            }
            try {
                Files.move(staging, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(staging, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(staging);
        }
    }
}
