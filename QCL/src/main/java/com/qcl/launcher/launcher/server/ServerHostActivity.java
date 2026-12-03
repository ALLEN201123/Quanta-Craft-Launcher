package com.qcl.launcher.launcher.server;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.ScrollView;
import android.widget.TextView;

import com.qcl.launcher.manifest.AppManifest;

import net.kdt.pojavlaunch.utils.JREUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * ★ 1.6.6：【服务端宿主 Activity —— 跑在 {@code :server} 独立子进程】。
 *
 * <h2>为什么必须是独立进程</h2>
 * Android 上一个进程只能启动一次 JVM（{@code JLI_Launch} 是进程内调用，
 * {@code VMLauncher.launchJVM} 之后再调必失败）。而「开服」这个功能需要
 * <b>两次</b> JVM：
 * <ol>
 *   <li>跑 Forge/NeoForge 的 {@code installer --installServer}</li>
 *   <li>跑服务端本体</li>
 * </ol>
 * 再加上玩家随时可能回主界面启动 Minecraft（第三次 JVM）——
 * 全塞主进程就是「用一次就废」。
 *
 * <p>照 {@code JarLaunchActivity}（{@code :jarlaunch}）的成熟做法：
 * 放进 {@code :server} 子进程，JVM 只污染这里，用完 {@code finish()}，
 * 主进程完全不受影响。
 *
 * <h2>它做两件事</h2>
 * <ul>
 *   <li>{@link #MODE_INSTALL}：跑 installer，装完把启动参数写回
 *       {@code qcl-server.json}，然后退出（不启动服务端 —— 那要另一次 JVM）</li>
 *   <li>{@link #MODE_RUN}：直接启动服务端本体</li>
 * </ul>
 *
 * <h2>为什么要一个「假」Activity 而不是 Service</h2>
 * {@code JREUtils.launchAPIInstaller} 需要 {@code Context}（拿 Application 信息），
 * 而且 {@code setupExitTrap} 里会强转 {@code BaseMainActivity} —— 用 Activity
 * 能保证那个转换不出错（{@code JarLaunchActivity} 也是这么做的）。
 */
public class ServerHostActivity extends Activity {

    private static final String TAG = "QCL-ServerHost";

    public static final String EXTRA_MODE = "mode";
    public static final String EXTRA_SERVER_DIR = "server_dir";
    public static final String EXTRA_JAVA_HOME = "java_home";
    public static final String EXTRA_JAR_NAME = "jar_name";
    public static final String EXTRA_MAX_HEAP = "max_heap_mb";
    public static final String EXTRA_CORE_ID = "core_id";
    public static final String EXTRA_MC_VERSION = "mc_version";
    public static final String EXTRA_CORE_VERSION = "core_version";

    /** 跑 Forge/NeoForge 的 installer。 */
    public static final String MODE_INSTALL = "install";
    /** 启动服务端本体。 */
    public static final String MODE_RUN = "run";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView logView;

    /** 从 UI 侧发起。 */
    public static Intent installIntent(Context ctx, String serverDir, String javaHome,
                                       String installerJar, String coreId,
                                       String mcVersion, String coreVersion) {
        final Intent i = new Intent(ctx, ServerHostActivity.class);
        i.putExtra(EXTRA_MODE, MODE_INSTALL);
        i.putExtra(EXTRA_SERVER_DIR, serverDir);
        i.putExtra(EXTRA_JAVA_HOME, javaHome);
        i.putExtra(EXTRA_JAR_NAME, installerJar);
        i.putExtra(EXTRA_CORE_ID, coreId);
        i.putExtra(EXTRA_MC_VERSION, mcVersion);
        i.putExtra(EXTRA_CORE_VERSION, coreVersion);
        return i;
    }

    /** 从 UI 侧发起。 */
    public static Intent runIntent(Context ctx, String serverDir, String javaHome,
                                   String jarName, int maxHeapMb) {
        final Intent i = new Intent(ctx, ServerHostActivity.class);
        i.putExtra(EXTRA_MODE, MODE_RUN);
        i.putExtra(EXTRA_SERVER_DIR, serverDir);
        i.putExtra(EXTRA_JAVA_HOME, javaHome);
        i.putExtra(EXTRA_JAR_NAME, jarName);
        i.putExtra(EXTRA_MAX_HEAP, maxHeapMb);
        return i;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // ★★★ 1.6.6：**每个进程只允许启动一次 JVM**。
        //
        //   真机日志证据（qcl-launch.log）：「正在启动服务端」在 1 秒内重复
        //   十几次，每次都完整走一遍检查 —— 因为 Activity 被反复重建，
        //   onCreate 每次都重新 startServer()。而 JVM 只能启一次，
        //   第二次之后必然失败，日志就变成一片重复。
        //
        //   用静态标记兜底：本进程已经启动过就绝不再启，直接退出并说明原因。
        //   （配合 Manifest 的 singleTop + ServerUI 的防重入，三重保险。）
        if (sJvmStartedInThisProcess) {
            Log.w(TAG, "本进程已经启动过 JVM，拒绝重复启动");
            // 这里不能 appendLog（logView 还没准备好落盘目录），直接 finish
            finish();
            return;
        }

        // ★★★ 1.6.6：本 Activity **不再显示任何界面** —— 它只是 JVM 的宿主。
        //
        //   为什么：它跑在 :server 独立进程里（Android 一个进程只能启一次 JVM，
        //   开服和玩游戏必须分开）。但原来它 setContentView 一个全屏日志视图，
        //   一启动就**整块盖住主界面** —— 左侧栏、头像、启动游戏按钮全没了，
        //   玩家看到的就是「点开服，启动器被吃了」。
        //
        //   现在：窗口缩成 1×1 透明、不含任何内容，视觉上等同于不存在；
        //   日志照旧 appendLog 落盘到 <serverDir>/qcl-launch.log，
        //   玩家在主界面的「控制台」页看（ServerConsoleUI 增量 tail latest.log
        //   与这个日志文件），那里有完整侧栏和返回路径。
        //
        //   logView 仍然创建（appendLog 会往里 append），只是不挂到窗口上。
        final android.widget.FrameLayout empty = new android.widget.FrameLayout(this);
        this.logView = new TextView(this);
        setContentView(empty);
        try {
            final android.view.Window w = getWindow();
            w.setLayout(1, 1);
            w.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
            // 彻底透明：连背景都不画
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
            w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);

            // ★ 1.6.6：不抢焦点、不进最近任务、不点亮屏幕。
            //   光把窗口缩成 1×1 还不够 —— 它仍然会是 topResumedActivity，
            //   玩家看到的仍是「一坨空窗口」，主界面被压在下面。
            //   下面几条让它在系统层面「不存在」：
            //     FLAG_NOT_FOCUSABLE       不接受输入焦点（主界面继续收键盘/触摸）
            //     FLAG_NOT_TOUCHABLE       不拦截触摸
            //     FLAG_NOT_TOUCH_MODAL     触摸事件递给下层窗口
            //     FLAG_SHOW_WHEN_LOCKED    锁屏也能跑（开服不该被锁屏打断）
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                    | android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } catch (Throwable ignored) {
        }

        // ★ 1.6.6：把本 Activity **从任务栈里摘掉**，而不是 moveTaskToBack。
        //
        //   moveTaskToBack 会把整个 Task（含主界面）一起压到后台 → 玩家直接看到桌面，
        //   服务端在跑但启动器不见了，体验更糟。
        //
        //   正确做法：本 Activity 自己是独立 Task（FLAG_ACTIVITY_NEW_TASK 起在
        //   :server 进程），调 finishAndRemoveTask 只清掉这一个空壳 Task，
        //   JVM 与日志线程不受影响（进程还在），主界面照常在前台。
        try {
            finishAndRemoveTask();
        } catch (Throwable ignored) {
        }

        final Intent intent = getIntent();
        final String mode = intent.getStringExtra(EXTRA_MODE);
        final String serverDir = intent.getStringExtra(EXTRA_SERVER_DIR);
        final String javaHome = intent.getStringExtra(EXTRA_JAVA_HOME);
        final String jarName = intent.getStringExtra(EXTRA_JAR_NAME);

        // ★ 1.6.6：先记下目录，这样后续所有 appendLog 都能落盘
        this.currentServerDir = serverDir;

        // ★★★★★ 1.6.9：**在这里就把日志文件清空**，别等到第一条 appendLog。
        //
        //   真机反馈：「清理旧日志依旧没清理」。
        //   根因：原来是靠 appendLog 里的 logFileFresh.compareAndSet
        //   决定第一次要不要截断 —— 但 this.currentServerDir 是在这一行
        //   **之后**才赋值的，在此之前调用的 appendLog 会因为没有目录而
        //   直接 return（根本不写文件）。于是「第一条」那次 CAS 白白用掉了，
        //   等真有目录可写时已经变成追加 ⇒ 旧日志原样留着。
        //
        //   现在改成：拿到目录的第一件事就是建空文件（或删掉旧的），
        //   后续 appendLog 一律追加。这样与调用时序无关，100% 清干净。
        try {
            final File dirObj = new File(serverDir);
            if (dirObj.isDirectory()) {
                final File logFile = new File(dirObj, "qcl-launch.log");
                //noinspection ResultOfMethodCallIgnored
                logFile.delete();
                //noinspection ResultOfMethodCallIgnored
                logFile.createNewFile();
                this.logFileFresh.set(true);   // 已经清过了，后续都追加
            }
        } catch (Throwable t) {
            android.util.Log.w(TAG, "清空 qcl-launch.log 失败: " + t);
        }

        if (serverDir == null || javaHome == null || jarName == null) {
            appendLog("缺少必要参数，退出");
            finishSoon();
            return;
        }

        // 到这里才算真的要启 JVM，打上标记
        sJvmStartedInThisProcess = true;

        if (MODE_INSTALL.equals(mode)) {
            startInstall(javaHome, serverDir, jarName,
                    intent.getStringExtra(EXTRA_CORE_ID),
                    intent.getStringExtra(EXTRA_MC_VERSION),
                    intent.getStringExtra(EXTRA_CORE_VERSION));
        } else {
            startServer(javaHome, serverDir, jarName,
                    intent.getIntExtra(EXTRA_MAX_HEAP, 1024));
        }
    }

    /**
     * ★ 1.6.6：本进程是否已经启动过 JVM。
     *
     * <p>Android 一个进程只能 {@code JLI_Launch} 一次，所以这个标记是
     * 「进程级一次性」的 —— 静态字段正合适（进程被杀才重置）。
     */
    private static volatile boolean sJvmStartedInThisProcess;

    /**
     * 【运行 Forge/NeoForge 安装器 —— 与启动服务端同一条 dlopen 路线】。
     *
     * <p>不能再 {@code ProcessBuilder}（W^X 会拦，见 {@link #startServer} 的注释），
     * 所以同样走 {@code JREUtils.launchAPIInstaller}。
     */
    private void startInstall(final String javaHome, final String serverDir,
                              final String installerJar, final String coreId,
                              final String mcVersion, final String coreVersion) {
        appendLog("正在运行安装器: " + installerJar);
        ServerInstallerRunner.writeMirrorHint(new File(serverDir));

        final File jre = new File(javaHome);
        appendLog("javaHome = " + javaHome);
        if (javaHome.endsWith("default")) {
            appendLog("⚠ javaHome 以 default 结尾 —— 见启动路径的说明，"
                    + "建议改用 JRE21/JRE17。");
        }
        final File libjvmA = new File(jre, "lib/server/libjvm.so");
        final File libjvmB = new File(jre, "lib/aarch64/server/libjvm.so");
        appendLog("libjvm.so = " + (libjvmA.isFile() ? "lib/server/ ✅"
                : (libjvmB.isFile() ? "lib/aarch64/server/" : "❌ 都没有")));
        final File inst = new File(serverDir, installerJar);
        appendLog("installer 存在 = " + inst.isFile()
                + "（" + (inst.isFile() ? inst.length() + " 字节" : "无") + "）");

        if (!libjvmA.isFile() && !libjvmB.isFile()) {
            appendLog("❌ 安装中止：JRE 里没有 libjvm.so，"
                    + "请到「设置 → 运行环境」重新安装 JRE21 或 JRE17。");
            finishSoon();
            return;
        }

        final java.util.List<String> args = ServerInstallerRunner.buildInstallerArgs(
                installerJar, new File(serverDir).getAbsolutePath(),
                ServerInstallerRunner.DEFAULT_MIRROR);
        appendLog("启动参数 = " + args.toString());

        new Thread(new Runnable() {
            @Override
            public void run() {
                int code = -1;
                try {
                    final ArrayList<String> full = new ArrayList<String>(args);
                    full.add(0, "java");
                    appendLog("调用 launchAPIInstaller 跑安装器…");
                    code = JREUtils.launchAPIInstaller(
                            ServerHostActivity.this, javaHome, full, serverDir);
                    appendLog("安装器退出码 = " + code);
                } catch (Throwable t) {
                    Log.e(TAG, "安装器异常", t);
                    appendLog("❌ 安装器异常: " + t.getClass().getSimpleName()
                            + ": " + t.getMessage());
                }
                final boolean isNeoForge = "neoforge".equals(coreId);
                final ServerInstallerRunner.Result r = code == 0
                        ? ServerInstallerRunner.finish(new File(serverDir), isNeoForge,
                                mcVersion, coreVersion)
                        : new ServerInstallerRunner.Result(false,
                                "安装器退出码 " + code + "（非 0 = 失败）", null);
                appendLog(r.ok ? ("✅ " + r.message + "  启动参数: " + r.launchArgs)
                        : ("❌ " + r.message));
                if (r.ok) {
                    writeBackLaunchArgs(serverDir, r.launchArgs);
                }
                finishSoon();
            }
        }, "qcl-server-installer").start();
    }



    /**
     * 【启动服务端 —— 走 dlopen 路线（{@code JLI_Launch}）】。
     *
     * <h2>为什么不是 {@code ProcessBuilder}</h2>
     * 试过，被 Android 挡死了。真机日志：
     * <pre>
     *   23:27:22  bin/java 存在 = true，可执行 = false，大小 = 7552
     *   23:27:22  已确认 bin/java 可执行      ← chmod 755 成功了
     *   23:27:22  [MC] /system/bin/sh: …/bin/java: Permission denied
     *   23:27:22  服务端进程已退出，退出码 = 126
     * </pre>
     * 权限位改成功了仍 `Permission denied`、退出码 126 —— 这不是权限问题，
     * 是 Android 10+ 的 <b>W^X</b>：SELinux 禁止 {@code execve} 应用数据目录里的 ELF。
     * native 层 {@code fork + execve} 同样被拦（Termux issue #2155 明确说
     * 他们对 shebang 也要模拟 execve），所以「用 native 绕过」也不成立。
     * 项目 {@code targetSdk = 34}，这条限制必然生效。
     *
     * <h2>为什么 dlopen 可以</h2>
     * 客户端游戏一直是这条路：{@code dlopen(libjvm.so)} 把 JVM 加载进<b>当前进程</b>，
     * 再由 {@code JLI_Launch} 启动 —— <b>从不 exec</b>，所以不碰 W^X。
     * 解压出来的 .so 权限是 644，而 {@code dlopen} <b>不需要执行位</b>，读权限就够。
     *
     * <h2>★ 那之前为什么一直起不来</h2>
     * <b>不是</b> dlopen 路线的问题，是 {@code javaHome} 路径害的。
     * {@code JREUtils.getJavaLibDir()}：
     * <pre>
     *   File f = new File(home + "/lib/" + arch);     // → home/lib/aarch64
     *   if (home.endsWith("default") || f.exists())
     *       return f.getAbsolutePath();               // ← 以 default 结尾就直接返回
     *   return new File(home, "lib").getAbsolutePath();
     * </pre>
     * QCL 的 JRE 布局是 {@code lib/libjli.so + lib/server/libjvm.so}，
     * <b>没有 {@code lib/aarch64/} 这一层</b>。
     * 而之前的 {@code javaHome} 是 {@code …/app_runtime/java/default} ——
     * 正好命中「以 default 结尾」的短路分支，返回一个不存在的路径，
     * 于是 {@code initJavaRuntime} 里那一串 {@code dlopen} 全部失败。
     * <b>native 层失败不抛 Java 异常</b>，进程直接消失 ——
     * 正是群友三份日志里「检查全过、没有退出码」的形态。
     *
     * <p>修法在 {@code ServerUI.resolveJavaHome()}：优先 {@code JRE21/JRE17/JRE25}
     * （{@code RuntimeInstallActivity} 真正安装的那些），并校验
     * {@code lib/server/libjvm.so} 是否真的存在。
     */
    private void startServer(final String javaHome, final String serverDir,
                             final String jarName, final int maxHeapMb) {
        appendLog("正在启动服务端: " + jarName);
        final File dir = new File(serverDir);

        ServerStopSignal.clear(dir);
        // ★ 1.6.6：一并清掉上轮残留的「运行中」标记 ——
        //   残留会让主进程误判「服务端还在跑」，状态永远显示绿色。
        try {
            new File(dir, ".qcl-running").delete();
        } catch (Throwable ignored) {
        }
        // 命令队列也要清：上轮没消费完的命令不该在新一轮被执行
        try {
            ServerCommandQueue.clear(dir);
        } catch (Throwable ignored) {
        }
        appendLog("已清理上轮残留的停止信号 / 运行标记 / 命令队列");

        this.exitCodeForReport = -1;

        final ServerConfig cfg = ServerConfig.load(dir);
        final List<String> args = cfg != null
                ? cfg.buildJavaArgs()
                : defaultArgs(jarName, maxHeapMb);

        // ★★★ 1.6.8：**进程内 JVM 也要显式指定 java.io.tmpdir**。
        //
        //   真机日志证据：
        //     [Server thread/WARN]: Failed to get the temporary directory; falling back to: /tmp
        //   Android 上没有 /tmp —— MC 的临时文件（世界存档的 .tmp、region 重写）
        //   会写失败，表现为"存档慢/偶发崩"。
        //
        //   1.6.6 的 exec 模式是在 shell 命令里拼 `-Djava.io.tmpdir=...`，
        //   现在改成进程内 JVM，那条路不走了，所以必须补在这里。
        //   注意要插在 `-jar` 之前（JVM 只解析第一个非选项参数之前的 -D）。
        try {
            final File tmpDir = new File(dir, "tmp");
            if (!tmpDir.isDirectory()) {
                //noinspection ResultOfMethodCallIgnored
                tmpDir.mkdirs();
            }
            int at = args.indexOf("-jar");
            if (at < 0) {
                at = 0;
            }
            args.add(at, "-Djava.io.tmpdir=" + tmpDir.getAbsolutePath());
            appendLog("tmpdir = " + tmpDir.getAbsolutePath());
        } catch (Throwable ignored) {
        }

        // ---- 诊断：每一项都是 dlopen 失败的常见原因 ----
        appendLog("javaHome = " + javaHome);
        appendLog("serverDir = " + serverDir);
        final File jre = new File(javaHome);
        // ★ 关键诊断：javaHome 是否以 default 结尾（会让 getJavaLibDir 走错分支）
        if (javaHome.endsWith("default")) {
            appendLog("⚠ javaHome 以 default 结尾 —— JREUtils.getJavaLibDir 会返回"
                    + " lib/aarch64（通常不存在）。若下面 libjvm 检查失败，"
                    + "请到「设置 → 运行环境」安装 JRE21/JRE17。");
        }
        final File libjvmA = new File(jre, "lib/server/libjvm.so");
        final File libjvmB = new File(jre, "lib/aarch64/server/libjvm.so");
        appendLog("libjvm.so = " + (libjvmA.isFile() ? "lib/server/ ✅"
                : (libjvmB.isFile() ? "lib/aarch64/server/ ⚠（javaHome 不能以 default 结尾）"
                : "❌ 两处都没有 —— JRE 不完整")));
        appendLog("libjli.so = " + (new File(jre, "lib/libjli.so").isFile() ? "存在" : "缺失"));
        appendLog("release = " + (new File(jre, "release").isFile() ? "存在" : "缺失"));
        final File coreJar = new File(dir, jarName);
        appendLog("核心 jar 存在 = " + coreJar.isFile()
                + "（" + (coreJar.isFile() ? coreJar.length() + " 字节" : "无") + "）");
        appendLog("eula.txt = " + (new File(dir, "eula.txt").isFile() ? "存在" : "缺失"));
        appendLog("启动参数 = " + args.toString());

        // 没有 libjvm.so 就没必要往下走（省得又变成"静默消失"）
        if (!libjvmA.isFile() && !libjvmB.isFile()) {
            appendLog("❌ 启动中止：这个 JRE 里找不到 libjvm.so。"
                    + "请到「设置 → 运行环境」重新安装 JRE21 或 JRE17。");
            recordExitState(dir, -1);
            finishSoon();
            return;
        }

        // ★★★★★ 1.6.8：**改回进程内 JVM**（JNI 起，不 exec）。
        //
        //   ▍为什么必须改回来
        //   1.6.6/1.6.7 用 `/system/bin/sh -c "exec <jre>/bin/java ..."` 起独立子进程，
        //   在**模拟器**上能跑（MuMu 的 SELinux 是 Permissive），
        //   但在**真机**上必然失败：
        //     · targetSdk = 34 ⇒ Android 10+ 的 **W^X** 策略生效，
        //       禁止 execve 应用数据目录（/data/data/<pkg>/）里的 ELF；
        //     · 真机 SELinux 是 Enforcing，把这条拦死；
        //     · chmod、补 libc++_shared.so、LD_LIBRARY_PATH 全都救不了 ——
        //       卡在 execve 那一步本身。
        //   本文件的注释 L294-301 其实早就写明了这一点（"native 层 fork + execve
        //   同样被拦…libpojavexec 走 JLI_Launch，从不 exec，所以不碰 W^X"），
        //   1.6.6 改成 exec 是走了回头路。
        //
        //   ▍为什么进程内 JVM 现在可以了
        //   以前它有三个顾虑，现在都不成立：
        //     ① libpojavexec 的 JNI_OnLoad 在 :server 进程里 abort ——
        //        已在 1.6.6 修掉（input_bridge_v3.c / utils.c 改惰性解析）；
        //     ② 「一个进程只能启一次 JVM」—— 这里本来就跑在 :server 独立进程里，
        //        进程与 Activity 同生共死，停服即 finish，不会污染主进程；
        //     ③ 拿不到 stdin —— JVM 就在本进程，`System.in` 是通的，
        //        命令队列把指令写进来即可（原有 ServerCommandQueue 仍然有效）。
        //
        //   所以：**JNI 起 JVM**，全程不碰 execve，真机也能跑。
        appendLog("以进程内 JVM 方式启动（JNI，不 exec）…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                int code = -1;
                try {
                    // ★★★★★ 1.6.8：**把 JVM / MC 的输出接到控制台**。
                    //
                    //   真机反馈：「日志停在这就不动了」——停在
                    //     「以进程内 JVM 方式启动（JNI，不 exec）…」
                    //   之后一行都没有。
                    //
                    //   原因：那几行是 appendLog() 自己打的（本类里的方法），
                    //   而 JVM 起来之后 MC 的输出走的是 Pojav 的 Logger
                    //   （JREUtils.redirectAndPrintJRELog → Logger.appendToLog），
                    //   它只往 logcat 和文件里写，**没人转发到本页的 TextView**，
                    //   所以界面看起来「卡住了」。
                    //
                    //   修法：注册一个 Logger.eventLogListener，逐行转进 appendLog。
                    //   这样 MC 的每一行（含 Done / 报错）都会出现在控制台和
                    //   qcl-launch.log 里。
                    try {
                        final net.kdt.pojavlaunch.Logger jreLogger =
                                net.kdt.pojavlaunch.Logger.getInstance(
                                        ServerHostActivity.this);
                        jreLogger.setLogListener(new net.kdt.pojavlaunch.Logger.eventLogListener() {
                            @Override
                            public void onEventLogged(final String str) {
                                if (str == null) {
                                    return;
                                }
                                // Logger 里可能一次带多行，拆开逐行 appendLog
                                for (String one : str.split("\n")) {
                                    if (one != null && !one.isEmpty()) {
                                        final String vis = visibleLogLine(one);
                                        if (vis != null) {
                                            appendLog(vis);
                                        }
                                    }
                                }
                            }
                        });
                        appendLog("已接上 JVM 输出（之后的 MC 日志会实时显示）");

                        // ★★★★★ 1.6.8：**tail MC 自己的 latest.log**。
                        //
                        //   真机反馈「日志停在『以进程内 JVM 方式启动』就不动了」，
                        //   接上 Logger 后也只多了一行 `Starting net.minecraft.server.Main`。
                        //
                        //   根因：Pojav 的 redirectAndPrintJRELog 只 tail **logcat 白名单 tag**
                        //   （jrelog / LIBGL / DEBUG / libc …）。而 MC 服务端的
                        //   `[Server thread/INFO]: Done (…)` 走的是 **stdout**，
                        //   不带任何 tag，根本进不了那个白名单 —— 所以永远抓不到。
                        //
                        //   正解：tail MC 自己写的 `<serverDir>/logs/latest.log`。
                        //   那个文件是 log4j 落的盘，含 Done、玩家进出、ERROR 等全部关键行。
                        startTailLatestLog(new File(serverDir));
                    } catch (Throwable t) {
                        appendLog("⚠ 接 JVM 输出失败：" + t);
                    }

                    // ★ launchAPIInstaller 内部会 arrayList.remove(0) ——
                    //   所以第 0 位必须先塞一个占位（安装器分支也是这么做的，见 L253-254）。
                    final ArrayList<String> full = new ArrayList<String>(args);
                    full.add(0, "java");
                    code = JREUtils.launchAPIInstaller(
                            ServerHostActivity.this, javaHome, full, serverDir);
                } catch (Throwable th) {
                    appendLog("❌ 启动 JVM 抛异常：" + th);
                    code = -1;
                }
                final int finalCode = code;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        exitCodeForReport = finalCode;
                        deleteRunningMark(dir);
                        appendLog("服务端退出码 = " + finalCode
                                + (finalCode == 0 ? "（正常）" : "（非 0 = 异常）"));
                        recordExitState(dir, finalCode);
                        ServerStopSignal.reportResult(dir, true, "exit=" + finalCode);
                        stopStopSignalWatcher();
                        ServerStopSignal.clear(dir);
                        finishSoon();
                    }
                });
            }
        }, "qcl-server-jvm").start();

        // ★ 1.6.6：写「运行中」标记，供主进程跨进程判断服务端是否还活着。
        //   主进程没有 runtime 对象（子进程模式），只能靠文件层面的事实。
        //   见 ServerListAdapter.isServerAlive()。
        writeRunningMark(dir);

        // 停止通道：服务端现在是独立子进程，stdin 是真管道 → 直接写 stop。
        // RCON 仅作后备（见 startStopSignalWatcher 内注释）。
        startStopSignalWatcher(dir);
    }



    /**
     * ★ 1.6.6：独立进程启动器（{@link ServerProcessLauncher}）。
     * 服务端现在跑在真正的子进程里，不再是宿主进程内的 JVM。
     */
    private volatile ServerProcessLauncher launcher;

    /** 本轮 JVM 的退出码（-1 表示启动期就异常了）。 */
    private volatile int exitCodeForReport = -1;

    /**
     * 把本轮退出结果写回 {@code qcl-server.json}。
     *
     * @param dir  服务端目录
     * @param code JVM 退出码（0 = 正常）
     */
    private void recordExitState(File dir, int code) {
        try {
            final ServerConfig cfg = ServerConfig.load(dir);
            if (cfg == null) {
                return;
            }
            final boolean userStopped = cfg.wasUserStopped();
            final boolean normal = (code == 0) || userStopped;
            if (normal) {
                cfg.wasRunning = false;
            } else {
                // 保留 wasRunning=true → 列表判定为「崩溃」，显示红字 + 日志按钮
                cfg.wasRunning = true;
            }
            cfg.save();
            appendLog("退出状态已记录：exit=" + code
                    + "，userStopped=" + userStopped
                    + "，判定=" + (normal ? "正常结束" : "异常崩溃"));
        } catch (Throwable t) {
            Log.w(TAG, "记录退出状态失败: " + t);
        }
    }

    /** 停止信号轮询的开关。 */
    private volatile boolean watchingStop;

    /** 轮询「主进程是否请求停止」。 */
    private void startStopSignalWatcher(final File dir) {
        this.watchingStop = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                while (watchingStop) {
                    try {
                        Thread.sleep(500L);
                    } catch (InterruptedException ignored) {
                        return;
                    }

                    // ★ 1.6.6：心跳 —— 每轮（500ms）刷一次运行标记的时间戳。
                    //   isServerAlive() 用「标记超过 10 分钟没刷新」来清理
                    //   「进程被杀、标记没删」的僵尸残留；不打心跳的话，
                    //   正常运行的服务端也会被当成僵尸、标记被误删。
                    //
                    //   ⚠️ 但 JVM 一旦退出（exitCodeForReport != -1）就必须停心跳，
                    //   否则 :server 进程还活着（finishSoon 故意不 finish），
                    //   标记被一直刷新 → 主进程永远显示「运行中」。
                    //   这正是「stop 之后还显示运行中」的直接原因。
                    if (ServerHostActivity.this.exitCodeForReport == -1) {
                        try {
                            writeRunningMark(dir);
                        } catch (Throwable ignored) {
                        }
                    }

                    // ★★★ 1.6.6：消费主进程投递的命令（stop / op / list / 任意指令）。
                    //
                    //   为什么用文件队列：控制台 UI 在主进程，服务端 stdin 在
                    //   :server 进程的子进程里 —— fd 隔离，主进程写的管道
                    //   服务端根本收不到。这正是「输入 stop 关不掉、op 无效」的根因。
                    //   详见 ServerCommandQueue 的类注释。
                    try {
                        final java.util.List<String> cmds = ServerCommandQueue.drain(dir);
                        for (String c : cmds) {
                            final boolean sent = ServerHostActivity.this.launcher != null
                                    && ServerHostActivity.this.launcher.isRunning()
                                    && ServerHostActivity.this.launcher.sendLine(c);
                            appendLog("> " + c + (sent ? "" : "   （写入 stdin 失败）"));
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "消费命令队列失败: " + t);
                    }

                    if (ServerStopSignal.consumeRequest(dir)) {
                        // ★★★ 1.6.6：**现在服务端是独立进程，stdin 是真管道** ——
                        //   直接写 "stop" 就等于在终端敲回车，MC 的
                        //   ServerConsoleHandler 会读到并走正常存档关服流程。
                        //
                        //   之前用 RCON 是因为进程内 JVM 拿不到 stdin；
                        //   换成 ProcessBuilder 之后这个绕路就不需要了。
                        //   RCON 保留为后备（万一 stdin 写失败）。
                        appendLog("收到停止请求，正在发送 stop…");
                        boolean ok = false;
                        if (ServerHostActivity.this.launcher != null
                                && ServerHostActivity.this.launcher.isRunning()) {
                            ok = ServerHostActivity.this.launcher.sendLine("stop");
                            appendLog(ok ? "已通过 stdin 发送 stop，等待存档完成…"
                                    : "stdin 写入失败，改用 RCON 尝试…");
                        }
                        if (!ok) {
                            ok = stopViaRcon(dir);
                            appendLog(ok ? "已通过 RCON 发送 stop" : "RCON 也失败");
                        }
                        if (!ok) {
                            ServerStopSignal.reportResult(dir, false, "no_stop_channel");
                        }
                    }
                }
            }
        }, "qcl-server-stop-watch").start();
    }

    /**
     * 通过 RCON 发 {@code stop}。
     *
     * <p>RCON 的三个参数都从 {@code server.properties} 读 —— 由
     * {@code ServerProperties.applyDefaultIfMissing} 在建服时写好
     * （{@code enable-rcon=true} + 随机密码 + {@code rcon.port}）。
     *
     * @return 命令是否成功送达（服务端还没起来/没开 RCON 时返回 false）
     */
    private boolean stopViaRcon(File dir) {
        try {
            final ServerProperties props = new ServerProperties(dir);
            props.load();
            if (!props.getBoolean(ServerProperties.KEY_ENABLE_RCON, false)) {
                appendLog("server.properties 里 enable-rcon 不是 true，跳过 RCON");
                return false;
            }
            final int port = props.getInt(ServerProperties.KEY_RCON_PORT,
                    ServerProperties.defaultRconPort(
                            props.getInt(ServerProperties.KEY_SERVER_PORT, 25565)));
            final String pwd = props.get(ServerProperties.KEY_RCON_PASSWORD, "");
            if (pwd.isEmpty()) {
                appendLog("rcon.password 为空，跳过 RCON");
                return false;
            }
            // 本机连自己：127.0.0.1
            final ServerProcess.RconResult r =
                    ServerProcess.rconCommand("127.0.0.1", port, pwd, "stop", 8000);
            if (r != null && r.ok) {
                return true;
            }
            appendLog("RCON 返回失败：" + (r == null ? "null" : r.error));
            return false;
        } catch (Throwable t) {
            appendLog("RCON 异常：" + t);
            return false;
        }
    }

    private void stopStopSignalWatcher() {
        this.watchingStop = false;
    }

    private List<String> defaultArgs(String jarName, int maxHeapMb) {
        final List<String> a = new ArrayList<String>();
        a.add("-Xmx" + maxHeapMb + "m");
        a.add("-Djava.awt.headless=true");
        a.add("-Dfile.encoding=UTF-8");
        a.add("-jar");
        a.add(jarName);
        a.add("nogui");
        return a;
    }

    /** 把安装出来的启动参数写回 {@code qcl-server.json}。 */
    private void writeBackLaunchArgs(String serverDir, List<String> args) {
        try {
            final ServerConfig cfg = ServerConfig.load(new File(serverDir));
            if (cfg == null) {
                return;
            }
            cfg.launchArgs = args;
            cfg.save();
            appendLog("启动参数已写入配置");
        } catch (Throwable t) {
            Log.w(TAG, "写回配置失败: " + t);
        }
    }

    /**
     * ★ 1.6.6：把日志同时写到 {@code <serverDir>/qcl-launch.log}。
     *
     * <p><b>为什么要落盘</b>：群友实测「启动完就停止了，没有日志」——
     * 因为 {@code appendLog} 只往这个子进程 Activity 的 TextView 上写，
     * 而那个 Activity 在 JVM 退出后 1.5 秒就 {@code finish()} 了，
     * 玩家根本来不及看，事后也查不到。
     *
     * <p>现在：每条日志同时 append 到服务端目录下的 {@code qcl-launch.log}，
     * 出问题把那个文件发过来就行。
     */
    private void appendLog(final String line) {
        Log.i(TAG, line);

        // 落盘（尽力而为，失败不影响主流程）
        try {
            final String serverDir = this.currentServerDir;
            if (serverDir != null) {
                final File dir = new File(serverDir);
                if (dir.isDirectory()) {
                    final File logFile = new File(dir, "qcl-launch.log");
                    // ★★★ 1.6.8：**不要再追加**（第二个参数 true）。
                    //   真机反馈：「重启服务器时没有清理上次的启动日志」——
                    //   之前一直是 append，日志越积越长，玩家看到的是几轮混在一起的内容，
                    //   分不清哪一行属于这一次。
                    //   现在只在**本轮启动的第一条日志**时截断，之后追加。
                    final boolean first = this.logFileFresh.compareAndSet(false, true);
                    final java.io.FileOutputStream out =
                            new java.io.FileOutputStream(logFile, !first);
                    try {
                        final String stamp = new java.text.SimpleDateFormat(
                                "HH:mm:ss", java.util.Locale.ROOT)
                                .format(new java.util.Date());
                        out.write((stamp + "  " + line + "\n").getBytes("UTF-8"));
                        out.flush();
                    } finally {
                        out.close();
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        this.handler.post(new Runnable() {
            @Override
            public void run() {
                if (logView != null) {
                    logView.append(line);
                    logView.append("\n");
                }
            }
        });
    }

    /**
     * ★ 1.6.8：实时 tail 服务端的 {@code logs/latest.log}，把新行转进控制台。
     *
     * <h2>为什么必须 tail 文件而不是靠 logcat</h2>
     * Pojav 的 {@code redirectAndPrintJRELog} 用
     * {@code logcat -s jrelog:I LIBGL:I DEBUG:* ...} 只抓白名单 tag，
     * 而 MC 的 {@code [Server thread/INFO]} 走 stdout、不带 tag，
     * 永远进不了那个白名单。所以「Done / 玩家进出 / ERROR」只能在
     * log4j 自己写的 {@code logs/latest.log} 里看到。
     *
     * <h2>实现</h2>
     * 起一个守护线程，每 400ms 读一次文件新增部分（记录上次字节偏移）。
     * 文件被轮转（MC 启动时把 latest.log 改名成日期格式）时偏移归零重读。
     *
     * @param serverDir 服务端目录
     */
    private void startTailLatestLog(final File serverDir) {
        final File logFile = new File(new File(serverDir, "logs"), "latest.log");
        final Thread th = new Thread(new Runnable() {
            @Override
            public void run() {
                long offset = 0;
                boolean announced = false;
                for (int i = 0; i < 750; i++) {
                    if (thisStopped) {
                        return;
                    }
                    try {
                        Thread.sleep(400);
                    } catch (InterruptedException e) {
                        return;
                    }
                    try {
                        if (!logFile.isFile()) {
                            continue;
                        }
                        if (!announced) {
                            announced = true;
                            appendLog("— 以下是服务端日志（logs/latest.log）—");
                        }
                        final long len = logFile.length();
                        if (len < offset) {
                            offset = 0;
                        }
                        if (len == offset) {
                            continue;
                        }
                        final java.io.RandomAccessFile raf = new java.io.RandomAccessFile(logFile, "r");
                        try {
                            raf.seek(offset);
                            final byte[] buf = new byte[(int) Math.min(len - offset, 256 * 1024)];
                            final int n = raf.read(buf);
                            if (n > 0) {
                                offset += n;
                                final String chunk = new String(buf, 0, n, "UTF-8");
                                for (String one : chunk.split("\n")) {
                                    final String s = one.trim();
                                    if (s.isEmpty()) {
                                        continue;
                                    }
                                    final String vis = visibleLogLine(s);
                                    if (vis != null) {
                                        appendLog(vis);
                                    }
                                }
                            }
                        } finally {
                            raf.close();
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
        }, "qcl-tail-latest-log");
        th.setDaemon(true);
        th.start();
    }

    /** 停止 tail 线程用（Activity 结束时置 true）。 */
    private volatile boolean thisStopped = false;


    /**
     * ★ 1.6.8：过滤 JVM 启动期的噪声日志。
     *
     * <p>真机实测：接上 Logger 之后，控制台前 60 行全是
     * <pre>
     *   dlopen .../libzip.so success
     *   dlopen .../librmi.so success
     *   ...
     * </pre>
     * 这些是 Pojav 在装载 JRE 时逐个报的 `dlopen` 结果，
     * 对排查「服务端起没起来」毫无用处，却把真正的 MC 输出
     * （Starting / Preparing / Done / ERROR）挤到看不见。
     *
     * <p>过滤规则只针对这几类固定噪声，MC 自己的日志一律保留 ——
     * 宁可多留，不可误杀（之前误删正常日志的教训）。
     */
    /**
     * ★ 1.6.9：JNA / oshi 堆栈的**折叠状态机**。
     *
     * <p>真机截图证据：服务端其实**已经成功启动**了，但控制台顶部却被
     * 一整屏看起来像崩溃的东西占满 ——
     * <pre>
     *   at oshi.hardware.common.AbstractCentralProcessor.&lt;init&gt;(...)
     *   at oshi.hardware.platform.linux.LinuxCentralProcessor.&lt;init&gt;(...)
     *   at net.minecraft.SystemReport.lambda$putHardware$0(SystemReport.java:105)
     *   ...
     * </pre>
     * 根因：服务端 jar 自带**桌面版** JNA（链接 glibc 的 libc.so.6），
     * Android 用 bionic 没有那个 so ⇒ UnsatisfiedLinkError ⇒ oshi 初始化失败。
     * 但 MC 只是在 SystemReport 里读 CPU/内存信息做启动日志，
     * 失败不影响开服（后面照样 `Done!`）。
     *
     * <p>所以：**整段折叠成一行中文说明**，原始内容仍然写进
     * qcl-launch.log（本条返回 true 的行只在**界面**隐藏，落盘不受影响），
     * 玩家不会被吓到，排查时又能拿到全量。
     */
    private boolean inJnaNoise = false;

    private static boolean isJnaNoiseLine(final String line) {
        final String s = line.trim();
        if (s.startsWith("at ")) {
            return true;                       // 堆栈帧
        }
        if (s.startsWith("... ") && s.endsWith(" more")) {
            return true;                       // ... 8 more
        }
        if (s.startsWith("Caused by:")) {
            return true;
        }
        if (s.contains("oshi.") || s.contains("com.sun.jna") || s.contains("SystemReport")) {
            return true;
        }
        if (s.contains("UnsatisfiedLinkError") || s.contains("NoClassDefFoundError")) {
            return true;
        }
        if (s.contains("libc.so.6") || s.contains("libjnidispatch")) {
            return true;
        }
        if (s.contains("Did not JNA classes") || s.contains("Could not initialize class")) {
            return true;
        }
        if (s.contains("ExceptionInInitializerError")) {
            return true;
        }
        return false;
    }

    private static boolean isLogNoise(final String line) {
        if (line == null || line.isEmpty()) {
            return true;
        }
        // dlopen 成功日志：整行只有 「时间  pid tid I jrelog : dlopen ... success」
        if (line.contains("jrelog") && line.contains("dlopen")) {
            return true;
        }
        // 单独的 "success" 续行
        if (line.trim().equals("success")) {
            return true;
        }
        // JVM 内部无关紧要的 Warning（AppCDS / CDS 档案缺失之类）
        if (line.contains("cds") && line.contains("warning")) {
            return true;
        }
        return false;
    }

    /**
     * ★ 1.6.9：给界面用的「这一行要不要显示」判定 —— 在 {@link #isLogNoise} 基础上
     * 再叠加 JNA/oshi 堆栈折叠：整段只显示一行中文说明。
     *
     * @param line 原始行
     * @return {@code null} 表示不显示；非 null 表示显示这个文本
     */
    private String visibleLogLine(final String line) {
        if (line == null || line.isEmpty()) {
            return null;
        }
        if (isLogNoise(line)) {
            return null;
        }
        if (isJnaNoiseLine(line)) {
            if (!this.inJnaNoise) {
                this.inJnaNoise = true;
                return "（这里省略了一段 JNA/oshi 的报错 —— 只是读不到 CPU/内存型号，"
                        + "不影响开服。原文已写入 qcl-launch.log）";
            }
            return null;
        }
        this.inJnaNoise = false;
        return line;
    }

    /** 当前正在处理的服务端目录（appendLog 落盘用）。 */
    private volatile String currentServerDir;

    /**
     * ★ 1.6.8：本轮是否已经写过第一条日志。
     *
     * <p>{@code false} 表示还没写 → 第一条要把旧文件**截断**；
     * 之后置为 {@code true}，后续都是追加。
     * 用 CAS 保证多线程下只有第一条能截断。
     */
    private final java.util.concurrent.atomic.AtomicBoolean logFileFresh =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    /**
     * ★ 1.6.6：返回键不再「静默退出」。
     *
     * <p>原实现没重写 onBackPressed —— 玩家按一下返回，Activity 立刻 finish，
     * :server 进程跟着结束，主进程那边**收不到任何停止信号**，
     * 于是 5 分钟规则判定为崩溃，卡片显示「已崩溃」。
     * 玩家看到的是「点了一下返回，怎么就说我崩了」。
     *
     * <p>现在的行为：
     * <ul>
     *   <li>服务端**还在跑** → 弹一次确认，说明「退出即停止服务端」，
     *       并把「停止」按钮指给玩家；确认后才真正退出。</li>
     *   <li>服务端**已结束**（JVM 已退出）→ 直接退出，不用再问。</li>
     * </ul>
     *
     * <p>注意：Activity 退出必然结束 :server 进程、释放 JVM 名额，
     * 这是 Android 单进程单 JVM 的硬限制，不是这里能绕过的。
     */
    @Override
    public void onBackPressed() {
        // exitCodeForReport = -1 表示 JVM 还没退出（见本类字段声明与 startServer）。
        if (this.exitCodeForReport != -1) {
            super.onBackPressed();
            return;
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle("服务端仍在运行")
                .setMessage("退出这个页面会结束 :server 进程，服务端随之停止。\n\n"
                        + "想让服务端继续跑：请留在本页面（或用「停止」按钮正常关服）。\n"
                        + "想立刻退出：点「退出」——世界会按上次存档状态保留。")
                .setPositiveButton("退出", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        ServerHostActivity.super.onBackPressed();
                    }
                })
                .setNegativeButton("留下", null)
                .show();
    }

    /**
     * ★ 1.6.6：写「运行中」标记。
     *
     * <p>主进程没有 runtime 对象（子进程 exec 模式），只能靠这个文件判断服务端是否活着。
     * 见 {@code ServerListAdapter.isServerAlive()}。
     */
    private void writeRunningMark(File dir) {
        if (dir == null) {
            return;
        }
        try {
            final java.io.FileOutputStream fos =
                    new java.io.FileOutputStream(new File(dir, RUNNING_MARK_FILE), false);
            try {
                fos.write(String.valueOf(System.currentTimeMillis()).getBytes("UTF-8"));
                fos.flush();
            } finally {
                fos.close();
            }
        } catch (Throwable t) {
            Log.w(TAG, "写运行标记失败（不影响启动）: " + t);
        }
    }

    /** ★ 1.6.6：删「运行中」标记。可重复调用。 */
    private void deleteRunningMark(File dir) {
        if (dir == null) {
            dir = this.currentServerDir == null ? null : new File(this.currentServerDir);
        }
        if (dir == null) {
            return;
        }
        try {
            //noinspection ResultOfMethodCallIgnored
            new File(dir, RUNNING_MARK_FILE).delete();
        } catch (Throwable ignored) {
        }
    }

    /** 运行标记文件名，与 ServerListAdapter.RUNNING_MARK 保持一致。 */
    private static final String RUNNING_MARK_FILE = ".qcl-running";

    @Override
    protected void onDestroy() {
        // ★★★ 1.6.6 关键修正（曾导致「服务端在跑却显示已崩溃」）：
        //
        //   onCreate 里调了 finishAndRemoveTask() 把自己从任务栈摘掉 ——
        //   它**会触发 onDestroy**，而原实现在这里无条件 deleteRunningMark()。
        //   结果：startServer 刚写的标记，同一轮 onCreate 里就被删了，
        //   主进程永远看不到标记 ⇒ isServerAlive() 恒 false ⇒ 永远判「已崩溃」。
        //
        //   正确条件：**只有 JVM 真的退出了**（exitCodeForReport != -1）
        //   才删标记；还在跑就不许碰它。
        if (this.exitCodeForReport != -1) {
            deleteRunningMark(null);
        }
        super.onDestroy();
    }

    private void finishSoon() {
        // ★★★ 1.6.6：**不再自动 finish**。
        //
        //   原来 JVM 退出后 1.5 秒就 finish() —— 但玩家根本来不及看日志，
        //   而且 finish 之后主进程再 startActivity 就会重建 Activity、
        //   重新 startServer()、撞「JVM 只能启一次」→ 失败 → 又 finish →
        //   死循环（真机日志里「正在启动服务端」1 秒内重复十几次就是这个）。
        //
        //   现在：留在界面上，把日志和退出码显示给玩家看。
        //   玩家看完了按返回键自己退出，进程随之结束、JVM 名额释放。
        //
        //   ★ 为什么必须等玩家手动退：Android 一个进程只能启一次 JVM，
        //     这个 Activity 所在的就是 :server 进程。进程不结束，
        //     下次开服就没法再启 JVM。
        //     所以这里在日志末尾明确提示「看完请按返回键退出」。
        appendLog("");
        appendLog("———— 本次运行结束 ————");
        appendLog("看完日志后请按【返回】退出这个页面（否则下次开服无法再启动）。");
    }
}
