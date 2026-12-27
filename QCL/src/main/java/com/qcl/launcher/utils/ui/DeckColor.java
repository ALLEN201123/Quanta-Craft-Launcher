package com.qcl.launcher.utils.ui;

/** Keep supplied hues, darkening the launch surface only until white type is readable. */
public final class DeckColor {
    private DeckColor() {}
    private static double channel(int n) {
        double v=(n & 255)/255.0;
        return v<=.04045 ? v/12.92 : Math.pow((v+.055)/1.055,2.4);
    }
    public static double luminance(int color) {
        return .2126*channel(color>>>16) + .7152*channel(color>>>8) + .0722*channel(color);
    }
    public static int deep(int color) {
        return 0xff000000 | (((color>>16)&255)*86/100 << 16)
            | (((color>>8)&255)*86/100 << 8) | ((color&255)*86/100);
    }
    public static int launch(int color) {
        color |= 0xff000000;
        while (luminance(color) > .183) color=deep(color);
        return color;
    }
}
