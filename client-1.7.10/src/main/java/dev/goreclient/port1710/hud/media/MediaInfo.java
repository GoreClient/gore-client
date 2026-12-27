package dev.goreclient.port1710.hud.media;

/**
 * One reading of a player. Ported to Java from Polyfrost MediaSession, Apache-2.0
 * (see META-INF/licenses/MediaSession-Apache-2.0.txt).
 */
public final class MediaInfo {
    public final String player, title, artist, album;
    public final boolean playing, canPlay, canPause, canToggle, canNext, canPrevious, canSeek, estimated;
    public final long position, length, sampledAt, timelineAt;
    public final double rate;
    /** The player and, when it has several entries at once, its number. */
    public final String session;

    MediaInfo(String player, String session, String title, String artist, String album, boolean playing,
              boolean canPlay, boolean canPause, boolean canToggle, boolean canNext, boolean canPrevious, boolean canSeek,
              boolean estimated, long position, long length, long sampledAt, long timelineAt, double rate) {
        this.player = player; this.session = session; this.title = title; this.artist = artist; this.album = album;
        this.playing = playing; this.canPlay = canPlay; this.canPause = canPause; this.canToggle = canToggle;
        this.canNext = canNext; this.canPrevious = canPrevious; this.canSeek = canSeek; this.estimated = estimated;
        this.position = position; this.length = length; this.sampledAt = sampledAt; this.timelineAt = timelineAt;
        this.rate = rate;
    }

    /** What the HUD editor shows while nothing is playing. */
    public static MediaInfo example() {
        return new MediaInfo("example", "example", "Midnight City", "M83", "", true, true, true, true, true, true, false,
                false, 83_000, 243_000, 0, 0, 1);
    }

    MediaInfo at(long position, long length, long sampledAt) {
        return new MediaInfo(player, session, title, artist, album, playing, canPlay, canPause, canToggle, canNext,
                canPrevious, canSeek, true, position, length, sampledAt, timelineAt, rate);
    }

    long positionAt(long now) {
        long value = position + (playing ? (long) (Math.max(0, now - sampledAt) * rate) : 0);
        return length > 0 ? Math.min(value, length) : value;
    }

    boolean sameTrack(MediaInfo other) {
        return title.equals(other.title) && (artist.equals(other.artist) || artist.trim().isEmpty() || other.artist.trim().isEmpty());
    }
}
