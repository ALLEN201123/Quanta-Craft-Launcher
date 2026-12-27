package com.qcl.launcher.utils.ui;

/** Geometry in dp; no Activity references or persisted preferences. */
public final class PhoneLayout {
    private PhoneLayout() {}
    public static int columns(int height, int count) {
        return height >= 44 * count + 8 ? 1 : 2;
    }
    public static int railWidth(int columns) { return 8 + 46 * columns; }
    public static int deckWidth(int width, int suggested) {
        return Math.min(suggested, Math.max(148, Math.round(width * .29f)));
    }
    public static int avatar(int height, float fontScale) {
        int room = height - 146 - Math.round(42 * fontScale);
        return room < 36 ? 0 : Math.min(64, room);
    }
    public static boolean changed(int oldMode, int mode) {
        return oldMode != -1 && oldMode != mode;
    }
}
