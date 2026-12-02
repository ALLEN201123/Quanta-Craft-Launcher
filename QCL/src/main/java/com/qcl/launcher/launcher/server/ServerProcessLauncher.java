package com.qcl.launcher.launcher.server;

import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * ★★★★★ 1.6.6：【服务端进程启动器 —— **独立 java 进程**】。
 *
 * <h2>为什么把之前那套（{@code launchAPIInstaller}）整个推翻</h2>
 * 之前服务端走的是 {@code JREUtils.launchAPIInstaller}，那是**客户端游戏**的启动方式：
 * 它在宿主进程内调 {@code JLI_Launch} 创建 JVM，要求 {@code Activity}、
 * 要 {@code Surface}、要一堆 GL 上下文。用它跑服务端的实测后果（群友连续三份崩溃日志）：
 * <ol>
 *   <li><b>没有日志</b>：JVM 的 stdout/stderr 被 {@code redirectAndPrintJRELog}
 *       导到 logcat，不落 {@code logs/latest.log}，玩家和我们都看不到输出；</li>
 *   <li><b>拿不到退出码</b>：native 层失败不抛 Java 异常，日志停在启动检查之后；</li>
 *   <li><b>要自己造 stdin</b>：{@code Os.dup2(readEnd, 0)} 会破坏 JVM 启动环境；</li>
 *   <li><b>一个进程只能启一次</b>：装完东西就再也起不了服务端。</li>
 * </ol>
 *
 * <h2>服务端应该怎么做（照 Minexa / MineServe-Mobile 的实测实现）</h2>
 * Minexa 用的是：
 * <pre>
 *   ProcessBuilder("/system/bin/sh", "-c", "exec java ...")
 *   mcStdin = process.outputStream      // ← stdin 是天然的
 *   stdout/stderr 逐行读 → 控制台 + 日志文件
 * </pre>
 * 独立进程带来的好处，正好解决上面全部四个问题：
 * <ul>
 *   <li>stdout/stderr 是<b>真管道</b>，可以实时读、写日志文件；</li>
 *   <li>进程退出码能拿到（{@code process.waitFor()}）；</li>
 *   <li>stdin 是<b>真管道</b>，直接写 {@code stop\n} 就是优雅关服；</li>
 *   <li>服务端跑在子进程里，主进程干净，起几次都行。</li>
 * </ul>
 *
 * <h2>★ Android 上直接跑 JRE 的 bin/java 要解决三件事</h2>
 * <ol>
 *   <li><b>执行权限</b>：{@code universal/bin-<arch>.tar.xz} 解压后 {@code bin/java}
 *       未必带 {@code +x}（{@code RuntimeUtils} 里没有 chmod）。这里启动前补 {@code chmod 755}。</li>
 *   <li><b>LD_LIBRARY_PATH</b>：{@code bin/java} 要能找到同目录的 {@code libjli.so}、
 *       以及 {@code lib/<arch>/} 下的 {@code libjvm.so}。必须显式设置。</li>
 *   <li><b>JAVA_HOME / HOME / TMPDIR</b>：JRE 自己会读，缺了行为不定。</li>
 * </ol>
 *
 * <p>★ 如果 {@code bin/java} 在目标设备上确实跑不起来（部分 ROM 会拦非系统路径的可执行文件，
 * 或 JRE 的 {@code bin} 缺失），本类会**明确报错**并给出替代方案，
 * 而不是让玩家面对一个「点了没反应」的界面。
 */
public final class ServerProcessLauncher {

    private static final String TAG = "QCL-ServerProc";

    /** 进程回调。全部在读取线程里触发，调用方自己 post 回 UI。 */
    public interface Listener {
        /** 收到一行输出（stdout 与 stderr 合并）。 */
        void onLine(String line);

        /** 进程已退出。 */
        void onExit(int exitCode);

        /** 启动失败（java 不存在 / 无执行权限 / exec 失败）。 */
        void onStartFailed(String reason);
    }

    private final String javaHome;

    /**
     * ★ 1.6.7：APK 的 native library 目录（{@code .../lib/x86_64} 之类）。
     *
     * <p>JRE 的 {@code bin/java} 是 NDK 桩，依赖 {@code libc++_shared.so}，
     * 而那个 so 只存在于这里。exec 子进程不会继承应用的 native 路径，
     * 所以必须显式加进 {@code LD_LIBRARY_PATH}，否则报
     * {@code library "libc++_shared.so" not found}。
     */
    private String nativeLibraryDir;
    private final String serverDir;
    private final List<String> programArgs;

    private Process process;
    private OutputStream stdin;
    private volatile boolean running;

    /**
     * @param javaHome     JRE 目录（含 {@code bin/java}、{@code lib/}、{@code release}）
     * @param serverDir    服务端工作目录（会作为进程 cwd）
     * @param programArgs  程序参数，如 {@code ["-jar", "server.jar", "--nogui"]}
     */
    public ServerProcessLauncher(String javaHome, String serverDir, List<String> programArgs) {
        this.javaHome = javaHome;
        this.serverDir = serverDir;
        this.programArgs = programArgs == null ? new ArrayList<String>() : programArgs;
    }

    /**
     * ★ 1.6.7：设置 APK 的 native library 目录并顺手补齐缺的 so。
     *
     * <p>为什么要单独一个 setter 而不是改构造函数签名：
     * 调用方只有一个（{@code ServerHostActivity}），但改签名会连带改所有
     * 反射/测试引用；用 setter 更稳，也方便以后再加。
     *
     * <p>{@code nativeLibraryDir} 通常是 {@code context.getApplicationInfo().nativeLibraryDir}，
     * 形如 {@code /data/app/.../lib/x86_64}。
     */
    public ServerProcessLauncher setNativeLibraryDir(String dir) {
        this.nativeLibraryDir = dir;
        // 顺手把 bin/java 依赖的 so 复制进 JRE/lib，双保险：
        // 即使 LD_LIBRARY_PATH 因 ROM 限制没生效，也能从 JRE/lib 找到。
        try {
            ensureJreSharedLibs(dir);
        } catch (Throwable t) {
            Log.w(TAG, "复制共享库失败: " + t);
        }
        return this;
    }

    /**
     * ★ 1.6.7：把 JRE 的 {@code bin/java} 依赖、但 JRE 包里没有的 so 从 APK lib 目录补进来。
     *
     * <p>实测缺的是 {@code libc++_shared.so}（NDK 启动器桩链接它）。
     * 只补它一个就够 —— 其它 so（libjli / libjvm）JRE 包里自带。
     */
    private void ensureJreSharedLibs(String nativeLibDir) {
        if (nativeLibDir == null || nativeLibDir.isEmpty()) {
            return;
        }
        final File libDir = new File(new File(this.javaHome, "lib"), archDirName());
        final File libDirFlat = new File(this.javaHome, "lib");
        final String[] wanted = {"libc++_shared.so"};
        for (String name : wanted) {
            final File src = new File(nativeLibDir, name);
            if (!src.isFile()) {
                continue;
            }
            for (File dstDir : new File[]{libDir, libDirFlat}) {
                if (!dstDir.isDirectory()) {
                    //noinspection ResultOfMethodCallIgnored
                    dstDir.mkdirs();
                }
                final File dst = new File(dstDir, name);
                try {
                    if (dst.isFile() && dst.length() == src.length()) {
                        // 已存在且大小一致，跳过
                    } else {
                        copyFile(src, dst);
                    }
                    //noinspection ResultOfMethodCallIgnored
                    dst.setReadable(true, false);
                    //noinspection ResultOfMethodCallIgnored
                    dst.setExecutable(true, false);
                } catch (Throwable t) {
                    Log.w(TAG, "复制 " + name + " 到 " + dstDir + " 失败: " + t);
                }
            }
        }
    }

    private static void copyFile(File src, File dst) throws java.io.IOException {
        java.io.InputStream in = null;
        java.io.OutputStream out = null;
        try {
            in = new java.io.FileInputStream(src);
            out = new java.io.FileOutputStream(dst);
            final byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            out.flush();
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
            if (out != null) {
                try {
                    out.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    // ---------------------------------------------------------------- 预检

    /**
     * 启动前预检：确认 {@code bin/java} 存在且可执行。
     *
     * @return null 表示通过；否则返回给人看的原因
     */

    /**
     * ★ 1.6.6：找 Android 版 JNA 原生库目录。
     *
     * <p>服务端 jar 里自带的是桌面版（linux-x86-64，依赖 glibc 的 libc.so.6），
     * Android 用 bionic 没有这个 so，必然 {@code UnsatisfiedLinkError}，
     * 连带 oshi 初始化失败吐一大片堆栈。
     *
     * <p>QCL 的 assets 里本来就有 Android 版 libjnidispatch.so，
     * 运行时安装（RuntimeInstallActivity 的 "jna" spec）会把它解到
     * {@code <app_runtime>/pojav/jna} 下。这里按 ABI 逐层找：
     * <pre>
     *   pojav/jna/                      ← 直接平铺（某些版本）
     *   pojav/jna/&lt;abi&gt;/               ← 按 ABI 分目录
     *   pojav/jna/natives/&lt;abi&gt;/
     * </pre>
     *
     * @return 含 libjnidispatch.so 的目录；找不到返回 null（保持原行为）
     */
    private static File findAndroidJnaDir() {
        final String abi;
        try {
            abi = archDirName();
        } catch (Throwable t) {
            return null;
        }
        final File base;
        try {
            base = new File(com.qcl.launcher.manifest.AppManifest.POJAV_LIB_DIR, "jna");
        } catch (Throwable t) {
            return null;
        }
        final File[] cands = {
                base,
                new File(base, abi),
                new File(new File(base, "natives"), abi)
        };
        for (File d : cands) {
            try {
                if (d.isDirectory() && new File(d, "libjnidispatch.so").isFile()) {
                    return d;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    public String preflight() {
        final File jre = new File(this.javaHome);
        if (!jre.isDirectory()) {
            return "JRE 目录不存在：" + this.javaHome;
        }
        final File java = new File(jre, "bin/java");
        if (!java.isFile()) {
            // 有的 JRE 包把 java 放在 lib/jli 或 bin/java.bin，逐一看
            final String[] alts = {"bin/java", "lib/jli/java", "bin/java.bin"};
            for (String a : alts) {
                if (new File(jre, a).isFile()) {
                    return null;
                }
            }
            return "JRE 里没有 bin/java（目录可能不完整，请重新安装运行环境）";
        }
        if (!java.canExecute()) {
            // 不直接失败 —— 下面会尝试 chmod，这里只提示
            Log.w(TAG, "bin/java 当前没有执行权限，将尝试 chmod 755");
        }
        final File dir = new File(this.serverDir);
        if (!dir.isDirectory()) {
            return "服务端目录不存在：" + this.serverDir;
        }
        return null;
    }

    /**
     * 给 {@code bin/} 下所有文件补执行权限。
     *
     * <p>★ 为什么需要：QCL 的 JRE 是 {@code universal.tar.xz + bin-<arch>.tar.xz} 解压出来的，
     * 而 {@code RuntimeUtils.uncompressTarXz} 只写文件内容、**不恢复 tar 里的权限位**
     * （Android 的 Java 层解压常见行为）。所以 {@code bin/java} 落地后多半是 644，
     * 直接 {@code ProcessBuilder} 会 {@code Permission denied}。
     *
     * <p>用 {@code chmod} 命令而不是 {@code File.setExecutable}：后者在部分 ROM 上
     * 对「非应用私有目录」无效，而 chmod 是 shell 层的，更可靠。两样都做，互为兜底。
     *
     * @return 是否至少一种方式成功
     */
    public boolean ensureExecutable() {
        final File bin = new File(this.javaHome, "bin");
        if (!bin.isDirectory()) {
            return false;
        }
        final File java = new File(bin, "java");
        // ★ 1.6.7：不要「已经是可执行就直接 return true」——
        //   实测出现过 bin/java 有 +x 但**其它 bin 下的桩**没有的情况，
        //   一律补一遍更稳（幂等，代价只是一次 chmod）。
        if (java.isFile() && java.canExecute() && countNonExecutable(bin) == 0) {
            return true;
        }
        // ① Java 层方式
        boolean ok = false;
        try {
            ok = java.setExecutable(true, false);
        } catch (Throwable ignored) {
        }
        // ② shell 方式（更可靠）
        try {
            final Process p = new ProcessBuilder("/system/bin/sh", "-c",
                    "chmod -R 755 '" + bin.getAbsolutePath() + "'").start();
            p.waitFor();
            ok = java.canExecute();
        } catch (Throwable t) {
            Log.w(TAG, "chmod 失败: " + t);
        }
        return ok;
    }

    /** ★ 1.6.7：统计 bin 目录下缺执行位的普通文件个数。 */
    private static int countNonExecutable(File dir) {
        final File[] fs = dir.listFiles();
        if (fs == null) {
            return 0;
        }
        int n = 0;
        for (File f : fs) {
            if (f.isFile() && !f.canExecute()) {
                n++;
            }
        }
        return n;
    }

    // ---------------------------------------------------------------- 启动

    /**
     * 启动服务端进程。
     *
     * <p>★ 用 {@code /system/bin/sh -c "exec <java> <args>"} 而不是直接
     * {@code ProcessBuilder(java, args)}：Android 上直接执行应用私有目录里的 ELF
     * 会遇到 namespace / linker 限制，套一层 shell 能让 {@code LD_LIBRARY_PATH}
     * 正常生效（Minexa 也是这么做的）。
     *
     * @param listener 回调
     * @return 是否成功启动
     */
    public boolean start(Listener listener) {
        final String err = preflight();
        if (err != null) {
            if (listener != null) {
                listener.onStartFailed(err);
            }
            return false;
        }
        ensureExecutable();

        final File javaBin = new File(this.javaHome, "bin/java");
        final File tmpForJvm = new File(this.serverDir, "tmp");
        if (!tmpForJvm.isDirectory()) {
            //noinspection ResultOfMethodCallIgnored
            tmpForJvm.mkdirs();
        }

        final StringBuilder cmd = new StringBuilder();
        cmd.append("exec '").append(javaBin.getAbsolutePath()).append("'");
        // ★ 1.6.6：JNA / oshi 认的是 JVM 属性，不是 TMPDIR 环境变量。
        //   不加这条，MC 服务端会在 main 里就因 /tmp 不存在而退出。
        //   注意这个必须在 -jar 之前（JVM 只解析第一个非选项参数之前的 -D）。
        cmd.append(" '-Djava.io.tmpdir=").append(tmpForJvm.getAbsolutePath()).append("'");

        // ★ 1.6.6 修「启动时刷满 JNA / oshi 抛错堆栈」：
        //
        //   现象：每次启动服务端都先吐几屏
        //     UnsatisfiedLinkError: /.../libjnidispatch.so: dlopen failed:
        //     library "libc.so.6" not found
        //     NoClassDefFoundError: Could not initialize class com.sun.jna.Native
        //     at oshi.hardware.platform.linux.LinuxCentralProcessor...
        //   然后才 [Server thread/INFO]: Done (0.5s)! 正常启动。
        //
        //   根因：服务端 jar 里带的是**桌面版** JNA（linux-x86-64，连 glibc）。
        //   Android 用 bionic，没有 libc.so.6，所以必然加载失败。
        //   MC 服务端只是在 oshi 里读 CPU/内存信息做日志，这一步失败不影响开服，
        //   所以最终仍能 Done —— 但那堆堆栈把真正有用的日志全盖住了。
        //
        //   QCL 的 assets 里本来就带了 **Android 版** libjnidispatch.so
        //   （app_runtime/jna/<ver>/natives/<abi>/），运行时安装会落到
        //   pojav/jna 下。把它指给 JNA 就能走 Android 版，堆栈彻底消失。
        final File jnaDir = findAndroidJnaDir();
        if (jnaDir != null) {
            cmd.append(" '-Djna.boot.library.path=").append(jnaDir.getAbsolutePath()).append("'");
            // 顺带关掉「找不到就退回 jar 内桌面版」的兜底，免得又踩同一个坑
            cmd.append(" '-Djna.nounpack=true'");
        }
        for (String a : this.programArgs) {
            cmd.append(" '").append(a.replace("'", "'\\''")).append("'");
        }

        final ProcessBuilder pb = new ProcessBuilder("/system/bin/sh", "-c", cmd.toString());
        // ★ cwd 设成服务端目录：MC 用相对路径找 server.properties / world / logs
        pb.directory(new File(this.serverDir));
        // ★ stderr 合并进 stdout：MC 的错误也走同一个流，玩家看控制台不会漏
        pb.redirectErrorStream(true);

        // ★★★ 环境变量：这三组缺一不可
        final Map<String, String> env = pb.environment();
        env.put("JAVA_HOME", this.javaHome);
        env.put("HOME", this.serverDir);
        // ★ 1.6.6 修「JNA temporary directory '/tmp' does not exist」：
        //   原来只设 TMPDIR 环境变量，但 **JNA 读的是 JVM 属性 java.io.tmpdir**，
        //   它不会从 TMPDIR 继承，缺省就落到 Linux 默认的 /tmp ——
        //   而 Android 根本没有 /tmp，于是：
        //     UnsatisfiedLinkError: Failed to create temporary file for
        //     /com/sun/jna/linux-x86-64/libjnidispatch.so
        //   → oshi / JNA 初始化失败 → MC 服务端启动即报错退出。
        //
        //   要在服务端目录下建一个 tmp/ 并**显式**传给 JVM（见 start() 拼参数处）。
        final File tmpDir = new File(this.serverDir, "tmp");
        if (!tmpDir.isDirectory()) {
            //noinspection ResultOfMethodCallIgnored
            tmpDir.mkdirs();
        }
        env.put("TMPDIR", tmpDir.getAbsolutePath());
        env.put("TMP", tmpDir.getAbsolutePath());
        env.put("TEMP", tmpDir.getAbsolutePath());
        // LD_LIBRARY_PATH：bin 目录 + lib/<arch>（libjvm.so 在这）
        final String arch = archDirName();
        final String ld = new File(this.javaHome, "bin").getAbsolutePath()
                + ":" + new File(this.javaHome, "lib/" + arch).getAbsolutePath()
                + ":" + new File(this.javaHome, "lib").getAbsolutePath();
        final String oldLd = env.get("LD_LIBRARY_PATH");
        final StringBuilder ldBuf = new StringBuilder(ld);
        // ★★★★★ 1.6.7 修「服务端退出码 126 / Permission denied / libc++_shared.so not found」：
        //
        //   现象（真机日志）：
        //     /system/bin/sh: .../JRE25/bin/java: Permission denied
        //     服务端退出码 = 126
        //   chmod 755 之后再试，变成：
        //     CANNOT LINK EXECUTABLE ".../bin/java":
        //     library "libc++_shared.so" not found: needed by main executable
        //
        //   根因：JRE 里的 bin/java 是 **NDK 编译的启动器桩**（7048 字节，ELF shared object），
        //   它链接了 libc++_shared.so。这个 so 不在 JRE 目录里，而在 **APK 的 lib/<abi>/**
        //   （由 Android 安装时解出）。
        //
        //   进程内 JVM 时由 Android 的 classloader 自动带上，但 exec 子进程是**全新进程**，
        //   不会继承应用的 native library 路径 ⇒ 必须显式塞进 LD_LIBRARY_PATH。
        final String nativeLibDir = this.nativeLibraryDir;
        if (nativeLibDir != null && !nativeLibDir.isEmpty()) {
            ldBuf.append(":").append(nativeLibDir);
        }
        // ★ Android 版 JNA 目录也并进搜索路径（与上面的 -Djna.boot.library.path 双保险）
        final File jnaForLd = findAndroidJnaDir();
        if (jnaForLd != null) {
            ldBuf.append(":").append(jnaForLd.getAbsolutePath());
        }
        if (oldLd != null && !oldLd.isEmpty()) {
            ldBuf.append(":").append(oldLd);
        }
        env.put("LD_LIBRARY_PATH", ldBuf.toString());

        try {
            this.process = pb.start();
            this.stdin = this.process.getOutputStream();
            this.running = true;
        } catch (Throwable t) {
            Log.e(TAG, "启动失败", t);
            if (listener != null) {
                listener.onStartFailed("启动进程失败：" + t.getMessage()
                        + "\n（如果提示 Permission denied，说明该 ROM 禁止执行应用私有目录里的文件）");
            }
            return false;
        }

        // 输出读取线程
        new Thread(new Runnable() {
            @Override
            public void run() {
                BufferedReader reader = null;
                try {
                    final InputStream in = process.getInputStream();
                    reader = new BufferedReader(new InputStreamReader(in, "UTF-8"));
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (listener != null) {
                            listener.onLine(line);
                        }
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "读输出结束: " + t);
                } finally {
                    if (reader != null) {
                        try { reader.close(); } catch (Throwable ignored) {}
                    }
                }
            }
        }, "qcl-server-stdout").start();

        // 退出等待线程
        new Thread(new Runnable() {
            @Override
            public void run() {
                int code = -1;
                try {
                    code = process.waitFor();
                } catch (Throwable ignored) {
                }
                running = false;
                if (listener != null) {
                    listener.onExit(code);
                }
            }
        }, "qcl-server-wait").start();

        return true;
    }

    // ---------------------------------------------------------------- 交互

    /**
     * 往服务端 stdin 写一行（例如 {@code stop}）。
     *
     * <p>★ 独立进程的核心优势就在这：{@code process.getOutputStream()}
     * 就是子进程的 stdin，写 {@code stop\n} 等价于在终端敲回车 ——
     * MC 的 {@code ServerConsoleHandler} 会读到并走正常存档关服流程。
     *
     * @return 是否写入成功
     */
    public boolean sendLine(String line) {
        if (!this.running || this.stdin == null) {
            return false;
        }
        try {
            this.stdin.write((line + "\n").getBytes("UTF-8"));
            this.stdin.flush();
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "写 stdin 失败: " + t);
            return false;
        }
    }

    /** 进程是否在跑。 */
    public boolean isRunning() {
        return this.running && this.process != null && this.process.isAlive();
    }

    /**
     * 强制结束（用户明确点「强制停止」时才用）。
     *
     * <p>★ 默认停止请先 {@link #sendLine(String) sendLine("stop")} 并等它自己退，
     * 强行 kill 会丢存档。
     */
    public void forceStop() {
        try {
            if (this.process != null) {
                this.process.destroy();
            }
        } catch (Throwable ignored) {
        }
        this.running = false;
    }

    private static String archDirName() {
        // 与 JREUtils.getJavaArchName 一致
        final String a = System.getProperty("os.arch", "").toLowerCase(java.util.Locale.ROOT);
        if (a.contains("aarch64") || a.contains("arm64")) {
            return "aarch64";
        }
        if (a.contains("arm")) {
            return "arm";
        }
        if (a.contains("x86_64") || a.contains("amd64")) {
            return "amd64";
        }
        if (a.contains("x86") || a.contains("i386") || a.contains("i686")) {
            return "i386";
        }
        return "aarch64";
    }
}
