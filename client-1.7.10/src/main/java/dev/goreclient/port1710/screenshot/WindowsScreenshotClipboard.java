package dev.goreclient.port1710.screenshot;

import java.awt.image.BufferedImage;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Pylon deliberately disables AWT, but its game window still owns a Win32 message queue.
 * Resolve only the fixed calls below through Pylon's existing LWJGL 3. Stock LWJGL 2
 * compile targets and normal desktop AWT never need those classes on their class path.
 */
final class WindowsScreenshotClipboard {
    private static final int HEADER = 40, CF_DIB = 8, GHND = 0x42; // movable, zero-initialized
    private final Method callP, callI, callPI, callPP, callIPP, buffer;
    private final long active, foreground, open, empty, publish, close;
    private final long alloc, lock, unlock, flags, free;

    WindowsScreenshotClipboard() throws ReflectiveOperationException {
        Class<?> jni = Class.forName("org.lwjgl.system.JNI");
        callP = jni.getMethod("callP", long.class);
        callI = jni.getMethod("callI", long.class);
        callPI = jni.getMethod("callPI", long.class, long.class);
        callPP = jni.getMethod("callPP", long.class, long.class);
        callIPP = jni.getMethod("callPP", int.class, long.class, long.class);
        buffer = Class.forName("org.lwjgl.system.MemoryUtil").getMethod("memByteBuffer", long.class, int.class);
        Method address = Class.forName("org.lwjgl.system.FunctionProvider")
                .getMethod("getFunctionAddress", CharSequence.class);
        Object user = Class.forName("org.lwjgl.system.windows.User32").getMethod("getLibrary").invoke(null);
        Object kernel = Class.forName("org.lwjgl.system.windows.Kernel32").getMethod("getLibrary").invoke(null);
        active = resolve(address, user, "GetActiveWindow");
        foreground = resolve(address, user, "GetForegroundWindow");
        open = resolve(address, user, "OpenClipboard");
        empty = resolve(address, user, "EmptyClipboard");
        publish = resolve(address, user, "SetClipboardData");
        close = resolve(address, user, "CloseClipboard");
        alloc = resolve(address, kernel, "GlobalAlloc");
        lock = resolve(address, kernel, "GlobalLock");
        unlock = resolve(address, kernel, "GlobalUnlock");
        flags = resolve(address, kernel, "GlobalFlags");
        free = resolve(address, kernel, "GlobalFree");
    }

    private static long resolve(Method address, Object owner, String symbol) throws ReflectiveOperationException {
        long function = (long) address.invoke(owner, symbol);
        if (function == 0) throw new NoSuchMethodException(symbol);
        return function;
    }

    // Called synchronously by the chat click on the game thread, after ScreenshotImage.load.
    boolean write(BufferedImage image) throws ReflectiveOperationException {
        int w = image.getWidth(), h = image.getHeight();
        if (!ScreenshotImage.dimensions(w, h)) return false;
        long window = (long) callP.invoke(null, active);
        if (window == 0 || window != (long) callP.invoke(null, foreground)) return false;
        int stride = (3 * w + 3) & ~3;
        int bytes = HEADER + stride * h;
        long block = (long) callIPP.invoke(null, GHND, (long) bytes, alloc);
        if (block == 0) return false;
        boolean transferred = false;
        try {
            long pixels = (long) callPP.invoke(null, block, lock);
            if (pixels == 0) return false;
            boolean unlocked;
            try {
                ByteBuffer dib = (ByteBuffer) buffer.invoke(null, pixels, bytes);
                encode(image, dib.order(ByteOrder.LITTLE_ENDIAN), stride);
            } finally {
                // Zero means either fully unlocked or error. Check the handle's lock count
                // and GMEM_INVALID_HANDLE directly instead of reading a last-error value across a JVM transition.
                unlocked = (int) callPI.invoke(null, block, unlock) == 0
                        && ((int) callPI.invoke(null, block, flags) & 0x80ff) == 0;
            }
            // Don't open the clipboard until the complete image is ready and still in focus.
            if (!unlocked || window != (long) callP.invoke(null, active)
                    || window != (long) callP.invoke(null, foreground)
                    || (int) callPI.invoke(null, window, open) == 0) return false;
            boolean closed;
            try {
                if ((int) callI.invoke(null, empty) != 0) {
                    transferred = (long) callIPP.invoke(null, CF_DIB, block, publish) != 0;
                }
            } finally {
                closed = (int) callI.invoke(null, close) != 0;
            }
            return transferred && closed;
        } finally {
            // Only SetClipboardData success changes ownership, even if the close failed.
            if (!transferred) callPP.invoke(null, block, free);
        }
    }

    private static void encode(BufferedImage image, ByteBuffer dib, int stride) {
        int w = image.getWidth(), h = image.getHeight();
        // The PNG is always opaque. 24-bit BI_RGB avoids
        // ambiguous alpha bytes in paste targets. Positive height means bottom-up.
        dib.putInt(HEADER).putInt(w).putInt(h).putShort((short) 1).putShort((short) 24);
        dib.putInt(0).putInt(stride * h).putInt(0).putInt(0).putInt(0).putInt(0);
        int[] row = new int[w];
        byte[] bgr = new byte[stride];
        for (int y = h - 1; y >= 0; y--) {
            image.getRGB(0, y, w, 1, row, 0, w);
            int at = 0;
            for (int rgb : row) {
                bgr[at++] = (byte) rgb;
                bgr[at++] = (byte) (rgb >>> 8);
                bgr[at++] = (byte) (rgb >>> 16);
            }
            dib.put(bgr); // trailing 0..3 bytes remain zero
        }
    }
}
