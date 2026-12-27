package dev.goreclient.port1710.screenshot;

import java.awt.image.BufferedImage;
import java.awt.image.RenderedImage;
import java.io.File;
import java.io.IOException;
import java.util.function.Supplier;
import javax.imageio.ImageIO;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.ClickEvent__Action;
import net.minecraft.text.Formatting;
import net.minecraft.text.LiteralText;
import net.minecraft.text.Text;
import net.minecraft.text.TranslatableText;

/** Only the screenshot key can add the buttons. A normal chat message cannot. */
public final class ScreenshotChat {
    private static final ThreadLocal<Capture> LOCAL = new ThreadLocal<>();

    private ScreenshotChat() {}

    interface FolderSource { ScreenshotFolder open() throws IOException; }

    private static final class Capture {
        final File game;
        final FolderSource folders;
        File vanillaDestination, written;
        ScreenshotFolder folder;
        ScreenshotImage.Receipt receipt;
        Capture(File game, FolderSource folders) { this.game = game; this.folders = folders; }
    }

    private static final class OpenPublished extends ClickEvent {
        final ScreenshotFolder folder;
        final File file;
        OpenPublished(ScreenshotFolder folder, File file) {
            super(ClickEvent__Action.OPEN_FILE, file.getAbsolutePath());
            this.folder = folder;
            this.file = file;
        }
    }

    private static final class CopyAction extends ClickEvent {
        final ScreenshotImage.Receipt receipt;
        CopyAction(ScreenshotImage.Receipt receipt) {
            // An unsupported scheme makes an unrecognized marker inert, including in the 1.7.10 chat handler.
            super(ClickEvent__Action.OPEN_URL, "gore-screenshot-copy:local");
            this.receipt = receipt;
        }
    }

    public static Text take(File game, Supplier<Text> original) {
        return take(game, original, ScreenshotFolder::windowsDefault);
    }

    static Text take(File game, Supplier<Text> original, FolderSource folders) {
        if (LOCAL.get() != null) return original.get();
        Capture capture = new Capture(game, folders);
        LOCAL.set(capture);
        final Text message;
        try {
            message = original.get();
        } finally {
            LOCAL.remove();
        }
        if (!(message instanceof TranslatableText) || capture.written == null) return message;
        TranslatableText saved = (TranslatableText) message;
        if (!"screenshot.success".equals(saved.getKey())) return message;
        Object[] args = saved.getArgs();
        if (args.length != 1 || !(args[0] instanceof Text)) return message;
        ClickEvent open = ((Text) args[0]).getStyle().getClickEvent();
        if (open == null || open.getAction() != ClickEvent__Action.OPEN_FILE
                || !capture.vanillaDestination.getAbsolutePath().equals(open.getValue())) return message;
        // Retarget vanilla's filename link to the exact PNG we published; its
        // placeholder destination in the instance folder was never written.
        Text success = message;
        if (!capture.written.equals(capture.vanillaDestination)) {
            Text published = new LiteralText(capture.written.getName());
            published.getStyle().setUnderlined(true).setClickEvent(
                    new OpenPublished(capture.folder, capture.written));
            success = new TranslatableText("screenshot.success", published);
        }

        if (capture.receipt == null) {
            Text unavailable = new LiteralText(" [Copy unavailable]");
            unavailable.getStyle().setColor(Formatting.GRAY);
            return success.append(unavailable);
        }

        Text copy = new LiteralText("[Copy screenshot]");
        copy.getStyle().setColor(Formatting.AQUA).setUnderlined(true).setClickEvent(new CopyAction(capture.receipt));
        return success.append(" ").append(copy);
    }

    // Only the actual local F2 can select the shared directory. Preserve original pixels,
    // and let named/external captures and non-Windows F2 use vanilla's write unchanged.
    public static boolean write(RenderedImage image, String format, File file, String name) throws IOException {
        Capture capture = LOCAL.get();
        if (capture == null || capture.written != null || name != null || !"png".equals(format))
            return ImageIO.write(image, format, file);
        if (!capture.game.toPath().toAbsolutePath().normalize().resolve("screenshots").resolve(file.getName())
                .equals(file.toPath().toAbsolutePath().normalize()))
            return ImageIO.write(image, format, file);

        ScreenshotFolder folder;
        File saved = file;
        try {
            folder = capture.folders.open();
            if (folder != null) saved = folder.write(image, file.getName()).toFile();
        } catch (IOException | RuntimeException sharedUnavailable) {
            // A linked or moved .minecraft: keep the picture in this version's own folder instead of losing it.
            System.err.println("Gore: shared screenshots folder unavailable: " + sharedUnavailable.getMessage());
            folder = null;
            saved = file;
        }
        if (folder == null && !ImageIO.write(image, format, saved)) return false;
        capture.vanillaDestination = file;
        capture.written = saved;
        capture.folder = folder;
        if (image instanceof BufferedImage) {
            try {
                capture.receipt = ScreenshotImage.capture(capture.game, saved, (BufferedImage) image, folder);
            } catch (IOException | RuntimeException unavailable) {
                // A successful vanilla save stays successful, even when copying is unavailable.
            }
        }
        return true;
    }

    static ScreenshotImage.Receipt receipt(Text text) {
        if (text == null) return null;
        ClickEvent click = text.getStyle().getClickEvent();
        return click instanceof CopyAction ? ((CopyAction) click).receipt : null;
    }

    public static String copy(File game, Text hit, boolean shifted) {
        ClickEvent event = hit == null ? null : hit.getStyle().getClickEvent();
        if (event instanceof OpenPublished) {
            OpenPublished open = (OpenPublished) event;
            try {
                if (open.folder.checkedFile(open.file.getName()).equals(open.file.toPath())) return null;
            } catch (IOException | RuntimeException unavailable) {
                // Never let vanilla open a relocated or missing shared screenshot.
            }
            return shifted ? "" : "Couldn't open the saved screenshot. Its file or folder moved.";
        }
        ScreenshotImage.Receipt receipt = receipt(hit);
        if (receipt == null) return null; // ordinary chat is completely unchanged
        return shifted ? "" : ScreenshotImage.copyToClipboard(game, receipt);
    }
}
