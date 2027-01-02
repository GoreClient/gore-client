package dev.goreclient.port1710.clips;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/**
 * Writes an mp4 with the video encoder that Windows has built in (Media Foundation), H.264 and AAC.
 * The calls go through the LWJGL 3 that Pylon ships, as the music widget does, so nothing is downloaded and no program is started.
 * One thread makes it, feeds it and closes it.
 */
final class Video implements Writer {
    private static final String BASE = "-0000-0010-8000-00AA00389B71";
    private static final String MAJOR = "48eba18e-f8c9-4687-bf11-0a74c9f96a8f", SUB = "f7e34c9a-42e8-4714-b74b-cb29d72c35e5",
        BITRATE = "20332624-fb0d-4d9e-bd0d-cbf6786c102e", INTERLACE = "e2724bb8-e676-4806-b4b2-a8d6efb44ccd",
        SIZE = "1652c33d-d6b2-4012-b834-72030849a37d", RATE = "c459a2e8-3d2c-4e44-b132-fee5156c7bb0",
        ASPECT = "c6376a1e-8d0a-4027-be45-6d9a0ad39bb6", MATRIX = "3e23d450-2c75-4d25-a00e-b91670d12327",
        PRIMARIES = "dbfbe4d7-0740-4ee0-8192-850ab0e21935", TRANSFER = "5fb0fce9-be5c-4935-a811-ec838f8eed93",
        RANGE = "c21b8ee5-b956-4071-8daf-325edf5cab11", PROFILE = "ad76a80b-2d5c-4e0b-b375-64e520137036",
        CHANNELS = "37e48bf5-645e-4c5b-89de-ada9e29b696a", SAMPLES = "5faeeae7-0290-4c31-9e8a-c534f68d9dba",
        BITS = "f2deb57f-40fa-4764-aa33-ed4f2d1ff669", BLOCK = "322de230-9eeb-43bd-ab7a-ff412251541d",
        BYTES = "1aab75c8-cfef-451c-ab95-ac034b8e1731", HARDWARE = "a634a91c-822b-41b9-a494-4de4643612b0", SPACING = "c16eb52b-73a1-476f-8d62-839d6a020652";
    static final int SOUND_RATE = 48000;

    private final Method[] call = new Method[6];
    private final Method getLong, getInt, buffer, calloc, free, address;
    private final long attributes, mediaType, newSample, newBuffer, sink, shutdown;
    private final long scratch;
    private long writer, sample, memory;
    private final int length, fps;
    private int video, audio = -1;
    private long frames, heard;
    private final boolean hardware;
    private final Export.Plan plan;

    Video(Path file, Export.Plan plan) throws IOException {
        int width = plan.width, height = plan.height, bitrate = plan.bitrate;
        boolean sound = plan.sound;
        this.plan = plan;
        fps = plan.fps;
        length = width * height * 3 / 2 * (plan.deep ? 2 : 1);
        try {
            Class<?> jni = Class.forName("org.lwjgl.system.JNI"), mem = Class.forName("org.lwjgl.system.MemoryUtil");
            for (int n = 1; n < call.length; n++) {
                StringBuilder name = new StringBuilder("call");
                Class<?>[] types = new Class<?>[n + 1];
                for (int i = 0; i <= n; i++) types[i] = long.class;
                for (int i = 0; i < n; i++) name.append('P');
                call[n] = jni.getMethod(name.append('I').toString(), types);
            }
            getLong = mem.getMethod("memGetAddress", long.class);
            getInt = mem.getMethod("memGetInt", long.class);
            buffer = mem.getMethod("memByteBuffer", long.class, int.class);
            calloc = mem.getMethod("nmemCalloc", long.class, long.class);
            free = mem.getMethod("nmemFree", long.class);
            address = Class.forName("org.lwjgl.system.FunctionProvider").getMethod("getFunctionAddress", CharSequence.class);
            Object ole = library("ole32"), mfplat = library("mfplat"), readWrite = library("mfreadwrite");
            invoke(find(ole, "CoInitializeEx"), 0, 0);   // already set up in another way is fine too
            attributes = find(mfplat, "MFCreateAttributes"); mediaType = find(mfplat, "MFCreateMediaType");
            newSample = find(mfplat, "MFCreateSample"); newBuffer = find(mfplat, "MFCreateMemoryBuffer");
            shutdown = find(mfplat, "MFShutdown"); sink = find(readWrite, "MFCreateSinkWriterFromURL");
            check("MFStartup", invoke(find(mfplat, "MFStartup"), 0x20070, 0));
            scratch = (long) calloc.invoke(null, 1L, 256L);
        } catch (ReflectiveOperationException | LinkageError absent) {
            throw new IOException("This PC has no video encoder Gore can use", absent);
        }
        boolean fast = false;
        IOException last = null;
        // The graphics card first, then the encoder that runs on the processor.
        for (int attempt = 0; attempt < 2 && writer == 0; attempt++) {
            try {
                open(file, width, height, bitrate, sound, attempt == 0);
                fast = attempt == 0;
            } catch (IOException failure) {
                last = failure;
                writer = release(writer);
            }
        }
        if (writer == 0) { end(); throw last; }
        hardware = fast;
    }

    private void open(Path file, int width, int height, int bitrate, boolean sound, boolean card) throws IOException {
        check("attributes", invoke(attributes, scratch, 2));
        long options = pointer();
        set32(options, HARDWARE, card ? 1 : 0);
        byte[] name = (file.toAbsolutePath() + "\0").getBytes(StandardCharsets.UTF_16LE);
        long text = allocate(name.length);
        bytes(text, name.length).put(name);
        check("file", invoke(sink, text, 0, options, scratch));
        writer = pointer();
        release(options);
        free(text);

        long out = type(width, height, (plan.format == Export.HEVC ? "43564548" : plan.format == Export.AV1 ? "31305641" : "34363248") + BASE);   // HEVC, AV01, H264
        set32(out, BITRATE, bitrate);
        set32(out, PROFILE, plan.format == Export.H264 ? 100 : plan.format == Export.HEVC && plan.deep ? 2 : 1);
        set32(out, SPACING, Math.max(1, Math.round(plan.spacing * fps)));
        check("video format", method(writer, 3, out, scratch));
        video = integer();
        release(out);
        long in = type(width, height, (plan.deep ? "30313050" : "3231564E") + BASE);   // P010, NV12
        int result = method(writer, 4, video, in, 0);
        release(in);
        check("picture format", result);
        audio = -1;
        if (sound) {
            out = sound("00001610" + BASE);
            set32(out, BYTES, plan.voice / 8);
            check("sound format", method(writer, 3, out, scratch));
            audio = integer();
            release(out);
            in = sound("00000001" + BASE);
            set32(in, BLOCK, 4);
            set32(in, BYTES, SOUND_RATE * 4);
            result = method(writer, 4, audio, in, 0);
            release(in);
            check("sound input", result);
        }
        check("start", method(writer, 5));
    }

    private long type(int width, int height, String kind) throws IOException {
        long type = blank("73646976" + BASE, kind);
        set32(type, INTERLACE, 2);
        set64(type, SIZE, (long) width << 32 | height);
        set64(type, RATE, (long) fps << 32 | 1);
        set64(type, ASPECT, 1L << 32 | 1);
        set32(type, MATRIX, 1);
        set32(type, PRIMARIES, 2);
        set32(type, TRANSFER, 5);
        set32(type, RANGE, 2);
        return type;
    }

    private long sound(String kind) throws IOException {
        long type = blank("73647561" + BASE, kind);
        set32(type, CHANNELS, 2);
        set32(type, SAMPLES, SOUND_RATE);
        set32(type, BITS, 16);
        return type;
    }

    private long blank(String major, String kind) throws IOException {
        check("type", invoke(mediaType, scratch));
        long type = pointer();
        setId(type, MAJOR, major);
        setId(type, SUB, kind);
        return type;
    }

    /** The place for the next picture: a full-size brightness plane, then the two color planes mixed at half size. */
    @Override public boolean hardware() { return hardware; }
    @Override public ByteBuffer picture() throws IOException { return begin(length); }

    @Override public void pictureDone() throws IOException {
        long from = time(frames, fps);
        send(video, length, from, time(++frames, fps) - from);
    }

    /** Sound for both ears, 16 bits, little end first. */
    @Override public void sound(byte[] pcm, int count) throws IOException {
        if (audio < 0 || count == 0) return;
        begin(count).put(pcm, 0, count);
        long from = time(heard, SOUND_RATE);
        heard += count / 4;
        send(audio, count, from, time(heard, SOUND_RATE) - from);
    }

    /** What Windows on this PC can make, tried out once with a few tiny pictures. */
    static boolean works(int format, boolean deep) {
        Path file = null;
        Video video = null;
        try {
            file = java.nio.file.Files.createTempFile("gore", ".mp4");
            Export.Plan p = new Export.Plan();
            p.width = 640; p.height = 360; p.fps = 30; p.bitrate = 2_000_000; p.sound = false; p.format = format; p.deep = deep;
            video = new Video(file, p);
            for (int i = 0; i < 8; i++) { video.picture().put(new byte[video.length]); video.pictureDone(); }
            Video whole = video;
            video = null;
            whole.close();
            return java.nio.file.Files.size(file) > 500;
        } catch (IOException | RuntimeException | LinkageError no) { return false; }
        finally {
            if (video != null) video.end();
            if (file != null) try { java.nio.file.Files.deleteIfExists(file); } catch (IOException busy) { file.toFile().deleteOnExit(); }
        }
    }

    private static long time(long n, int rate) { return n * 10_000_000L / rate; }

    private ByteBuffer begin(int size) throws IOException {
        check("memory", invoke(newBuffer, size, scratch));
        memory = pointer();
        check("lock", method(memory, 3, scratch, 0, 0));
        return bytes(pointer(), size);
    }

    private void send(int stream, int size, long from, long span) throws IOException {
        try {
            check("unlock", method(memory, 4));
            check("size", method(memory, 6, size));
            check("sample", invoke(newSample, scratch));
            sample = pointer();
            check("add", method(sample, 42, memory));
            check("time", method(sample, 36, from));
            check("span", method(sample, 38, span));
            check("write", method(writer, 6, stream, sample));
        } finally {
            sample = release(sample);
            memory = release(memory);
        }
    }

    /** Finishes the file. Without this call it cannot be played. */
    @Override public void close() throws IOException {
        try { check("finish", method(writer, 11)); } finally { end(); }
    }

    /** Lets go of everything without finishing the file. */
    @Override public void end() {
        sample = release(sample);
        memory = release(memory);
        writer = release(writer);
        try { invoke(shutdown); } catch (IOException ignored) { }
        free(scratch);
    }

    private static Object library(String name) throws ReflectiveOperationException {
        return Class.forName("org.lwjgl.system.windows.WindowsLibrary").getConstructor(String.class).newInstance(name);
    }
    private long find(Object library, String name) throws ReflectiveOperationException {
        long at = (long) address.invoke(library, name);
        if (at == 0) throw new NoSuchMethodException(name);
        return at;
    }
    private static void check(String step, int result) throws IOException {
        if (result < 0) throw new IOException("Windows could not make the video (" + step + " " + Integer.toHexString(result) + ")");
    }
    /** All arguments go in whole registers or stack slots on 64-bit Windows, so one shape fits numbers and addresses. */
    private int invoke(long function, long... values) throws IOException {
        int n = Math.max(1, values.length);
        Object[] all = new Object[n + 1];
        all[0] = 0L;
        for (int i = 0; i < values.length; i++) all[i] = values[i];
        all[n] = function;
        return (int) run(call[n], all);
    }
    private int method(long object, int slot, long... values) throws IOException {
        long[] all = new long[values.length + 1];
        all[0] = object;
        System.arraycopy(values, 0, all, 1, values.length);
        return invoke(address(address(object) + slot * 8L), all);
    }
    private static Object run(Method method, Object... values) throws IOException {
        try { return method.invoke(null, values); }
        catch (InvocationTargetException | IllegalAccessException failure) { throw new IOException(failure); }
    }
    private long address(long at) throws IOException { return (long) run(getLong, at); }
    private long pointer() throws IOException { return address(scratch); }
    private int integer() throws IOException { return (int) run(getInt, scratch); }
    private long allocate(int size) throws IOException { return (long) run(calloc, 1L, (long) size); }
    private void free(long at) { try { run(free, at); } catch (IOException ignored) { } }
    private ByteBuffer bytes(long at, int size) throws IOException { return (ByteBuffer) run(buffer, at, size); }
    private long release(long object) {
        if (object != 0) try { method(object, 2); } catch (IOException ignored) { }
        return 0;
    }
    private long id(String text, int at) throws IOException {
        java.util.UUID id = java.util.UUID.fromString(text);
        ByteBuffer to = bytes(scratch + at, 16);
        long high = id.getMostSignificantBits();
        to.order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt((int) (high >> 32)).putShort((short) (high >> 16)).putShort((short) high);
        to.order(java.nio.ByteOrder.BIG_ENDIAN).putLong(id.getLeastSignificantBits());
        return scratch + at;
    }
    private void set32(long to, String key, int value) throws IOException { check("setting", method(to, 21, id(key, 64), value)); }
    private void set64(long to, String key, long value) throws IOException { check("setting", method(to, 22, id(key, 64), value)); }
    private void setId(long to, String key, String value) throws IOException { check("setting", method(to, 24, id(key, 64), id(value, 96))); }
}
