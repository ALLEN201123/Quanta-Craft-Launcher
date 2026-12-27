package com.qcl.launcher.launcher.uis.main;

import java.io.File;

/** Hidden labels are not a source of truth for the icon-only rail. */
public final class GameSelection {
    private GameSelection() {}
    public static String name(String path) {
        if (path == null || path.trim().isEmpty()) return "";
        File directory = new File(path);
        return directory.isDirectory() ? directory.getName() : "";
    }
    public static String forRoot(String root, String path) {
        if (root == null || path == null) return "";
        File dir = new File(path);
        String name = dir.getName();
        return new File(root, "versions").equals(dir.getParentFile())
                && !name.isEmpty() && new File(dir, name + ".json").isFile()
                && new File(dir, name + ".jar").isFile() ? name : "";
    }
    public static boolean accepts(int expected, int current, String source, String now) {
        return expected == current && java.util.Objects.equals(source,now);
    }
}
