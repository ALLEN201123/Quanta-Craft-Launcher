package com.qcl.launcher.launcher.server;

import android.content.Context;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.util.Log;

import net.kdt.pojavlaunch.utils.JREUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * ★★★★★ 1.6.6（开服功能）**服务端 JVM 启动器** —— 无界面（headless）启动 Minecraft 服务端。
 *
 * <h2>一、为什么服务端不能复用客户端的启动路径</h2>
 * 客户端走 {@code JREUtils.launchJavaVM(Activity, ...)}（{@code JREUtils.java:624-638}）：<pre>
 *   relocateLibPath(activity, javaHome)                 // :625
 *   setJavaEnvironment(activity, javaHome, home, ?, ?)  // :626  ← 一整套 GL 相关 env
 *   loadGraphicsLibrary(renderer)                       // :627  ← dlopen libgl4es / mobileglues…
 *   initJavaRuntime(javaHome)                           // :630
 *   setupExitTrap(activity)                             // :631
 *   chdir(workingDir)                                   // :633
 *   VMLauncher.launchJVM(args)                          // :635
 * </pre>
 * 三处硬依赖会让服务端起不来：
 * <ol>
 *   <li>{@code setJavaEnvironment} 要 {@code AWTSTUB_WIDTH/HEIGHT}（{@code JREUtils.java:439-440} 读
 *       {@code CallbackBridge.windowWidth}），服务端<b>没有 Surface、窗口尺寸恒为 0</b>；</li>
 *   <li>{@code loadGraphicsLibrary} 会 dlopen 渲染器的 .so，服务端根本不用 GL，
 *       白占内存还可能因为缺 so 打一堆错误；</li>
 *   <li>整条链路要求 {@code Activity} 且要配合 {@code setupBridgeWindowNew(Surface)}，
 *       服务端没有任何需要的 Surface。</li>
 * </ol>
 *
 * <h2>二、所以照抄 {@code launchAPIInstaller} 的模式</h2>
 * {@code JREUtils.launchAPIInstaller(Context, String javaHome, ArrayList<String> args, String homeDir)}
 * （{@code JREUtils.java:640-663}）是工程里**已经在用的、无图形界面**跑 Java 的现成实现
 * （Forge/Cleanroom 安装器、{@code JarLaunchActivity} 都走它）。它只做：<pre>
 *   redirectAndPrintJRELog(context)          // :643  把 fd 1/2 接到日志窗（istdio）
 *   relocateLibPath(context, javaHome)       // :644  只算 LD_LIBRARY_PATH
 *   Os.setenv("HOME", homeDir)               // :645
 *   Os.setenv("JAVA_HOME", javaHome)         // :646
 *   setLdLibraryPath(getJvmLibDir(home)+": "+LD_LIBRARY_PATH)   // :647-650
 *   initJavaRuntime(javaHome)                // :652  dlopen libjli/libjvm/libjava/libnet/libnio…
 *   setupExitTrap(context)                   // :653
 *   chdir(homeDir)                           // :654  ← 注意：cd 到 homeDir
 *   args.add(0, "java"); VMLauncher.launchJVM(args)  // :655-656  ← 阻塞到 JVM 退出
 * </pre>
 *
 * <p><b>★ 一个必须处理的坑</b>：它的签名是 {@code ArrayList<String>}，而且内部
 * <b>{@code arrayList.remove(0)} 然后 {@code add(0, "java")}</b>（:642 / :655）——
 * 传进去的列表<b>第 0 个元素会被丢掉</b>。所以这里严格按它的约定：
 * {@code [0]} 放占位用的 {@code "java"}，真正的参数从 {@code [1]} 开始。
 * （与 {@code JarLaunchActivity.java:105-110} 的写法一致。）
 *
 * <p>另一个坑：它 {@code chdir(homeDir)}（:654）。所以这里把 <b>homeDir 直接传服务端目录</b>，
 * 服务端才会在正确的目录里找 {@code server.properties} / {@code world} / {@code logs}。
 * 这也让 MC 的 {@code System.getProperty("user.dir")} 指向服务端目录。
 *
 * <h2>三、停止方案</h2>
 * 见 {@link ServerProcess} 的类注释（那里有完整的「为什么 stdin 是唯一正解 / 为什么不能用写文件」）。
 * 这里的策略是三级：
 * <ol>
 *   <li>首选：{@link ServerProcess#sendStdinLine} 投递 {@code stop} —— 走 MC 自己的
 *       {@code ServerConsoleHandler}，正常存档关服；</li>
 *   <li>次选：RCON（若 properties 里开了 {@code enable-rcon}）；</li>
 *   <li>兜底：{@code Process.killProcess(Process.myPid())} —— <b>会连同启动器一起结束</b>，
 *       所以只在用户明确点「强制结束」时用。</li>
 * </ol>
 *
 * <h2>四、⚠️ 进程模型：服务端 JVM 与启动器同进程</h2>
 * Android 上一个进程只能创建一次 JVM，而且 {@code JLI_Launch} 是进程内调用。
 * 所以：
 * <ul>
 *   <li>服务端跑起来后，<b>本进程里不能再启动 Minecraft</b>（这正是 Manifest 里
 *       {@code JarLaunchActivity} 用 {@code :jarlaunch} 子进程的原因，见
 *       {@code JarLaunchActivity.java:28-36}）；</li>
 *   <li>{@link #stop(long)} 里「硬杀」用的是结束整个进程 —— 没有「只杀 JVM」的办法。</li>
 * </ul>
 * ★ 因此真正落地时，服务端运行页应当放在独立子进程（例如 {@code :server}）里，
 * 与 {@code JarLaunchActivity} 同一套路。本类已经按「自己就是一个进程」的假设写，
 * 换到子进程里零改动；如果硬放在主进程，用户体验会是「开过服之后必须重启启动器才能玩游戏」。
 *
 * <h2>五、⚠️ {@code launchAPIInstaller} 里那个 {@code setupExitTrap} 是个雷</h2>
 * {@code launchAPIInstaller} 内部会调 {@code setupExitTrap(context)}（{@code JREUtils.java:653}），
 * 它的 native 实现把 {@code "exit"} 符号挂到 {@code custom_exit}（{@code stdio_is.c:67-76}），
 * 而 {@code custom_exit} 回调的 Java 方法是
 * {@code BaseMainActivity.onExit(Context, int)}（{@code stdio_is.c:81-82}），
 * 里面还有一次强制转型：{@code ((BaseMainActivity) context).pojavCallback.onExit(i)}
 * （{@code BaseMainActivity.java:77-79}）。
 * <p>
 * 我们传的是 Application Context，<b>不是</b> {@code BaseMainActivity}，
 * 所以<b>一旦服务端 JVM 里发生 {@code exit()} 调用</b>，那次回调会抛 ClassCastException。
 * <p>
 * <b>影响评估</b>：
 * <ul>
 *   <li>正常关服（控制台 {@code stop}）<b>不走</b> {@code exit()}：
 *       服务端主线程返回 → {@code JLI_Launch} 返回 → {@code launchJVM} 返回退出码
 *       （{@code jre_launcher.c:176} → {@code :183}）。所以主要路径不受影响。</li>
 *   <li>异常路径（EULA 未同意、端口被占、核心崩溃时 {@code System.exit}）会触发该回调。
 *       此时 Java 侧抛异常，但 {@code custom_exit} 之后<b>仍会执行</b>
 *       {@code old_exit(code)}（{@code stdio_is.c:75}），进程照样退出 ——
 *       代价是日志里多一条 ClassCastException。</li>
 *   <li>★ <b>这不是本类能修的东西</b>：{@code JREUtils.java} 与 {@code stdio_is.c}
 *       都属于<b>禁止修改</b>的范围（改了会与队友冲突，而且 native 要重编）。</li>
 * </ul>
 * <b>集成时的正确做法</b>：把服务端放进 {@code :server} 子进程（见上一节）。
 * 这样即使那条回调把该进程弄脏，主进程仍然干净，玩家回到启动器能照常玩游戏。
 */
public final class ServerRuntime {

    private static final String TAG = "QCL-ServerRuntime";

    /** 服务端进程状态。 */
    public enum State {
        /** 还没启动过。 */
        IDLE,
        /** 正在准备（建目录、装管道、拼参数）。 */
        PREPARING,
        /** JVM 已在跑。 */
        RUNNING,
        /** 正在停止（已投递 stop，等它自己退）。 */
        STOPPING,
        /** 已退出（无论退出码）。 */
        STOPPED
    }

    /** 回调：状态与退出码。全部在<b>子线程</b>触发，调用方自己 post 回 UI。 */
    public interface Listener {
        /** 状态变化。 */
        void onStateChanged(State state, String message);

        /** JVM 退出（只在 {@link #launch} 返回后回调一次）。 */
        void onExit(int exitCode);
    }

    /** 简单回调壳，便于调用方只实现关心的部分。 */
    public abstract static class SimpleListener implements Listener {
        @Override
        public void onStateChanged(State state, String message) {
        }

        @Override
        public void onExit(int exitCode) {
        }
    }

    /* ------------------------------ 配置 ------------------------------ */

    /** JRE 目录（含 {@code release} 与 {@code lib/}），如 {@code AppManifest.JAVA_DIR + "/JRE17"}。 */
    public final String javaHome;
    /** 服务端目录（{@code server.properties} / {@code world} / {@code logs} 所在）。 */
    public final String serverDir;
    /** 核心 jar 的文件名（不带路径，相对 serverDir），例如 {@code server.jar}。 */
    public final String jarName;
    /** 启动参数（不含开头的 {@code "java"}，本类会自动补占位）。 */
    private final List<String> baseArgs = new ArrayList<>();
    /** 最大堆（MB）。 */
    private int maxHeapMb = 0;
    /** RCON 端口；0 = 不用 RCON。 */
    private int rconPort = 0;
    /** RCON 密码。 */
    private String rconPassword = null;

    /* ------------------------------ 状态 ------------------------------ */

    private volatile State state = State.IDLE;
    private volatile Listener listener;
    private volatile long startedAtMs;
    private volatile long exitedAtMs;
    private volatile int exitCode = Integer.MIN_VALUE;
    private volatile Thread jvmThread;
    private volatile String lastError;

    /** 只在 launch / stop 之间争用，粒度很粗但足够。 */
    private final Object lock = new Object();

    /**
     * @param javaHome  JRE 目录
     * @param serverDir 服务端目录（必须已存在）
     * @param jarName   核心 jar 文件名
     */
    public ServerRuntime(String javaHome, String serverDir, String jarName) {
        this.javaHome = javaHome;
        this.serverDir = serverDir;
        this.jarName = jarName;
    }

    /** 追加一个 JVM/程序参数。顺序按调用顺序保留。 */
    public ServerRuntime addArg(String arg) {
        if (arg != null && !arg.isEmpty()) {
            this.baseArgs.add(arg);
        }
        return this;
    }

    /** 追加多个参数。 */
    public ServerRuntime addArgs(List<String> args) {
        if (args != null) {
            for (String a : args) {
                addArg(a);
            }
        }
        return this;
    }

    /** 最大堆（MB）；&lt;=0 表示用默认（见 {@link #buildDefaultArgs}）。 */
    public ServerRuntime setMaxHeapMb(int mb) {
        this.maxHeapMb = mb;
        return this;
    }

    /** 配 RCON 后备通道；port &lt;= 0 表示关闭。 */
    public ServerRuntime setRcon(int port, String password) {
        this.rconPort = port;
        this.rconPassword = password;
        return this;
    }

    public ServerRuntime setListener(Listener l) {
        this.listener = l;
        return this;
    }

    public State getState() {
        return state;
    }

    /** 是否在跑（含正在停止 —— 那会儿 JVM 还活着，不能再启一个）。 */
    public boolean isRunning() {
        State s = state;
        return s == State.RUNNING || s == State.STOPPING || s == State.PREPARING;
    }

    /** 是否已经优雅停止中（用户点过停止、还没退）。 */
    public boolean isStopping() {
        return state == State.STOPPING;
    }

    public long getStartedAtMs() {
        return startedAtMs;
    }

    public long getExitedAtMs() {
        return exitedAtMs;
    }

    /** JVM 退出码；还没退出时是 {@link Integer#MIN_VALUE}。 */
    public int getExitCode() {
        return exitCode;
    }

    /** 最近一次错误（启动失败原因），没有则 null。 */
    public String getLastError() {
        return lastError;
    }

    /* =====================================================================
     *  启动
     * ===================================================================== */

    /**
     * 启动服务端。**必须在新线程里调用**（内部虽然自己再开一个线程跑 JVM，
     * 但准备阶段有文件 IO，别占 UI 线程）。
     *
     * @param context 任意 Context（只用 getApplicationContext 的能力）
     * @return 是否成功<b>开始</b>启动（真正的成败看 {@link Listener#onExit}）
     */
    public boolean launch(Context context) {
        if (context == null) {
            return fail("context 为 null");
        }
        synchronized (lock) {
            if (state == State.PREPARING || state == State.RUNNING || state == State.STOPPING) {
                return fail("服务端已在运行中，不能重复启动");
            }
            state = State.PREPARING;
            lastError = null;
            exitCode = Integer.MIN_VALUE;
            exitedAtMs = 0;
        }
        notifyState(State.PREPARING, "准备启动服务端…");

        // ① 前置检查（全部做完再碰 JVM —— JVM 一旦启起来就没法干净回退）
        String checkError = preflight();
        if (checkError != null) {
            return fail(checkError);
        }

        // ② 装 stdin 管道。**必须在 launchJVM 之前**（JVM 启动时才绑定 fd 0）
        boolean stdinOk = ServerProcess.installStdinPipe();
        if (!stdinOk) {
            // 不致命：还能跑，只是停止只能靠 RCON / 强杀。记下来给界面提示。
            Log.w(TAG, "stdin 管道不可用（停止将退到 RCON / 强杀）: "
                    + ServerProcess.stdinFailReason());
        }

        // ③ 拼参数：占位 "java" + 我们的参数
        final ArrayList<String> commands = new ArrayList<>();
        commands.add("java");       // launchAPIInstaller 会在内部 remove(0) 再补 "java"
        commands.addAll(buildDefaultArgs());
        commands.addAll(this.baseArgs);

        final Context appContext = context.getApplicationContext() == null
                ? context : context.getApplicationContext();

        // ★ 先把状态置成 RUNNING 再起线程：JVM 可能极快失败（比如 eula/网络问题），
        //   如果等 start() 之后再置状态，就会把线程已经写好的 STOPPED 覆盖回 RUNNING，
        //   界面从此永远显示「运行中」。所以状态只在这里推进一次，线程只负责收尾。
        synchronized (lock) {
            startedAtMs = System.currentTimeMillis();
            state = State.RUNNING;
        }

        // ④ 起 JVM 线程（launchJVM 阻塞到 JVM 退出）
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                int code = Integer.MIN_VALUE;
                try {
                    Log.i(TAG, "启动服务端 JVM: javaHome=" + javaHome + " dir=" + serverDir);
                    StringBuilder dump = new StringBuilder("服务端 JVM 参数:");
                    for (String a : commands) {
                        dump.append(' ').append(a);
                    }
                    Log.i(TAG, dump.toString());

                    code = JREUtils.launchAPIInstaller(appContext, javaHome, commands, serverDir);
                } catch (Throwable th) {
                    lastError = String.valueOf(th);
                    Log.e(TAG, "launchAPIInstaller 抛异常: " + th, th);
                } finally {
                    exitCode = code;
                    exitedAtMs = System.currentTimeMillis();
                    state = State.STOPPED;
                    notifyState(State.STOPPED, "服务端已退出（exitCode=" + code + "）");
                    Listener l = listener;
                    if (l != null) {
                        try {
                            l.onExit(code);
                        } catch (Throwable ignored) {
                            // 回调里的异常不要影响收尾
                        }
                    }
                }
            }
        }, "qcl-server-jvm");
        t.setPriority(Thread.NORM_PRIORITY);
        synchronized (lock) {
            jvmThread = t;
        }
        t.start();
        notifyState(State.RUNNING, "服务端已启动");
        return true;
    }

    /* =====================================================================
     *  停止
     * ===================================================================== */

    /**
     * 停止服务端的「优雅尝试」：投递 {@code stop}，不等待。
     *
     * <p>调用方应当随后轮询 {@link #isRunning()}；如果超过一段时间还没退，
     * 再问用户要不要 {@link #forceStop(String)}。
     *
     * @return 是否<b>至少投递成功</b>了一条停止指令
     *         （false = stdin 与 RCON 都不可用，或服务端根本没在跑）
     */
    public boolean stop() {
        return requestStop();
    }

    /**
     * 停止服务端，最多等 {@code waitMs} 毫秒。
     *
     * <p>顺序：stdin 的 {@code stop} → RCON 的 {@code stop}。两者都试（stdin 由 MC 的
     * {@code ServerConsoleHandler} 消费，RCON 由 {@code RconClientThread} 消费，
     * 同时发不会互相干扰；先退出的那个让另一个自然失效）。
     *
     * @param waitMs 等待 JVM 退出的时长；0 = 不等
     * @return 是否<b>已确认退出</b>
     */
    public boolean stop(long waitMs) {
        if (state == State.IDLE || state == State.STOPPED) {
            return true;
        }
        requestStop();
        if (waitMs > 0) {
            return awaitExit(waitMs);
        }
        // 不等的时候，只有「已经退了」才算 true
        return state == State.STOPPED;
    }

    /**
     * 只投递停止指令、不改等待语义。
     *
     * @return 是否至少投递成功一条
     */
    private boolean requestStop() {
        if (state == State.IDLE || state == State.STOPPED) {
            return false;
        }
        synchronized (lock) {
            if (state == State.PREPARING || state == State.RUNNING) {
                state = State.STOPPING;
            }
        }
        notifyState(State.STOPPING, "正在停止服务端（存档中，请稍候）…");

        boolean delivered = false;

        // ① stdin（最优：走 MC 自己的控制台处理器，正常存档关服）
        if (ServerProcess.isStdinReady()) {
            if (ServerProcess.sendStdinLine("stop")) {
                delivered = true;
                Log.i(TAG, "已通过 stdin 投递 stop");
            } else {
                Log.w(TAG, "stdin 投递 stop 失败: " + ServerProcess.stdinFailReason());
            }
        }

        // ② RCON（后备；配置了才用）
        if (rconPort > 0) {
            try {
                ServerProcess.RconResult r = ServerProcess.rconCommand(
                        "127.0.0.1", rconPort, rconPassword, "stop", 3000);
                if (r.ok) {
                    delivered = true;
                    Log.i(TAG, "已通过 RCON 投递 stop");
                } else {
                    Log.w(TAG, "RCON 投递 stop 失败: " + r.error);
                }
            } catch (Throwable t) {
                Log.w(TAG, "RCON 异常: " + t);
            }
        }

        if (!delivered) {
            lastError = "没有任何可用的停止通道（stdin 未就绪，RCON 未配置）—— 只能强制结束";
            Log.w(TAG, lastError);
        }
        return delivered;
    }

    /**
     * 阻塞等 JVM 退出（最多 {@code waitMs}）。
     *
     * @return 是否已退出
     */
    public boolean awaitExit(long waitMs) {
        Thread t = this.jvmThread;
        if (t == null) {
            return true;
        }
        try {
            t.join(waitMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return !t.isAlive();
    }

    /**
     * 硬停止 —— <b>会结束整个 App 进程</b>。
     *
     * <p>为什么只能这样：{@code JLI_Launch} 把 JVM 建在<b>当前进程内</b>，
     * Android 没有「只杀这个 JVM」的接口（{@code VMLauncher} 没有任何 destroy 方法）。
     * 而原生层的 {@code exit()} 已经被 {@code setupExitTrap} 用 xhook 挂上
     * （{@code stdio_is.c:84}），走 {@code System.exit} 不一定会真杀。
     *
     * <p>★ 调用前请务必让用户知道「启动器会一起关掉」。
     *
     * @param callSiteTag 只用于日志，说明是谁触发（便于以后排查误触）
     */
    public void forceStop(String callSiteTag) {
        Log.w(TAG, "硬停止服务端（调用点: " + callSiteTag + "）—— 整个进程将被结束");
        lastError = "已强制结束（服务端与启动器在同一进程内，无法单独结束）";
        try {
            ServerProcess.releaseStdinPipe();
        } catch (Throwable ignored) {
            // 忽略
        }
        android.os.Process.killProcess(android.os.Process.myPid());
    }

    /**
     * 给「服务器未响应」时的最后手段：向自己发 SIGTERM。
     *
     * <p>为什么不用 {@code killProcess}：SIGTERM 允许 JVM 的 shutdown hook 跑完
     * （MC 服务端注册了 hook 做关服收尾），比 SIGKILL 温和。
     * 但 App 自身的 {@code onDestroy} 不会走 —— 界面上表现为「突然消失」。
     *
     * <p>★ 仍然会结束整个进程。
     */
    public void signalTerminate() {
        try {
            Os.kill(android.os.Process.myPid(), OsConstants.SIGTERM);
        } catch (ErrnoException e) {
            Log.w(TAG, "SIGTERM 失败，退回 killProcess: " + e);
            android.os.Process.killProcess(android.os.Process.myPid());
        }
    }

    /* =====================================================================
     *  参数拼装
     * ===================================================================== */

    /**
     * 生成默认 JVM / 程序参数。
     *
     * <p>与客户端参数（{@code PojavLauncher.java:185-330}）的差异，逐条说明为什么去掉：
     * <ul>
     *   <li><b>不要</b> {@code -Djava.library.path=<LWJGL natives>}（:205）—— 服务端不加载 LWJGL；</li>
     *   <li><b>不要</b> {@code -Dqcl.pojavexec.*} / {@code -Dorg.lwjgl.*}（:200-203）—— 那是渲染桥；</li>
     *   <li><b>不要</b> Caciocavallo 的 {@code -Xbootclasspath}（{@code Tools.getCacioJavaArgs}）——
     *       那是给远古版本客户端画 AWT 窗口用的，服务端 headless，加载它只会增加启动失败面；</li>
     *   <li><b>不要</b> {@code -Dglfwstub.*}（{@code JREUtils.getJavaArgs:666}）—— 无窗口。</li>
     * </ul>
     * 保留的：
     * <ul>
     *   <li>{@code -Djava.home} / {@code -Duser.home} / {@code -Djava.io.tmpdir} —— 与客户端同样的
     *       自定位需求（Android 上 JVM 猜不到这些路径，见 {@code PojavLauncher.java:206-208}）；</li>
     *   <li>{@code -Dfile.encoding=UTF-8} 等三个编码属性 —— 服务端日志里有中文（motd / 玩家名），
     *       不设会乱码（同 :220-222）；</li>
     *   <li>{@code -Dos.name=Linux} —— 有些插件/核心按 os.name 分支（同 :247）；</li>
     *   <li>{@code -XX:ActiveProcessorCount} —— Android 上 availableProcessors 常被 cgroup 限制读错，
     *       显式给（同 :265）；</li>
     *   <li>{@code -Dlog4j2.formatMsgNoLookups=true} —— <b>必须保留</b>：
     *       MC 1.8~1.17 的服务端带 log4j 2.0~2.14，没有这个开关就是 Log4Shell 靶子（同 :277）；</li>
     *   <li>{@code -Dcom.sun.management.jmxremote} 之类<b>不加</b> —— 服务端用不上。</li>
     * </ul>
     */
    private List<String> buildDefaultArgs() {
        List<String> a = new ArrayList<>();

        // —— 堆 ——
        int heap = this.maxHeapMb;
        if (heap <= 0) {
            heap = defaultHeapMb();
        }
        a.add("-Xmx" + heap + "M");
        // 初始堆给小一点：Android 上大 -Xms 会让「刚点启动」就申请一大块内存，容易被 LMK 盯上
        a.add("-Xms" + Math.max(256, Math.min(heap, heap / 2)) + "M");

        // —— 路径自定位（与客户端一致，见 PojavLauncher.java:206-208）——
        a.add("-Djava.home=" + javaHome);
        a.add("-Duser.home=" + serverDir);
        a.add("-Djava.io.tmpdir=" + serverDir + "/tmp");

        // —— 编码与本地化 ——
        a.add("-Dfile.encoding=UTF-8");
        a.add("-Dstdout.encoding=UTF-8");
        a.add("-Dstderr.encoding=UTF-8");
        a.add("-Dsun.stdout.encoding=UTF-8");
        a.add("-Dsun.stderr.encoding=UTF-8");

        // —— 平台伪装：JVM 在 Android 上自报 "Linux" 未必准确（内核是 Linux，libc 是 bionic）——
        a.add("-Dos.name=Linux");
        a.add("-Dos.version=Android");

        // —— CPU ——
        try {
            a.add("-XX:ActiveProcessorCount=" + Runtime.getRuntime().availableProcessors());
        } catch (Throwable ignored) {
            // 取不到就不加
        }

        // —— 安全：Log4Shell ——
        a.add("-Dlog4j2.formatMsgNoLookups=true");

        // —— 性能：服务端不需要 JIT 预热优化以外的东西；关掉偏向锁在 17+ 已无意义，不加 ——

        // —— 程序参数：核心 jar + nogui ——
        a.add("-jar");
        a.add(jarName);
        // ★ nogui 必须加：不加的话 MC 会尝试 new ServerGUI()（AWT），在 Android headless 上直接抛
        //   HeadlessException 退出。1.14+ 其实自动无 GUI，但加上无害且对老版本必需。
        a.add("nogui");

        return a;
    }

    /** 根据设备内存给一个保守的默认堆（照 {@code MemoryUtils} 的口径，但更省）。 */
    private int defaultHeapMb() {
        try {
            long totalMb = -1;
            // 用 /proc/meminfo 而不是 ActivityManager：不依赖 Context，且更接近真实可用
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader("/proc/meminfo"));
            try {
                String line;
                while ((line = r.readLine()) != null) {
                    if (line.startsWith("MemTotal:")) {
                        String digits = line.replaceAll("[^0-9]", "");
                        if (!digits.isEmpty()) {
                            totalMb = Long.parseLong(digits) / 1024L;
                        }
                        break;
                    }
                }
            } finally {
                r.close();
            }
            if (totalMb > 0) {
                // 设备总内存的 1/3，夹在 [512, 3072]：服务端比客户端吃内存少，但世界生成/区块加载很吃
                long want = totalMb / 3L;
                if (want < 512) {
                    want = 512;
                }
                if (want > 3072) {
                    want = 3072;
                }
                return (int) want;
            }
        } catch (Throwable ignored) {
            // 读不到就走下面的兜底
        }
        return 1024;
    }

    /* =====================================================================
     *  内部
     * ===================================================================== */

    /** 启动前的静态检查。返回 null 表示通过。 */
    private String preflight() {
        if (javaHome == null || javaHome.isEmpty()) {
            return "没有指定 Java 运行库目录";
        }
        File jh = new File(javaHome);
        if (!jh.isDirectory()) {
            return "Java 运行库目录不存在: " + javaHome;
        }
        // release 文件：JREUtils 的 initJavaRuntime 不读它，但 PojavLauncher 用它做完整性校验
        // （PojavLauncher.java:56-60）。这里同样校验，早点给出可读的错误。
        File release = new File(jh, "release");
        if (!release.isFile()) {
            return "Java 运行库不完整（缺 " + release.getAbsolutePath() + "），请到「设置 → Java 运行时」重装";
        }
        String libjvm = JREUtils.getJvmLibDir(javaHome) + "/libjvm.so";
        if (!new File(libjvm).isFile()) {
            return "Java 运行库不完整（缺 " + libjvm + "）";
        }

        if (serverDir == null || serverDir.isEmpty()) {
            return "没有指定服务端目录";
        }
        File sd = new File(serverDir);
        if (!sd.isDirectory()) {
            return "服务端目录不存在: " + serverDir;
        }
        if (jarName == null || jarName.isEmpty()) {
            return "没有指定服务端核心 jar";
        }
        File jar = new File(sd, jarName);
        if (!jar.isFile()) {
            return "找不到服务端核心: " + jar.getAbsolutePath();
        }
        // eula.txt 必须先接受，否则 MC 会直接退出并提示 "You need to agree to the EULA"
        File eula = new File(sd, "eula.txt");
        if (!eula.isFile()) {
            return "缺少 eula.txt（请先同意 Minecraft EULA，或用 ServerInstallTask 生成）";
        }
        return null;
    }

    private boolean fail(String message) {
        lastError = message;
        state = State.STOPPED;
        Log.e(TAG, "启动失败: " + message);
        notifyState(State.STOPPED, "启动失败: " + message);
        return false;
    }

    private void notifyState(State s, String message) {
        Listener l = this.listener;
        if (l == null) {
            return;
        }
        try {
            l.onStateChanged(s, message);
        } catch (Throwable ignored) {
            // 回调异常不要影响状态机
        }
    }

    /* =====================================================================
     *  调试/展示辅助
     * ===================================================================== */

    /** 拼一份「将执行的命令行」用于界面展示与排错（不含占位 java）。 */
    public List<String> describeCommandLine() {
        List<String> out = new ArrayList<>();
        out.add("java");
        out.addAll(buildDefaultArgs());
        out.addAll(baseArgs);
        return Collections.unmodifiableList(out);
    }
}
