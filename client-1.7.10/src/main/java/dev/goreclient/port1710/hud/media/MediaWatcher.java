package dev.goreclient.port1710.hud.media;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Keeps the current track up to date on a thread of its own, only while the card is in use.
 * Timing, choice of player, position tracking and title cleaning are ported to Java from Polyfrost
 * MediaSession, Apache-2.0 (see META-INF/licenses/MediaSession-Apache-2.0.txt).
 */
public final class MediaWatcher {
    private static final long SECOND = 1_000_000_000L, MS = 1_000_000L;
    private static final long[] FOLLOW_UPS = {150 * MS, 400 * MS, 900 * MS};
    private static final Object lock = new Object();
    private static final ArrayDeque<Runnable> work = new ArrayDeque<>();
    private static volatile Thread thread;
    private static volatile boolean unavailable;
    private static volatile long used;
    private static volatile boolean preferMusic = true;
    private static volatile MediaInfo current;
    private static volatile MediaArt art;

    private MediaWatcher() {}

    public static MediaInfo current() { return current; }
    static MediaArt art() { return art; }

    /** Called for every frame that draws the card. The thread rests when this stops for ten seconds. */
    static void use(boolean music) {
        preferMusic = music;
        long now = System.nanoTime();
        long last = used;
        used = now;
        if (unavailable || thread != null && now - last < SECOND) return;
        synchronized (lock) {
            if (thread == null) {
                thread = new Thread(MediaWatcher::run, "Gore media");
                thread.setDaemon(true);
                thread.start();
            } else lock.notifyAll();
        }
    }

    static void send(int command) {
        MediaInfo info = current;
        if (info != null) post(() -> perform(info.session, command));
    }
    static void seek(long position) {
        MediaInfo info = current;
        if (info == null || !info.canSeek) return;
        long target = Math.max(0, Math.min(info.length, position));
        post(() -> {
            system.seek(info.session, target);
            Track track = tracks.get(info.session);
            if (track == null) return;
            track.position = target;
            track.at = System.nanoTime();
            track.soughtFrom = info.timelineAt;
            track.soughtUntil = track.at + 8 * SECOND;
        });
    }
    public static void previous() { MediaInfo i = current; if (i != null && i.canPrevious) send(WindowsMedia.PREVIOUS); }
    public static void toggle() { MediaInfo i = current; if (i != null && i.canToggle) send(WindowsMedia.TOGGLE); }
    public static void next() { MediaInfo i = current; if (i != null && i.canNext) send(WindowsMedia.NEXT); }

    private interface Step { void run() throws ReflectiveOperationException; }
    private static void post(Step step) {
        synchronized (lock) {
            if (thread == null || unavailable || work.size() >= 16) return;
            work.add(() -> {
                try { step.run(); } catch (ReflectiveOperationException | RuntimeException ignored) { /* the next reading shows the truth */ }
            });
            lock.notifyAll();
        }
    }

    // Everything below belongs to the media thread.
    private static final class Track {
        /** After a jump the system can repeat the old position for some seconds. Until then, the reading it had. */
        long soughtFrom, soughtUntil;
        MediaInfo info;
        long at, stale, staleLength;
        double position;
    }
    private static final class Wish {
        final boolean playing; final long at;
        Wish(boolean playing, long at) { this.playing = playing; this.at = at; }
    }
    private static WindowsMedia system;
    private static final Map<String, Track> tracks = new HashMap<>();
    private static final Map<String, Wish> wishes = new HashMap<>();
    private static List<MediaInfo> sessions = java.util.Collections.emptyList();
    private static String lastActive;
    private static byte[] shownBytes;

    private static void run() {
        try {
            if (!System.getProperty("os.name", "").startsWith("Windows")) throw new UnsupportedOperationException("not Windows");
            system = new WindowsMedia();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError missing) {
            unavailable = true;
            System.out.println("Gore: the media player cannot read this system's players (" + missing + ")");
            return;
        }
        ArrayDeque<Long> followUps = new ArrayDeque<>();
        long next = System.nanoTime();
        boolean told = false;
        while (true) {
            Runnable job = null;
            boolean rest = false;
            synchronized (lock) {
                long now = System.nanoTime(), due = followUps.isEmpty() ? next : Math.min(next, followUps.peek());
                if (work.isEmpty() && now - used > 10 * SECOND) rest = true;
                else if (work.isEmpty() && due - now > 0) {
                    try { lock.wait(Math.max(1, (due - now) / MS)); } catch (InterruptedException ignored) { }
                    continue;
                } else job = work.poll();
            }
            if (rest) {
                try { system.close(); } catch (ReflectiveOperationException | RuntimeException ignored) { }
                clear();
                followUps.clear();
                synchronized (lock) {
                    while (work.isEmpty() && System.nanoTime() - used > 10 * SECOND)
                        try { lock.wait(); } catch (InterruptedException ignored) { }
                }
                next = System.nanoTime();
                continue;
            }
            long started = System.nanoTime();
            if (job != null) {
                job.run();
                followUps.clear();
                for (long delay : FOLLOW_UPS) followUps.add(System.nanoTime() + delay);
            }
            while (!followUps.isEmpty() && followUps.peek() - started <= 0) followUps.poll();
            try { refresh(); }
            catch (ReflectiveOperationException | RuntimeException failed) {
                if (!told) { told = true; System.out.println("Gore: could not read the media player: " + failed); }
                clear();
            }
            long now = System.nanoTime();
            next = now + Math.max(now - used < SECOND / 2 ? SECOND / 4 : SECOND, now - started);
        }
    }

    private static void clear() {
        current = null; art = null; shownBytes = null;
        sessions = java.util.Collections.emptyList();
        tracks.clear(); wishes.clear();
    }

    private static void refresh() throws ReflectiveOperationException {
        List<MediaInfo> read = system.poll();
        long now = System.nanoTime(), wall = System.currentTimeMillis();
        for (int i = 0; i < read.size(); i++) read.set(i, track(read.get(i), now, wall));
        tracks.values().removeIf(track -> now - track.at > 3 * SECOND);
        Set<String> live = new HashSet<>();
        for (MediaInfo info : read) live.add(info.session);
        wishes.keySet().retainAll(live);
        sessions = read;
        MediaInfo picked = pick(read), before = current;
        if (picked == null || before == null || !picked.session.equals(before.session) || !picked.sameTrack(before)) { art = null; shownBytes = null; }
        current = picked;
        if (picked == null) return;
        if (picked.playing) lastActive = picked.session;
        byte[] bytes = system.art(picked.session);
        if (bytes == null || bytes == shownBytes) return;
        shownBytes = bytes;
        art = MediaArt.decode(bytes);
    }

    private static MediaInfo pick(List<MediaInfo> all) {
        MediaInfo best = null;
        int score = -1;
        for (MediaInfo info : all) {
            boolean last = info.session.equals(lastActive);
            int value = (info.playing ? 4 : 0) + (info.playing && preferMusic && !browser(info.player) ? 2 : 0) + (last ? 1 : 0);
            if (value > score) { best = info; score = value; }
        }
        return best;
    }

    private static final String[] BROWSERS = {"msedge", "microsoftedge", "chrome", "chromium", "firefox", "308046b0af4a39cb",
        "zen", "librewolf", "waterfox", "floorp", "mullvadbrowser", "torbrowser", "brave", "opera", "operagx", "vivaldi", "thorium",
        "arc", "dia", "duckduckgo", "yandexbrowser", "comet", "helium"};
    static boolean browser(String player) {
        String id = player.toLowerCase(Locale.ROOT);
        if (id.contains("_crx_")) return false; // a web page installed as an app of its own
        for (String part : id.split("[^a-z0-9]+")) for (String name : BROWSERS)
            if (part.equals(name) || name.length() > 5 && part.startsWith(name)) return true;
        return false;
    }

    /** Players that report no position, or the last song's, get one that is counted here. */
    private static MediaInfo track(MediaInfo info, long now, long wall) {
        Track track = tracks.get(info.session);
        if (track == null) {
            track = new Track();
            track.info = info; track.at = now;
            tracks.put(info.session, track);
        }
        MediaInfo last = track.info;
        double elapsed = Math.max(0, Math.min(60_000, (now - track.at) / (double) MS));
        if (last.sameTrack(info)) {
            if (last.playing) track.position += elapsed * last.rate;
            if (info.timelineAt != track.stale) track.stale = 0;
        } else {
            track.position = last.playing && info.playing ? Math.min(500, elapsed / 2) * info.rate : 0;
            boolean stale = !info.estimated && info.timelineAt != 0 && info.timelineAt == last.timelineAt && info.positionAt(wall) > 5000;
            track.stale = stale ? info.timelineAt : 0;
            track.staleLength = last.length;
        }
        if (track.soughtUntil != 0 && (!last.sameTrack(info) || info.timelineAt != track.soughtFrom || now - track.soughtUntil > 0)) track.soughtUntil = 0;
        track.info = info;
        track.at = now;
        if (track.soughtUntil != 0) return info.at((long) Math.min(track.position, info.length), info.length, wall);
        if (!info.estimated && track.stale == 0) {
            track.position = info.positionAt(wall);
            return info;
        }
        long length = track.stale != 0 && info.length == track.staleLength ? 0 : info.length;
        if (length > 0 && track.position > length + 2000) track.position %= length;
        return info.at((long) track.position, length, wall);
    }

    /** Quick presses of play / pause follow what was asked for, not a reading that is still on its way. */
    private static void perform(String session, int command) throws ReflectiveOperationException {
        if (command == WindowsMedia.TOGGLE) {
            MediaInfo info = null;
            for (MediaInfo each : sessions) if (each.session.equals(session)) info = each;
            if (info == null) return;
            Wish wish = wishes.get(session);
            boolean playing = wish != null && System.nanoTime() - wish.at < 900 * MS ? wish.playing : info.playing;
            wishes.put(session, new Wish(!playing, System.nanoTime()));
        }
        system.send(session, command);
    }

    private static final String NOISE = "(?:remaster(?:ed)?|official|music|video|audio|lyrics?|visuali[sz]er|mono|stereo|version|radio|edit(?:ed)?"
        + "|deluxe|bonus|track|explicit|clean|hd|hq|4k|m/?v|anniversary|edition|single|album|original(?:\\smix)?|\\d{4}(?:\\smix)?)";
    private static final String ALL_NOISE = NOISE + "(?:[\\s,&/]+" + NOISE + ")*", FEAT = "(?:feat\\.?|ft\\.?|featuring)\\s",
        ORIGIN = "from\\s(?:the\\s)?(?:original\\s|netflix\\s|animated\\s)?(?:series|movie|film|motion picture|soundtrack|musical|game|anime)\\b";
    private static final Pattern
        BRACKETED = Pattern.compile("\\s*[(\\[]\\s*(?:" + ALL_NOISE + "|" + FEAT + "[^)\\]]*|" + ORIGIN + "[^)\\]]*)\\s*[)\\]]", Pattern.CASE_INSENSITIVE),
        DASHED = Pattern.compile("\\s+[-\u2013\u2014|]\\s+(?:" + ALL_NOISE + "|" + FEAT + "[^-\u2013\u2014]*|" + ORIGIN + ".*)\\s*$", Pattern.CASE_INSENSITIVE),
        TRAILING = Pattern.compile("(?<=\\S)\\s+official\\s(?:(?:music|lyrics?|hd|4k)\\s)?(?:video|audio|m/?v|visuali[sz]er)\\s*$", Pattern.CASE_INSENSITIVE);
    /** Takes "(Official Video)", "[Remastered 2011]", "- Radio Edit" and guests out of a title. */
    static String clean(String title) {
        String out = BRACKETED.matcher(title).replaceAll("");
        out = TRAILING.matcher(DASHED.matcher(out).replaceAll("")).replaceAll("").trim();
        return out.isEmpty() ? title : out;
    }
}
