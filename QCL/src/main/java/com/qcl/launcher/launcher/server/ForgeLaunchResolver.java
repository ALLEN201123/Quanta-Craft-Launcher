package com.qcl.launcher.launcher.server;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * ★ 1.6.6：【Forge / NeoForge 安装后启动方式推导】。
 *
 * <p>Forge 和 NeoForge 都不是「下个 jar 就能跑」，必须先跑一遍
 * {@code java -jar installer.jar --installServer} 生成 {@code libraries/} 与
 * 启动参数文件。<b>而安装完之后怎么启动，按 MC 版本分成 5 代</b>，
 * 判错了就是「装了但起不来」。
 *
 * <h2>5 代（来自实测：1.7.10 / 1.12.2 / 1.13.2 / 1.14.4 / 1.15.2 / 1.16.5 /
 * 1.17.1 / 1.21.4 全部装完并启动成功）</h2>
 * <table>
 *   <tr><th>代</th><th>MC</th><th>根目录产物</th><th>启动</th></tr>
 *   <tr><td>①</td><td>1.7.10</td><td>{@code {ver}-universal.jar}</td>
 *       <td>{@code -jar xxx-universal.jar}</td></tr>
 *   <tr><td>②</td><td>1.12.2</td><td>{@code {mc}-{fv}.jar}（launcher）</td>
 *       <td>{@code -jar xxx.jar}</td></tr>
 *   <tr><td>③</td><td>1.13.2 ~ 1.16.5</td><td>{@code {mc}-{fv}.jar}
 *       （只有 182~213 KB 的启动器，靠 MANIFEST 的 Class-Path 串 libraries）</td>
 *       <td>{@code -jar xxx.jar}</td></tr>
 *   <tr><td>④</td><td>1.17.1 / 1.18.2</td><td><b>根目录没有 jar</b>，
 *       只有 {@code run.sh} / {@code user_jvm_args.txt}</td>
 *       <td>{@code @libraries/.../unix_args.txt}</td></tr>
 *   <tr><td>⑤</td><td>1.19 ~ 1.21.x</td><td>{@code -shim.jar}（16 KB）+
 *       {@code unix_args.txt}（里面其实只有一行 {@code -jar shim.jar}）</td>
 *       <td>{@code @libraries/.../unix_args.txt}</td></tr>
 * </table>
 *
 * <h2>★ 判据不是「版本号 ≥ 1.13」</h2>
 * 那是错的 —— 1.13~1.16 依然是直接 {@code -jar}。真正稳的判据是
 * <b>{@code libraries/net/{minecraftforge|neoforged}/.../{mavenDir}/unix_args.txt}
 * 是否存在</b>：
 * <ul>
 *   <li>存在 → 必须用 {@code @unix_args.txt}（根目录没有可 {@code -jar} 的东西）</li>
 *   <li>不存在 → 直接 {@code -jar} 根目录那个 jar</li>
 * </ul>
 * 实测分界：1.16.5 <b>没有</b>，1.17.1 <b>有</b>。
 *
 * <p>所以本类**优先用「文件是否存在」判**，版本号只作为「安装前预估」的兜底。
 * 安装前的 {@link #predictNeedsArgsFile} 会照版本号猜，安装后的
 * {@link #resolveLaunch} 一律以磁盘为准。
 */
public final class ForgeLaunchResolver {

    private ForgeLaunchResolver() {
    }

    /**
     * 安装完成后，解析该怎么启动。
     *
     * <p><b>以磁盘为准</b>：先找 {@code unix_args.txt} / {@code win_args.txt}，
     * 有就用 {@code @文件}；没有就找根目录下最大的那个 forge/neoforge jar 走 {@code -jar}。
     *
     * <p>★ 为什么找「最大的 jar」而不是按名字拼：
     * ① 代叫 {@code {ver}-universal.jar}、②③ 代叫 {@code {mc}-{fv}.jar}、
     * ⑤ 代叫 {@code {ver}-shim.jar}，三套命名都不同；而「最大的 jar」在四种形态下
     * 都指向正确的那个（universal 是最大的、launcher 是唯一的大 jar、shim 只有 16 KB
     * 但那时已走 args.txt 分支不会到这里）。
     *
     * @param serverDir      服务端目录（已跑完安装器）
     * @param isNeoForge     true = NeoForge（libraries 路径不同）
     * @param mcVersion      MC 版本（仅用于日志与兜底）
     * @param coreVersion    Forge/NeoForge 版本（同理）
     * @return 启动参数（不含 java 可执行名）；解析不出时返回 null
     */
    public static List<String> resolveLaunch(File serverDir, boolean isNeoForge,
                                             String mcVersion, String coreVersion) {
        if (serverDir == null || !serverDir.isDirectory()) {
            return null;
        }

        // ① 先找 args 文件（④⑤ 代）
        final File argsFile = findArgsFile(serverDir, isNeoForge);
        if (argsFile != null) {
            // ★ 用相对路径：服务端目录就是 JVM 的工作目录（chdir 过去了），
            //   写绝对路径在手机上会遇到路径含空格/中文时的引号问题。
            final String rel = relativize(serverDir, argsFile);
            final List<String> args = new ArrayList<String>();
            args.add("@" + rel);
            args.add(ServerConfig.noGuiArgument(mcVersion));
            return args;
        }

        // ② 没有 args 文件 → 找可启动的 jar（①②③ 代）
        //   ★ 用 Main-Class 白名单判，不按文件名/大小猜（见 findLegacyForgeServerJar）
        File jar = findLegacyForgeServerJar(serverDir);
        if (jar == null) {
            // 兜底：万一 Main-Class 判据不适用（比如某版本入口不认识），
            //   退回「根目录最大的 jar」——至少给玩家一个能试的东西。
            jar = biggestRootJar(serverDir);
        }
        if (jar == null) {
            return null;
        }
        final List<String> args = new ArrayList<String>();
        args.add("-jar");
        // ★ 用相对路径：JVM 的工作目录已被 chdir 到服务端目录，
        //   用相对名能避免「绝对路径含空格/中文」时的引号问题。
        args.add(relativize(serverDir, jar));
        args.add(ServerConfig.noGuiArgument(mcVersion));
        return args;
    }

    /**
     * 找 Forge/NeoForge 的 args 文件。
     *
     * <p>★ <b>递归整棵 {@code libraries} 树</b>，而不是只查固定三层路径。
     * 这照的是 Minexa（MineServe Mobile）的实测做法：
     * <pre>
     *   NeoForge: File(serverDir, "libraries/net/neoforged/neoforge")
     *               .walkTopDown().firstOrNull { it.name == "unix_args.txt" }
     *   Forge:    serverDir.walkTopDown().firstOrNull { it.name == "unix_args.txt" }
     * </pre>
     * 之所以不能写死层级：NeoForge 1.20.1 那批把坐标放在 {@code neoforged/forge}，
     * 21.x 起放到 {@code neoforged/neoforge}；Forge 的历史目录名更是有 3 种形态
     * （见 {@code ServerCoreDownload.forgeMavenPaths}）。递归查找一次解决所有形态。
     *
     * <p>★ 优先 {@code unix_args.txt}：Android 是 Linux 语义，unix 版用
     * {@code :} 分隔 classpath；win 版用 {@code ;}，在我们的 JVM 上会把整串当一个路径。
     */
    public static File findArgsFile(File serverDir, boolean isNeoForge) {
        if (serverDir == null || !serverDir.isDirectory()) {
            return null;
        }
        // ① 先在 libraries 里递归找（快，通常是这里）
        final File libs = new File(serverDir, "libraries");
        File hit = walkForArgs(libs);
        if (hit != null) {
            return hit;
        }
        // ② 兜底：整目录递归（玩家可能把 libraries 拷到别处）
        return walkForArgs(serverDir);
    }

    /** 深度优先找 {@code unix_args.txt}（优先）或 {@code win_args.txt}。 */
    private static File walkForArgs(File root) {
        if (root == null || !root.isDirectory()) {
            return null;
        }
        File winFallback = null;
        // 用显式栈避免深目录爆栈（libraries 下可能有几千个目录）
        final java.util.ArrayDeque<File> stack = new java.util.ArrayDeque<File>();
        stack.push(root);
        int guard = 0;
        while (!stack.isEmpty() && guard++ < 20000) {
            final File dir = stack.pop();
            final File[] children = dir.listFiles();
            if (children == null) {
                continue;
            }
            for (File f : children) {
                if (f == null) {
                    continue;
                }
                if (f.isDirectory()) {
                    stack.push(f);
                    continue;
                }
                final String name = f.getName();
                if ("unix_args.txt".equals(name)) {
                    return f;          // 找到就立刻返回，不用继续
                }
                if ("win_args.txt".equals(name) && winFallback == null) {
                    winFallback = f;
                }
            }
        }
        return winFallback;
    }

    /** 根目录下体积最大的 jar（排除明显不是核心的）。 */
    static File biggestRootJar(File serverDir) {
        final File[] files = serverDir.listFiles();
        if (files == null) {
            return null;
        }
        File best = null;
        for (File f : files) {
            if (f == null || !f.isFile()) {
                continue;
            }
            final String name = f.getName().toLowerCase(java.util.Locale.ROOT);
            if (!name.endsWith(".jar")) {
                continue;
            }
            // 排除安装器本身和明显无关的
            if (name.contains("installer")) {
                continue;
            }
            if (best == null || f.length() > best.length()) {
                best = f;
            }
        }
        return best;
    }

    /**
     * 找<b>旧版 Forge</b>（1.12 ~ 1.16）可启动的 jar。
     *
     * <p>★ 判据照 Minexa 的设备实测：<b>读 jar 的 {@code Main-Class} 白名单</b>，
     * 而不是按文件名猜。可启动入口按版本分四类：
     * <pre>
     *   1.12-  universal          → fml.relauncher.ServerLaunchWrapper
     *   1.13~1.16 forge-*-server  → fml.loading.FMLServerTweaker（也有无 Main-Class 的变体）
     *   1.16   顶层 wrapper       → net.minecraftforge.installer.ServerLaunchWrapper（与安装器同包，不能按包名误判）
     *   1.16.5(36.x) 顶层 launcher → net.minecraftforge.server.ServerMain
     * </pre>
     * 安装器本身的入口是 {@code SimpleInstaller} —— 见到就<b>排除</b>。
     *
     * <p>★ 搜索范围照 Minexa：根目录 + {@code libraries/net/minecraftforge/forge/**}
     * 两处都找（1.12~1.16 的安装器有时把可启动 jar 留在 libraries 里）。
     *
     * @return 最可能可启动的 jar；找不到返回 null
     */
    static File findLegacyForgeServerJar(File serverDir) {
        if (serverDir == null || !serverDir.isDirectory()) {
            return null;
        }
        File best = null;
        long bestTime = -1L;

        // ① 根目录
        final File[] top = serverDir.listFiles();
        if (top != null) {
            for (File f : top) {
                if (isLaunchableForgeJar(f)) {
                    final long t = f.lastModified();
                    if (t > bestTime) {
                        bestTime = t;
                        best = f;
                    }
                }
            }
        }

        // ② libraries/net/minecraftforge/forge/** 递归
        final File forgeLibs = new File(serverDir,
                "libraries" + File.separator + "net" + File.separator
                        + "minecraftforge" + File.separator + "forge");
        if (forgeLibs.isDirectory()) {
            final java.util.ArrayDeque<File> stack = new java.util.ArrayDeque<File>();
            stack.push(forgeLibs);
            int guard = 0;
            while (!stack.isEmpty() && guard++ < 10000) {
                final File dir = stack.pop();
                final File[] children = dir.listFiles();
                if (children == null) {
                    continue;
                }
                for (File f : children) {
                    if (f == null) {
                        continue;
                    }
                    if (f.isDirectory()) {
                        stack.push(f);
                        continue;
                    }
                    if (isLaunchableForgeJar(f)) {
                        final long t = f.lastModified();
                        if (t > bestTime) {
                            bestTime = t;
                            best = f;
                        }
                    }
                }
            }
        }
        return best;
    }

    /**
     * 这个 jar 是不是「可启动的 Forge 服务端 jar」。
     *
     * <p>读 {@code META-INF/MANIFEST.MF} 的 {@code Main-Class}，命中白名单才算。
     * 读不出来（不是 jar / 无 MANIFEST）一律 false。
     *
     * <p>★ 用 {@code java.util.jar.JarFile} 读：Android 上是有的，
     * 而且比手动解压 zip 稳（自动处理 manifest 的续行折叠）。
     */
    static boolean isLaunchableForgeJar(File f) {
        if (f == null || !f.isFile()) {
            return false;
        }
        final String name = f.getName().toLowerCase(java.util.Locale.ROOT);
        if (!name.endsWith(".jar") || !name.startsWith("forge-")) {
            return false;
        }
        java.util.jar.JarFile jar = null;
        try {
            jar = new java.util.jar.JarFile(f);
            final java.util.jar.Manifest mf = jar.getManifest();
            if (mf == null) {
                return false;
            }
            final String main = mf.getMainAttributes().getValue("Main-Class");
            if (main == null || main.isEmpty()) {
                return false;
            }
            // 安装器 → 排除
            if (main.contains("SimpleInstaller")) {
                return false;
            }
            return main.contains("ServerLaunchWrapper")
                    || main.contains("FMLServerTweaker")
                    || main.contains("net.minecraftforge.server.ServerMain");
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (jar != null) {
                try {
                    jar.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /**
     * 安装<b>前</b>预估：这个 Forge 版本装完后要不要 {@code @args.txt}。
     *
     * <p>只用于「提前告诉玩家会不会多一步」之类的提示，
     * <b>实际启动一律走 {@link #resolveLaunch}（看磁盘）</b>。
     *
     * <p>分界依据实测：1.16.5 及以前没有 args 文件，1.17.1 起有。
     *
     * @return true = 需要 args 文件（④⑤ 代）
     */
    public static boolean predictNeedsArgsFile(String mcVersion) {
        final int[] v = parseMc(mcVersion);
        if (v == null) {
            // 解析不了就保守认为「需要」—— 需要的那次会去找 args 文件，
            // 找不到再退回 -jar，两种都能兜住。
            return true;
        }
        // 1.x.y：x >= 17 → 需要
        if (v[0] != 1) {
            return true;   // 26.x 之类的新命名，一律按「需要」处理
        }
        return v[1] >= 17;
    }

    /** 解析 {@code 1.16.5} → {1,16,5}；失败返回 null。 */
    private static int[] parseMc(String mc) {
        if (mc == null || mc.isEmpty()) {
            return null;
        }
        final String[] parts = mc.split("\\.");
        if (parts.length < 2) {
            return null;
        }
        try {
            final int major = Integer.parseInt(parts[0]);
            final int minor = Integer.parseInt(parts[1]);
            final int patch = parts.length >= 3 ? Integer.parseInt(parts[2]) : 0;
            return new int[]{major, minor, patch};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 把绝对路径转成相对 serverDir 的路径，统一用 / 分隔（Java 能认）。 */
    private static String relativize(File base, File target) {
        try {
            final String b = base.getAbsolutePath();
            final String t = target.getAbsolutePath();
            if (t.startsWith(b)) {
                String rel = t.substring(b.length());
                while (rel.startsWith(File.separator) || rel.startsWith("/")) {
                    rel = rel.substring(1);
                }
                return rel.replace(File.separatorChar, '/');
            }
        } catch (Throwable ignored) {
        }
        // 兜底：返回绝对路径（含空格时由调用方的命令行引号处理）
        return target.getAbsolutePath().replace(File.separatorChar, '/');
    }

    /** 调试用：描述当前判定结果。 */
    public static String describe(File serverDir, boolean isNeoForge) {
        final List<String> args = resolveLaunch(serverDir, isNeoForge, "", "");
        return args == null ? "无法推导启动方式（缺少 jar 与 args 文件）"
                : "启动参数: " + args.toString();
    }
}
