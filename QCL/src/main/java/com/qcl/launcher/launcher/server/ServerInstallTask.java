package com.qcl.launcher.launcher.server;

import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * ★★★★★ 1.6.6（开服功能）**服务端目录初始化** —— 把「一个裸的核心 jar」变成「能直接开服的目录」。
 *
 * <h2>它做四件事</h2>
 * <ol>
 *   <li><b>建目录结构</b>：{@code logs/} {@code world/}（服务端自己也会建，但提前建好能让
 *       「第一眼看不空」）、{@code plugins/} {@code mods/} {@code config/} {@code tmp/}；</li>
 *   <li><b>写 {@code eula.txt}</b>：<b>必须有</b>，否则服务端启动后立刻退出并打印
 *       {@code You need to agree to the EULA in order to run the server}；</li>
 *   <li><b>写默认 {@code server.properties}</b>：走 {@link ServerProperties#applyDefaultIfMissing}，
 *       <b>只补缺的键</b>，玩家改过的一个都不动；</li>
 *   <li><b>可选生成启动脚本</b>：{@code start.sh}。★ 注意它的作用有限 ——
 *       见下面「为什么脚本只是给人看的」。</li>
 * </ol>
 *
 * <h2>⚠️ 关于 {@code eula.txt} 的合规说明（必须让玩家知情）</h2>
 * <p>本类<b>不在代码里偷着把 {@code eula=true} 写进去</b>，而是要求调用方显式传
 * {@code acceptEula=true}，且调用方（界面）必须先向玩家展示「我已阅读并同意 Minecraft EULA」
 * 并拿到明确确认。这是 Minecraft EULA 的硬性要求，也是 HMCL / FCL 等启动器的一致做法。
 *
 * <h2>为什么「启动脚本」只是给人看的</h2>
 * <p>{@code start.sh} 里写的是 {@code java -Xmx2G -jar server.jar nogui}。
 * 但 <b>Android 上没有真的 {@code java} 可执行文件</b> —— QCL 的 JRE 是
 * {@code libjli.so + libjvm.so}，靠 native 的 {@code JLI_Launch} 进程内加载
 * （见 {@code VMLauncher.java} 与 {@code jre_launcher.c:109}）。
 * 所以这个脚本<b>不能</b>用来启动服务端；它的用途是：
 * <ul>
 *   <li>玩家把服务端目录拷到电脑上时，直接 {@code ./start.sh} 就能跑（省得自己写参数）；</li>
 *   <li>排错时一眼看出「按这套参数应该怎么启」，与本类生成的参数完全一致。</li>
 * </ul>
 * 真正的启动在 {@link ServerRuntime}。
 */
public final class ServerInstallTask {

    private static final String TAG = "QCL-ServerInstall";

    /** 安装阶段回调（子线程）。 */
    public interface Listener {
        /** 阶段名（中文，可直接显示）。 */
        void onStage(String stage);

        /** 完成（{@code ok=false} 时 {@code message} 是原因）。 */
        void onDone(boolean ok, String message);
    }

    private final File serverDir;
    private final String jarName;
    private int port = 25565;
    private String motd = null;
    private boolean acceptEula = false;
    /** ★ 1.6.6：是否开正版验证（false = 离线模式，任何账号都能进）。★ 1.7.1 起默认 true（只允许正版账号）。 */
    public boolean onlineMode = true;
    private boolean generateStartScript = true;
    private int maxHeapMb = 0;
    private String coreId = null;

    /**
     * @param serverDir 服务端目录（不存在会被创建）
     * @param jarName   核心 jar 文件名（应已下载到 serverDir 里）
     */
    public ServerInstallTask(String serverDir, String jarName) {
        this.serverDir = new File(serverDir == null ? "" : serverDir);
        this.jarName = jarName;
    }

    public ServerInstallTask setPort(int port) {
        this.port = port;
        return this;
    }

    public ServerInstallTask setMotd(String motd) {
        this.motd = motd;
        return this;
    }

    /**
     * 玩家已明确同意 EULA 时才传 true。
     *
     * <p>★ 见类注释里的合规说明：界面必须先让玩家勾选/确认。
     */
    public ServerInstallTask setAcceptEula(boolean accept) {
        this.acceptEula = accept;
        return this;
    }

    /**
     * ★ 1.6.6：设置正版验证开关（false = 离线模式）。
     *
     * <p>会写进 {@code server.properties} 的 {@code online-mode} 与
     * {@code enforce-secure-profile}（后者 1.19+ 才需要，一起关才真能离线进）。
     */
    public ServerInstallTask setOnlineMode(boolean onlineMode) {
        this.onlineMode = onlineMode;
        return this;
    }

    public ServerInstallTask setGenerateStartScript(boolean generate) {
        this.generateStartScript = generate;
        return this;
    }

    public ServerInstallTask setMaxHeapMb(int mb) {
        this.maxHeapMb = mb;
        return this;
    }

    /**
     * 核心类型标识（{@code "paper"} / {@code "fabric"} …）。
     *
     * <p>★ 这里用 {@code String} 而不是 {@code ServerCore} 枚举 ——
     * 枚举在另一个队友的改动里，本类不依赖它（避免编译期耦合，合并时也不用改）。
     * 目前只用于日志与脚本注释，没有业务分支。
     */
    public ServerInstallTask setCoreId(String coreId) {
        this.coreId = coreId;
        return this;
    }

    /**
     * ★ 1.6.6：MC 版本（决定要不要开 RCON）。
     *
     * <p>RCON 是 1.9pre4（2011）才进 vanilla 的；b1.7.3 / 1.6.4 / 1.7.10 这些
     * 老版本服务端没有这个功能。给它们写 {@code enable-rcon} 不会让服务端报错
     * （MC 会忽略未知键），但「停止」按钮会白试一次，日志里显示「RCON 失败」
     * 会让玩家以为坏了。
     */
    private String mcVersion = "";

    /** 设置 MC 版本（可空；空时按"支持 RCON"处理，因为现代版本占绝大多数）。 */
    public ServerInstallTask setMcVersion(String mcVersion) {
        this.mcVersion = mcVersion == null ? "" : mcVersion.trim();
        return this;
    }

    /**
     * 这个 MC 版本的服务端有 RCON 吗。
     *
     * <p>分界：1.9 起才有 {@code enable-rcon}。判断口径与
     * {@code ServerConfig.noGuiArgument} 一致 —— 用主.次版本号比。
     *
     * <p>快照 / 无法解析的形态一律返回 true（新版本占绝大多数，
     * 而且写错了只是多写一个被忽略的键）。
     */
    static boolean mcSupportsRcon(String mc) {
        if (mc == null || mc.isEmpty()) {
            return true;
        }
        // ★ 远古版本（b1.7.3 / a1.2.6 / c0.x / in- / inf-）**没有** RCON。
        //   ⚠️ 必须单独判：它们叫 "b1.7.3"，split(".") 后 parts[0]="b1"，
        //   parseInt 会抛 NumberFormatException → 落到 catch 返回 true，
        //   结果把 b1.7.3 判成"支持 RCON"（实测踩到）。
        final char c0 = mc.charAt(0);
        if (!Character.isDigit(c0)) {
            // 快照形如 24w14a —— 都是 1.14+，肯定支持；
            // 但 b/a/c 开头的是远古版，不支持。
            if (c0 == 'b' || c0 == 'a' || c0 == 'c'
                    || mc.startsWith("in-") || mc.startsWith("inf-")) {
                return false;
            }
            return true;
        }
        final String[] parts = mc.split("\\.");
        if (parts.length < 2) {
            return true;
        }
        try {
            final int major = Integer.parseInt(parts[0]);
            final int minor = Integer.parseInt(parts[1]);
            if (major != 1) {
                return true;           // 26.x 之类
            }
            return minor >= 9;         // 1.9 起有 RCON
        } catch (NumberFormatException e) {
            return true;
        }
    }

    /**
     * 执行安装。
     *
     * @return 是否成功
     */
    public boolean run(Listener listener) {
        try {
            return doRun(listener);
        } catch (Throwable t) {
            Log.e(TAG, "安装失败: " + t, t);
            if (listener != null) {
                listener.onDone(false, "安装失败: " + t);
            }
            return false;
        }
    }

    private boolean doRun(Listener listener) {
        // ① 目录
        stage(listener, "创建服务端目录…");
        if (!this.serverDir.isDirectory() && !this.serverDir.mkdirs() && !this.serverDir.isDirectory()) {
            return done(listener, false, "建不了目录: " + this.serverDir);
        }
        for (String sub : new String[]{"logs", "tmp", "plugins", "mods", "config"}) {
            File d = new File(this.serverDir, sub);
            if (!d.isDirectory()) {
                d.mkdirs();
            }
        }

        // ② 核心 jar 必须在位 —— 不在这里下载（下载是另一个队友的活）
        if (this.jarName == null || this.jarName.isEmpty()) {
            return done(listener, false, "没有指定核心 jar 文件名");
        }
        File jar = new File(this.serverDir, this.jarName);
        if (!jar.isFile() || jar.length() <= 0) {
            return done(listener, false,
                    "核心 jar 不存在或为空: " + jar.getAbsolutePath() + "（请先下载核心）");
        }

        // ③ eula.txt
        stage(listener, "写入 eula.txt…");
        if (this.acceptEula) {
            if (!writeText(new File(this.serverDir, "eula.txt"), eulaContent(true))) {
                return done(listener, false, "写 eula.txt 失败");
            }
        } else {
            // 没同意就写 false —— 让服务端自己拒绝启动并把原因打进日志，
            // 比「我们悄悄跳过」更容易让玩家看懂发生了什么。
            File eula = new File(this.serverDir, "eula.txt");
            if (!eula.isFile()) {
                writeText(eula, eulaContent(false));
            }
            return done(listener, false,
                    "还没有同意 Minecraft EULA。请先阅读 https://aka.ms/MinecraftEULA 并确认后再试。");
        }

        // ④ server.properties（只补缺的键）
        stage(listener, "写入 server.properties…");
        ServerProperties props = new ServerProperties(this.serverDir);
        props.load();
        // ★ 1.6.6：老版本 MC 没有 RCON（1.9pre4 才有），别给它写 enable-rcon ——
        //   写了不报错，但「停止」按钮会白试、日志里显示「RCON 失败」会让玩家以为坏了。
        props.setRconSupported(mcSupportsRcon(this.mcVersion));
        boolean changed = props.applyDefaultIfMissing(this.port, this.motd);
        // ★ 1.6.6：按玩家选的正版验证开关校正（建服时选的那个值）
        changed |= props.applyOnlineMode(this.onlineMode);
        if (changed && !props.saveAtomic()) {
            return done(listener, false, "写 server.properties 失败");
        }

        // ⑤ 可选：start.sh（仅供电脑上用 / 排错参考，见类注释）
        if (this.generateStartScript) {
            stage(listener, "生成启动脚本…");
            File sh = new File(this.serverDir, "start.sh");
            writeText(sh, startScript());
            try {
                sh.setExecutable(true, false);
            } catch (Throwable ignored) {
                // 部分 FUSE 挂载不允许 chmod，不影响功能
            }
        }

        return done(listener, true, "服务端目录已准备好: " + this.serverDir.getAbsolutePath());
    }

    /* =====================================================================
     *  内容生成
     * ===================================================================== */

    /**
     * {@code eula.txt} 内容。
     *
     * <p>★ 里面带着 {@code #By changing the setting below to TRUE you are indicating your
     * agreement to our EULA} 那一行 —— 这不是装饰，是服务端生成的原版文本；
     * 保留它，玩家用文本编辑器打开时能直接看到自己同意的是什么。
     */
    private static String eulaContent(boolean accepted) {
        return "#By changing the setting below to TRUE you are indicating your agreement to our EULA (https://aka.ms/MinecraftEULA).\n"
                + "#" + java.text.DateFormat.getDateTimeInstance().format(new java.util.Date()) + "\n"
                + "eula=" + (accepted ? "true" : "false") + "\n";
    }

    /**
     * {@code start.sh} 内容。
     *
     * <p>堆大小与 {@link ServerRuntime} 的默认值保持同一口径，免得两边对不上。
     */
    private String startScript() {
        int heap = this.maxHeapMb > 0 ? this.maxHeapMb : 2048;
        StringBuilder sb = new StringBuilder();
        sb.append("#!/system/bin/sh\n");
        sb.append("# QCL 生成的启动脚本 —— 仅供在电脑/终端上手动开服或参考参数。\n");
        sb.append("# Android 上没有真正的 java 可执行文件（QCL 用 libjli.so 进程内启动），\n");
        sb.append("# 所以在手机上请用 QCL 的「启动」按钮，不要执行本脚本。\n");
        if (this.coreId != null) {
            sb.append("# core: ").append(this.coreId).append('\n');
        }
        sb.append("cd \"$(dirname \"$0\")\"\n");
        sb.append("exec java -Xmx").append(heap).append("M -Xms").append(Math.max(256, heap / 2)).append("M \\\n");
        sb.append("  -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 \\\n");
        sb.append("  -Dlog4j2.formatMsgNoLookups=true \\\n");
        sb.append("  -jar ").append(this.jarName == null ? "server.jar" : this.jarName).append(" nogui\n");
        return sb.toString();
    }

    /* =====================================================================
     *  小工具
     * ===================================================================== */

    private static void stage(Listener l, String s) {
        Log.i(TAG, "[阶段] " + s);
        if (l != null) {
            try {
                l.onStage(s);
            } catch (Throwable ignored) {
                // 回调异常不影响安装
            }
        }
    }

    private static boolean done(Listener l, boolean ok, String msg) {
        Log.i(TAG, (ok ? "[完成] " : "[失败] ") + msg);
        if (l != null) {
            try {
                l.onDone(ok, msg);
            } catch (Throwable ignored) {
                // 同上
            }
        }
        return ok;
    }

    private static boolean writeText(File f, String text) {
        FileOutputStream out = null;
        try {
            File parent = f.getParentFile();
            if (parent != null && !parent.isDirectory()) {
                parent.mkdirs();
            }
            out = new FileOutputStream(f);
            out.write(text.getBytes(ServerProcess.UTF8));
            out.getFD().sync();
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "写文件失败: " + f + " " + t);
            return false;
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Throwable ignored) {
                    // 忽略
                }
            }
        }
    }

    /* =====================================================================
     *  静态便捷入口
     * ===================================================================== */

    /**
     * 一次调用完成「建目录 + eula + properties + 脚本」，同步阻塞（调用方自己放后台线程）。
     *
     * @param serverDir   服务端目录
     * @param jarName     核心 jar
     * @param acceptEula  玩家是否已明确同意 EULA
     * @return 是否成功
     */
    public static boolean prepare(String serverDir, String jarName, boolean acceptEula) {
        return new ServerInstallTask(serverDir, jarName)
                .setAcceptEula(acceptEula)
                .run(null);
    }

    /**
     * 读一份 {@code server.properties} 的键值快照（不改文件）。
     *
     * <p>给「服务器详情页」展示用；读不到返回空 Map。
     */
    public static java.util.Map<String, String> readSnapshot(String serverDir) {
        try {
            ServerProperties p = new ServerProperties(serverDir);
            p.load();
            return p.snapshot();
        } catch (Throwable t) {
            return new java.util.LinkedHashMap<>();
        }
    }

    /**
     * 列出服务端目录里「看起来像核心」的 jar（没有核心类型信息时的兜底识别）。
     *
     * <p>★ 只是兜底：真正的核心/版本识别在队友的 {@code ServerCore} 那一层。
     * 这里按「排除法」猜：排除明显是库/安装器的 jar。
     */
    public static List<String> guessCandidateJars(String serverDir) {
        List<String> out = new ArrayList<>();
        File dir = new File(serverDir);
        File[] files = dir.listFiles();
        if (files == null) {
            return out;
        }
        for (File f : files) {
            if (!f.isFile() || !f.getName().toLowerCase().endsWith(".jar")) {
                continue;
            }
            String n = f.getName().toLowerCase();
            if (n.startsWith("installer") || n.contains("-installer")
                    || n.startsWith("forge-") && n.contains("-installer")
                    || n.startsWith("minecraft_server.") && n.contains(".jar") && n.contains("installer")) {
                continue;
            }
            out.add(f.getName());
        }
        return out;
    }
}
