package dev.goreclient.port1710.clips;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.function.Consumer;

/** Windows' own window for choosing a folder. It has a thread of its own, so the game goes on behind it. */
public final class Picker {
    private static volatile boolean open;
    private Picker() {}
    public static boolean open() { return open; }

    /** Gives the folder, or nothing when it was closed without one. Both come on the picker's thread. */
    public static void folder(String title, Path now, Consumer<Path> chosen, Consumer<String> failed) {
        if (open) return;
        open = true;
        Thread t = new Thread(() -> {
            try {
                Path p = new Dialog().ask(title, now);
                if (p != null) chosen.accept(p);
            } catch (IOException | ReflectiveOperationException | RuntimeException | LinkageError odd) {
                System.err.println("[Gore] folder window: " + odd);
                failed.accept("The folder window could not be opened.");
            } finally { open = false; }
        }, "Gore folder window");
        t.setDaemon(true);
        t.start();
    }

    private static final class Dialog {
        private static final int GONE = 0x800704C7, PATH = 0x80058000;
        private final Method[] call = new Method[6];
        private final Method getLong, getInt, buffer, calloc, free, address;
        private final Object ole, shell, user;
        private long scratch;

        Dialog() throws ReflectiveOperationException {
            Class<?> jni = Class.forName("org.lwjgl.system.JNI"), mem = Class.forName("org.lwjgl.system.MemoryUtil");
            StringBuilder name = new StringBuilder("call");
            for (int n = 1; n < call.length; n++) {
                Class<?>[] types = new Class<?>[n + 1];
                java.util.Arrays.fill(types, long.class);
                call[n] = jni.getMethod(name.append('P') + "I", types);
            }
            getLong = mem.getMethod("memGetAddress", long.class);
            getInt = mem.getMethod("memGetInt", long.class);
            buffer = mem.getMethod("memByteBuffer", long.class, int.class);
            calloc = mem.getMethod("nmemCalloc", long.class, long.class);
            free = mem.getMethod("nmemFree", long.class);
            address = Class.forName("org.lwjgl.system.FunctionProvider").getMethod("getFunctionAddress", CharSequence.class);
            ole = library("ole32"); shell = library("shell32"); user = library("user32");
        }

        Path ask(String title, Path now) throws IOException, ReflectiveOperationException {
            long window = invoke(find(user, "GetForegroundWindow")) & 0xffffffffL, dialog = 0, item = 0, text = 0, words = 0;
            int began = invoke(find(ole, "CoInitializeEx"), 0, 2);
            scratch = (long) calloc.invoke(null, 1L, 64L);
            try {
                check(invoke(find(ole, "CoCreateInstance"), id("dc1c5a9c-e88a-4dde-a5a1-60f82a20aef7", 16), 0, 1, id("d57c7288-d4ad-4768-be02-9d969532d960", 32), scratch));
                dialog = pointer();
                check(method(dialog, 10, scratch));
                // Only folders, and only real ones on a drive.
                check(method(dialog, 9, (int) getInt.invoke(null, scratch) | 0x20 | 0x40));
                words = text(title);
                method(dialog, 17, words);
                while (now != null && !Files.isDirectory(now)) now = now.getParent();
                if (now != null) {
                    text = text(now.toAbsolutePath().toString());
                    if (invoke(find(shell, "SHCreateItemFromParsingName"), text, 0, id("43826d1e-e718-42ee-bc55-a1e261c37bfe", 16), scratch) >= 0) {
                        item = pointer();
                        method(dialog, 12, item);
                        item = release(item);
                    }
                }
                int answer = method(dialog, 3, window);
                if (answer == GONE) return null;
                check(answer);
                check(method(dialog, 20, scratch));
                item = pointer();
                check(method(item, 5, PATH, scratch));
                long at = pointer();
                StringBuilder path = new StringBuilder();
                for (long i = at; ; i += 2) {
                    char c = ((ByteBuffer) buffer.invoke(null, i, 2)).order(ByteOrder.LITTLE_ENDIAN).getChar(0);
                    if (c == 0) break;
                    path.append(c);
                }
                invoke(find(ole, "CoTaskMemFree"), at);
                return Paths.get(path.toString());
            } finally {
                release(item); release(dialog);
                free.invoke(null, scratch); free.invoke(null, text); free.invoke(null, words);
                if (began >= 0) invoke(find(ole, "CoUninitialize"));
            }
        }

        private static Object library(String name) throws ReflectiveOperationException {
            return Class.forName("org.lwjgl.system.windows.WindowsLibrary").getConstructor(String.class).newInstance(name);
        }
        private long find(Object library, String name) throws ReflectiveOperationException {
            long at = (long) address.invoke(library, name);
            if (at == 0) throw new NoSuchMethodException(name);
            return at;
        }
        private static void check(int result) throws IOException { if (result < 0) throw new IOException("Windows says " + Integer.toHexString(result)); }
        private int invoke(long function, long... values) throws ReflectiveOperationException {
            int n = Math.max(1, values.length);
            Object[] all = new Object[n + 1];
            all[0] = 0L;
            for (int i = 0; i < values.length; i++) all[i] = values[i];
            all[n] = function;
            return (int) call[n].invoke(null, all);
        }
        private int method(long object, int slot, long... values) throws ReflectiveOperationException {
            long[] all = new long[values.length + 1];
            all[0] = object;
            System.arraycopy(values, 0, all, 1, values.length);
            return invoke((long) getLong.invoke(null, (long) getLong.invoke(null, object) + slot * 8L), all);
        }
        private long pointer() throws ReflectiveOperationException { return (long) getLong.invoke(null, scratch); }
        private long release(long object) throws ReflectiveOperationException { if (object != 0) method(object, 2); return 0; }
        private long text(String s) throws ReflectiveOperationException {
            long at = (long) calloc.invoke(null, 1L, s.length() * 2L + 2);
            ByteBuffer to = ((ByteBuffer) buffer.invoke(null, at, s.length() * 2 + 2)).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < s.length(); i++) to.putChar(i * 2, s.charAt(i));
            return at;
        }
        private long id(String text, int at) throws ReflectiveOperationException {
            java.util.UUID id = java.util.UUID.fromString(text);
            ByteBuffer to = (ByteBuffer) buffer.invoke(null, scratch + at, 16);
            long high = id.getMostSignificantBits();
            to.order(ByteOrder.LITTLE_ENDIAN).putInt((int) (high >> 32)).putShort((short) (high >> 16)).putShort((short) high);
            to.order(ByteOrder.BIG_ENDIAN).putLong(id.getLeastSignificantBits());
            return scratch + at;
        }
    }
}
