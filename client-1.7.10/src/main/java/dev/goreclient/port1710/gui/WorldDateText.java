package dev.goreclient.port1710.gui;

/** Newer Java versions put special spaces in localized times that the 1.7.10 font cannot draw. */
public final class WorldDateText {
    private WorldDateText() {}

    public static String plain(String text) {
        return text.replace('\u202f', ' ').replace('\u00a0', ' ').replace('\u2009', ' ');
    }
}
