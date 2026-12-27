package dev.goreclient.port1710.hud.media;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads and controls what Windows shows in its own media popup. Ported to Java from Polyfrost
 * MediaSession, Apache-2.0 (see META-INF/licenses/MediaSession-Apache-2.0.txt).
 * The system calls go through the LWJGL 3 that Pylon already ships, so there is no extra library.
 * Every call must come from the one media thread.
 */
final class WindowsMedia {
    private static final String MANAGER = "Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager";
    private static final long EPOCH_DELTA = 11_644_473_600_000L, TICKS = 10_000, DAY = 86_400_000L, LONGEST = 365 * DAY;
    private static final int MAX_ART = 4 << 20, CHUNK = 64 << 10, PLAYING = 4;
    static final int PLAY = 10, PAUSE = 11, NEXT = 16, PREVIOUS = 17, TOGGLE = 20;

    private final Method callPI, callPPI, callPPPI, callPPPPI, callPPP;
    private final Method getByte, getInt, getLong, getDouble, getAddress, putLong, putInt, utf16, buffer, calloc, free;
    private final long initialize, factory, createString, deleteString, rawString, openStream;
    private final long scratch, asyncInfo, statics, istream, randomAccess, chunk;

    private long manager;
    private final List<Long> held = new ArrayList<>();
    private final List<Read> reads = new ArrayList<>();
    private final Map<String, Art> art = new HashMap<>();

    private static final class Read {
        final long session, thumbnail, start;
        final MediaInfo info;
        Read(long session, long thumbnail, long start, MediaInfo info) {
            this.session = session; this.thumbnail = thumbnail; this.start = start; this.info = info;
        }
    }

    private static final class Art {
        String track;
        long size, retryAt;
        int failures;
        byte[] bytes;
    }

    /** Fails on anything that is not Windows 10 or newer with LWJGL 3 at hand. */
    WindowsMedia() throws ReflectiveOperationException {
        Class<?> jni = Class.forName("org.lwjgl.system.JNI"), memory = Class.forName("org.lwjgl.system.MemoryUtil");
        Class<?> p = long.class;
        callPI = jni.getMethod("callPI", p, p);
        callPPI = jni.getMethod("callPPI", p, p, p);
        callPPPI = jni.getMethod("callPPPI", p, p, p, p);
        callPPPPI = jni.getMethod("callPPPPI", p, p, p, p, p);
        callPPP = jni.getMethod("callPPP", p, p, p);
        getByte = memory.getMethod("memGetByte", p);
        getInt = memory.getMethod("memGetInt", p);
        getLong = memory.getMethod("memGetLong", p);
        getDouble = memory.getMethod("memGetDouble", p);
        getAddress = memory.getMethod("memGetAddress", p);
        putLong = memory.getMethod("memPutLong", p, p);
        putInt = memory.getMethod("memPutInt", p, int.class);
        utf16 = memory.getMethod("memUTF16", p, int.class);
        buffer = memory.getMethod("memByteBuffer", p, int.class);
        calloc = memory.getMethod("nmemCalloc", p, p);
        free = memory.getMethod("nmemFree", p);
        Constructor<?> library = Class.forName("org.lwjgl.system.windows.WindowsLibrary").getConstructor(String.class);
        Method address = Class.forName("org.lwjgl.system.FunctionProvider").getMethod("getFunctionAddress", CharSequence.class);
        Object combase = library.newInstance("combase"), shcore = library.newInstance("shcore");
        initialize = find(address, combase, "RoInitialize");
        factory = find(address, combase, "RoGetActivationFactory");
        createString = find(address, combase, "WindowsCreateString");
        deleteString = find(address, combase, "WindowsDeleteString");
        rawString = find(address, combase, "WindowsGetStringRawBuffer");
        openStream = find(address, shcore, "CreateStreamOverRandomAccessStream");
        // 0..7 result, 8..11 second result, then the four interface ids.
        scratch = (long) calloc.invoke(null, 1L, 128L);
        chunk = (long) calloc.invoke(null, 1L, (long) CHUNK);
        if (scratch == 0 || chunk == 0) throw new IllegalStateException("no memory");
        asyncInfo = id(16, 0x00000036, 0x0000, 0x0000, 0xc000000000000046L);
        statics = id(32, 0x2050c4ee, 0x11a0, 0x57de, 0xaed7c97c70338245L);
        istream = id(48, 0x0000000c, 0x0000, 0x0000, 0xc000000000000046L);
        randomAccess = id(64, 0x905a0fe1, 0xbc53, 0x11df, 0x8c49001e4fc686daL);
        int started = (int) callPI.invoke(null, 1L, initialize);
        if (started < 0) throw new IllegalStateException("RoInitialize 0x" + Integer.toHexString(started));
    }

    private static long find(Method address, Object library, String name) throws ReflectiveOperationException {
        long function = (long) address.invoke(library, name);
        if (function == 0) throw new NoSuchMethodException(name);
        return function;
    }

    private long id(int at, int a, int b, int c, long rest) throws ReflectiveOperationException {
        long p = scratch + at;
        putInt.invoke(null, p, a);
        putInt.invoke(null, p + 4, b & 0xffff | c << 16);
        putLong.invoke(null, p + 8, Long.reverseBytes(rest));
        return p;
    }

    // One interface method each. The object is always the first argument.
    private long slot(long object, int index) throws ReflectiveOperationException {
        long table = (long) getAddress.invoke(null, object);
        return (long) getAddress.invoke(null, table + 8L * index);
    }
    private boolean get(long object, int index) throws ReflectiveOperationException {
        putLong.invoke(null, scratch, 0L);
        return (int) callPPI.invoke(null, object, scratch, slot(object, index)) >= 0;
    }
    private long child(long object, int index) throws ReflectiveOperationException {
        return get(object, index) ? (long) getLong.invoke(null, scratch) : 0;
    }
    private long child(long object, int index, long argument) throws ReflectiveOperationException {
        putLong.invoke(null, scratch, 0L);
        int result = (int) callPPPI.invoke(null, object, argument, scratch, slot(object, index));
        return result >= 0 ? (long) getLong.invoke(null, scratch) : 0;
    }
    private boolean flag(long object, int index) throws ReflectiveOperationException {
        return get(object, index) && (byte) getByte.invoke(null, scratch) != 0;
    }
    private int number(long object, int index) throws ReflectiveOperationException {
        return get(object, index) ? (int) getInt.invoke(null, scratch) : 0;
    }
    private long wide(long object, int index) throws ReflectiveOperationException {
        return get(object, index) ? (long) getLong.invoke(null, scratch) : 0;
    }
    private String text(long object, int index) throws ReflectiveOperationException {
        long string = child(object, index);
        if (string == 0) return "";
        try {
            putInt.invoke(null, scratch + 8, 0);
            long characters = (long) callPPP.invoke(null, string, scratch + 8, rawString);
            int length = (int) getInt.invoke(null, scratch + 8);
            return characters == 0 || length <= 0 ? "" : (String) utf16.invoke(null, characters, Math.min(length, 512));
        } finally {
            callPI.invoke(null, string, deleteString);
        }
    }
    private void release(long object) throws ReflectiveOperationException {
        if (object != 0) callPI.invoke(null, object, slot(object, 2));
    }

    /** Waits for a system operation, at most two seconds, and lets go of it only when it has finished. */
    private boolean finished(long operation) throws ReflectiveOperationException {
        long info = child(operation, 0, asyncInfo);
        if (info == 0) return false;
        try {
            long end = System.nanoTime() + 2_000_000_000L;
            int status = number(info, 7);
            while (status == 0 && System.nanoTime() - end < 0) {
                try { Thread.sleep(2); }
                catch (InterruptedException stop) { Thread.currentThread().interrupt(); break; }
                status = number(info, 7);
            }
            return status == 1;
        } finally { release(info); }
    }
    private long await(long operation) throws ReflectiveOperationException {
        if (operation == 0) return 0;
        try { return finished(operation) ? child(operation, 8) : 0; }
        finally { release(operation); }
    }

    private long manager() throws ReflectiveOperationException {
        if (manager != 0) return manager;
        ByteBuffer name = ByteBuffer.allocateDirect(MANAGER.length() * 2 + 2).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < MANAGER.length(); i++) name.putChar(i * 2, MANAGER.charAt(i));
        long characters = (long) calloc.invoke(null, 1L, (long) name.capacity());
        if (characters == 0) return 0;
        long string = 0;
        try {
            ((ByteBuffer) buffer.invoke(null, characters, name.capacity())).put(name);
            putLong.invoke(null, scratch, 0L);
            if ((int) callPPPI.invoke(null, characters, (long) MANAGER.length(), scratch, createString) < 0) return 0;
            string = (long) getLong.invoke(null, scratch);
            putLong.invoke(null, scratch, 0L);
            if ((int) callPPPI.invoke(null, string, statics, scratch, factory) < 0) return 0;
            long source = (long) getLong.invoke(null, scratch);
            if (source == 0) return 0;
            try { return manager = await(child(source, 6)); }
            finally { release(source); }
        } finally {
            if (string != 0) callPI.invoke(null, string, deleteString);
            free.invoke(null, characters);
        }
    }

    List<MediaInfo> poll() throws ReflectiveOperationException {
        letGo();
        long source = manager(), view = source == 0 ? 0 : child(source, 7);
        if (view == 0) {
            closeManager();
            return new ArrayList<>();
        }
        List<Long> sessions = new ArrayList<>();
        try {
            for (int i = 0, n = Math.min(32, number(view, 7)); i < n; i++) {
                long session = child(view, 6, i);
                if (session != 0) { sessions.add(session); held.add(session); }
            }
        } finally { release(view); }
        Set<String> names = new HashSet<>();
        for (long session : sessions) {
            String player = text(session, 6), name = player;
            for (int i = 2; names.contains(name); i++) name = player + "-" + i;
            Read read = read(session, player, name);
            if (read != null) { reads.add(read); names.add(name); }
        }
        art.keySet().retainAll(names);
        List<MediaInfo> result = new ArrayList<>();
        for (Read read : reads) result.add(read.info);
        return result;
    }

    private Read read(long session, String player, String name) throws ReflectiveOperationException {
        long properties = await(child(session, 7));
        if (properties == 0) return null;
        String title, artist, album;
        long thumbnail;
        try {
            title = text(properties, 6);
            artist = text(properties, 9);
            if (title.isEmpty() && artist.isEmpty()) return null;
            album = text(properties, 10);
            thumbnail = child(properties, 15);
            if (thumbnail != 0) held.add(thumbnail);
        } finally { release(properties); }
        // Apple Music puts the album behind the artist.
        int dash = artist.indexOf(" \u2014 ");
        if (dash > 0 && album.trim().isEmpty() && player.toLowerCase(java.util.Locale.ROOT).startsWith("appleinc.applemusicwin_")) {
            album = artist.substring(dash + 3).trim();
            artist = artist.substring(0, dash).trim();
        }
        boolean playing = false, play = false, pause = false, next = false, previous = false, toggle = false, seek = false;
        double rate = 1;
        long playback = child(session, 9);
        if (playback != 0) try {
            playing = number(playback, 7) == PLAYING;
            long speed = child(playback, 10);
            if (speed != 0) try {
                double value = get(speed, 6) ? (double) getDouble.invoke(null, scratch) : 0;
                if (value > 0 && value < 100) rate = value;
            } finally { release(speed); }
            long controls = child(playback, 6);
            if (controls != 0) try {
                play = flag(controls, 6); pause = flag(controls, 7); next = flag(controls, 12);
                previous = flag(controls, 13); toggle = flag(controls, 16); seek = flag(controls, 20);
            } finally { release(controls); }
        } finally { release(playback); }

        long start = 0, position = 0, length = 0, updated = 0, now = System.currentTimeMillis();
        boolean estimated = true;
        long timeline = child(session, 8);
        if (timeline != 0) try {
            start = wide(timeline, 6);
            length = within((wide(timeline, 7) - start) / TICKS);
            long reported = within((wide(timeline, 10) - start) / TICKS);
            updated = wide(timeline, 11) / TICKS - EPOCH_DELTA;
            if (updated < 1 || updated > now + 1000) updated = 0;
            estimated = length == 0 && reported == 0;
            if (!estimated) {
                long elapsed = playing && updated > 0 ? now - updated : 0;
                position = reported + (elapsed > 0 && elapsed < DAY ? Math.min(LONGEST, (long) (elapsed * rate)) : 0);
                if (length > 0) position = Math.min(position, length);
            }
        } finally { release(timeline); }
        return new Read(session, thumbnail, start, new MediaInfo(player, name, title.isEmpty() ? player : title, artist, album,
                playing, play, pause, toggle, next, previous, seek && length > 0, estimated, position, length, now, updated, rate));
    }
    private static long within(long value) { return value > 0 && value <= LONGEST ? value : 0; }

    void send(String name, int command) throws ReflectiveOperationException {
        for (Read read : reads) if (read.info.session.equals(name)) { await(child(read.session, command)); return; }
    }
    void seek(String name, long position) throws ReflectiveOperationException {
        for (Read read : reads) if (read.info.session.equals(name) && read.info.canSeek) {
            await(child(read.session, 24, read.start + Math.max(0, Math.min(read.info.length, position)) * TICKS));
            return;
        }
    }

    /** The same array comes back until the picture changes. A picture that is not ready is asked for again later. */
    byte[] art(String name) throws ReflectiveOperationException {
        for (Read read : reads) {
            if (!read.info.session.equals(name)) continue;
            String track = read.info.title + "|" + read.info.artist + "|" + read.info.album;
            long now = System.currentTimeMillis();
            Art kept = art.get(name);
            if (kept == null || !track.equals(kept.track)) {
                kept = new Art();
                kept.track = track;
                art.put(name, kept);
            }
            if (read.thumbnail == 0 || now < kept.retryAt) return kept.bytes;
            long stream = await(child(read.thumbnail, 6));
            byte[] bytes = null;
            long size = -1;
            if (stream != 0) try {
                long access = child(stream, 0, randomAccess);
                if (access != 0) try { size = wide(access, 6); } finally { release(access); }
                if (kept.bytes != null && kept.size == size) { kept.failures = 0; kept.retryAt = now + 1000; return kept.bytes; }
                if (size > 0 && size <= MAX_ART) bytes = download(stream, (int) size);
            } finally { release(stream); }
            if (bytes == null || bytes.length != size) {
                kept.retryAt = now + Math.min(15_000, 1000L << Math.min(4, kept.failures++));
                return kept.bytes;
            }
            kept.failures = 0;
            kept.retryAt = now + 1000;
            kept.size = size;
            if (!java.util.Arrays.equals(kept.bytes, bytes)) kept.bytes = bytes;
            return kept.bytes;
        }
        return null;
    }
    private byte[] download(long source, int size) throws ReflectiveOperationException {
        putLong.invoke(null, scratch, 0L);
        if ((int) callPPPI.invoke(null, source, istream, scratch, openStream) < 0) return null;
        long stream = (long) getLong.invoke(null, scratch);
        if (stream == 0) return null;
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(size);
            byte[] part = new byte[CHUNK];
            while (out.size() < size) {
                putInt.invoke(null, scratch + 8, 0);
                int result = (int) callPPPPI.invoke(null, stream, chunk, (long) Math.min(CHUNK, size - out.size()), scratch + 8, slot(stream, 3));
                int count = (int) getInt.invoke(null, scratch + 8);
                if (result < 0 || count <= 0 || count > CHUNK) break;
                ((ByteBuffer) buffer.invoke(null, chunk, count)).get(part, 0, count);
                out.write(part, 0, count);
            }
            return out.toByteArray();
        } finally { release(stream); }
    }

    private void letGo() throws ReflectiveOperationException {
        reads.clear();
        for (long object : held) release(object);
        held.clear();
    }
    private void closeManager() throws ReflectiveOperationException {
        long old = manager;
        manager = 0;
        release(old);
    }
    /** The library handles and the two small buffers stay: the object is made once and used again. */
    void close() throws ReflectiveOperationException {
        letGo();
        closeManager();
        art.clear();
    }
}
