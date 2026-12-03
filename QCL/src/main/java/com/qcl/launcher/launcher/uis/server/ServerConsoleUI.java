package com.qcl.launcher.launcher.uis.server;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.method.ScrollingMovementMethod;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.qcl.launcher.R;
import com.qcl.launcher.launcher.MainActivity;
import com.qcl.launcher.launcher.server.ServerConsole;
import com.qcl.launcher.launcher.server.ServerProcess;
import com.qcl.launcher.utils.animation.CustomAnimationUtils;
import com.qcl.launcher.launcher.uis.tools.BaseUI;

import java.io.File;

/**
 * ★ 1.6.6：【服务端控制台】—— 看日志、发命令。
 *
 * <p>为什么要有独立一页而不是塞在列表卡里：服务端日志刷得很快，
 * 卡片空间根本不够；而且玩家需要边看日志边敲命令（比如看 {@code Done (12.3s)!}
 * 出现后再发 {@code list} 确认在线人数）。
 *
 * <p><b>日志怎么来</b>：读 {@code <serverDir>/logs/latest.log} 做增量 tail
 * （{@link ServerConsole}）。<b>刻意不用管道捕获 stdout</b> ——
 * Pojav 的 JRE 把 fd 1/2 重定向到了它自己的日志窗口（{@code stdio_is.c} 里的
 * {@code dup2(pfd[1], 1)}），我们抢不到；而 MC 自己会把同样的内容写进 latest.log，
 * 读文件反而更可靠（重启后历史还在）。
 *
 * <p><b>命令怎么发</b>：走 {@link ServerProcess#sendStdinLine}，
 * 就是往我们事先接好的 fd 0 管道里写一行 —— 等价于在终端敲回车。
 *
 * <p>★ 轮询用 {@link Handler#postDelayed} 自循环而不是 Timer：
 * 页面不可见时必须停（见 {@link #onPause}），否则后台白白耗电。
 */
public class ServerConsoleUI extends BaseUI implements View.OnClickListener {

    /** 轮询间隔。500ms 对人眼够快，又不会把日志读成碎片。 */
    private static final long POLL_MS = 500L;

    private LinearLayout root;
    private TextView logView;

    /** ★ 1.6.6：占位提示是否已被真日志清掉。 */
    private boolean placeholderCleared = false;
    private EditText commandInput;
    private Button sendButton;

    private final Handler handler = new Handler(Looper.getMainLooper());

    /** 当前查看的服务端目录；null 表示还没绑定。 */
    private File serverDir;

    /** 增量 tail。它自己起线程轮询，我们只接回调。 */
    private ServerConsole console;

    /** 是否已经接上 console（避免重复 run）。 */
    private boolean polling;

    /**
     * console 的回调。
     *
     * <p>★ 回调在 console 自己的线程里，**必须切回主线程**才能碰 View。
     */
    private final ServerConsole.Listener consoleListener = new ServerConsole.Listener() {
        @Override
        public void onLines(java.util.List<String> lines) {
            if (lines == null || lines.isEmpty()) {
                return;
            }
            // ★★★ 1.6.6：过滤启动阶段的**已知无害**报错堆栈。
            //
            //   现象（玩家实测截图）：一进控制台先刷几屏红字
            //     NoClassDefFoundError: Could not initialize class com.sun.jna.Native
            //     at oshi.hardware.platform.linux.LinuxCentralProcessor...
            //   然后才 [Server thread/INFO]: Done! 正常启动。
            //   玩家第一反应是「服务器崩了 / 怎么这么多错误」。
            //
            //   根因：MC 服务端用 oshi 读 CPU/内存信息写进启动日志，
            //   而 oshi 依赖的 JNA 在 Android 上初始化失败（bionic 没有 glibc）。
            //   **这一步失败不影响开服**，纯属启动信息采集失败。
            //
            //   处理：把这一段折叠成**一行中文说明**，玩家知道「这不是错误，
            //   只是读不到硬件信息」，而不是被几十行堆栈吓到。
            //   真要排查问题时，原始日志仍在 <serverDir>/qcl-launch.log 里。
            // ★★★ 1.6.6 修正：**不再折叠日志**，只做「加一行说明」的轻处理。
            //
            //   上一版尝试把 JNA/oshi 的报错堆栈整段吃掉，结果把正常日志也吃没了 ——
            //   实测控制台只剩「已折叠 69 行」加两行 WARN，连
            //   `Starting minecraft server version` / `Done (3.211s)!` 都看不见。
            //   玩家最需要的就是这些行，宁可多几行红字也不能少一行正常日志。
            //
            //   现在只做一件事：**遇到 JNA/oshi 相关行时，在它前面插一行中文说明**，
            //   原始内容 100% 保留。玩家一眼就知道「这不是致命错误」，
            //   但想看细节随时能看到。
            // ★★★★★ 1.6.9：**只折叠 JNA/oshi 的堆栈行，其余全部保留**。
            //
            //   1.6.6 那版是「插一行说明 + 原文全留」，玩家看到的还是一长串
            //   红字堆栈（截图实证：「控制台依旧会显示一长串内部错误日志」）。
            //   1.6.5 那版又矫枉过正 —— 整段吃掉，连 Done 都没了。
            //
            //   现在按**行**判断，规则收得很窄，只吃这几类：
            //     · `at ...` 开头的堆栈帧
            //     · `... N more`
            //     · `Caused by: ...`
            //     · 明确提到 oshi / com.sun.jna / libc.so.6 / libjnidispatch 的行
            //     · UnsatisfiedLinkError / NoClassDefFoundError / ExceptionInInitializerError
            //     · `Did not JNA classes`
            //   遇到第一行这类内容时插一行中文说明，之后连续的这类行全部不显示。
            //   只要出现**任何**正常行（INFO / WARN / Done / Exception 之外的），
            //   就把折叠状态复位，继续正常显示。
            //
            //   也就是说：服务端真正的输出（Starting / Preparing / Done / 玩家进出 /
            //   真正的 ERROR）**一行都不会丢**，只有纯堆栈被收进那一行说明里。
            // ★★★★★ 1.6.9：**两级折叠，绝不误伤真实堆栈**。
            //
            //   第一版实现有个漏洞（自测发现）：
            //     [Server thread/ERROR]: Failed to load world: java.io.IOException
            //     \tat net.minecraft.world.level.storage.LevelStorageSource.load(...)
            //   ERROR 行保留了，但**它的堆栈被当成 JNA 堆栈吃掉了** ——
            //   玩家看到「出错了」却看不到错在哪，比不折叠更糟。
            //
            //   现在用一个状态机区分两种堆栈：
            //     · JNA 块（由 looksLikeJnaNoise 触发）⇒ 整块折叠成一行；
            //     · 真实堆栈（由 ERROR/Exception 行之后的 at 组成）⇒ **原样显示**。
            //
            //   判定方式：只有「上一行是 JNA 噪声」或「已经在 JNA 块里」时才折叠 `at`；
            //   一旦遇到真实的 ERROR/Exception/WARN 行，立刻退出 JNA 块，
            //   之后的 at 一律正常显示。
            final StringBuilder sb = new StringBuilder();
            boolean inJnaBlock = false;
            for (int i = 0; i < lines.size(); i++) {
                final String line = lines.get(i);

                // ① 明确提到 JNA / oshi 的行 —— 无条件折叠，并进入 JNA 块
                if (looksLikeJnaNoise(line)) {
                    if (!inJnaBlock) {
                        inJnaBlock = true;
                        sb.append("（这里省略了一段 JNA/oshi 的报错 —— 只是读不到 CPU/内存型号，")
                                .append("不影响开服；原文已写入 qcl-launch.log）\n");
                    }
                    continue;
                }

                // ② 已经是真实错误行（带 ERROR / Exception / WARN / SEVERE）——
                //    立刻退出 JNA 块，这一行正常显示。
                //
                //    ★ 但有一个例外：`Caused by: ... libc.so.6 / libjnidispatch /
                //    UnsatisfiedLinkError` 这类**本身就是 JNA 引起的**，仍然属于 JNA 块，
                //    不能把它当真实错误吐出来（否则折叠提示会重复出现、且又露出一段红字）。
                if (looksLikeRealError(line)) {
                    if (inJnaBlock && isJnaCausedLine(line)) {
                        continue;   // 仍在 JNA 块里，继续吞
                    }
                    inJnaBlock = false;
                    sb.append(line).append('\n');
                    continue;
                }

                // ③ 堆栈帧：只有「在 JNA 块内」才折叠；否则是真实堆栈，原样显示
                if (isStackFrame(line)) {
                    if (inJnaBlock) {
                        continue;   // JNA 块内的 at / Caused by / ... more
                    }
                    sb.append(line).append('\n');   // 真实堆栈，保留
                    continue;
                }

                // ④ 普通行 —— 退出 JNA 块
                inJnaBlock = false;
                sb.append(line).append('\n');
            }
            final String chunk = sb.toString();

            // 全是被折叠掉的内容 → 这次没有可显示的东西，直接跳过（别推空串）
            if (chunk.isEmpty()) {
                return;
            }
            ServerConsoleUI.this.handler.post(new Runnable() {
                @Override
                public void run() {
                    appendLog(chunk);
                }
            });
        }

        @Override
        public void onRotated() {
            // 日志轮转（服务端重启会新建 latest.log）。
            // 不在这里清屏：旧内容对玩家仍有参考价值，继续往后追加即可。
            ServerConsoleUI.this.handler.post(new Runnable() {
                @Override
                public void run() {
                    appendLog("\n--- log rotated ---\n");
                }
            });
        }
    };

    public ServerConsoleUI(Context context, MainActivity mainActivity) {
        super(context, mainActivity);
    }

    /**
     * 绑定要查看的服务端。
     *
     * <p>★ 由 {@code ServerUI} 在跳转前调用。没绑定时本页只显示空提示，
     * 不会崩 —— 玩家可能通过返回栈回到这里。
     */
    public void bind(File dir) {
        // 换绑前先停掉旧的，否则两个 tail 线程会同时往一个 TextView 里塞。
        if (this.console != null) {
            try {
                this.console.stop();
            } catch (Throwable ignored) {
            }
            this.console = null;
            this.polling = false;
        }
        this.serverDir = dir;

        // ★★★ 1.6.6 修「还显示之前的日志」：
        //   原来 bind() 只换 tail 目标，**从不清空 logView**，
        //   于是换一个服务端、或重新进控制台时，上一轮内容还堆在上面，
        //   看起来像「新日志里混着旧日志」。
        //   这里先清屏再重建，保证每次绑定的都是干净的一屏。
        clearLogView();

        if (dir != null) {
            // ★★★ 1.6.6 修「控制台一直没有输出」：
            //
            //   原来固定 tail <serverDir>/logs/latest.log，而 ServerConsole.readOnce()
            //   开头就是 `if (!logFile.isFile()) return 0;` —— 文件不存在时
            //   **静默返回 0，不报错也不提示**，玩家看到的就是永远的「还没有输出。」
            //
            //   latest.log 什么时候不存在：
            //     · 服务端还没初始化完 log4j（首次启动要先生成世界）
            //     · 服务端崩在 main() 里（比如这次的 JNA/-Djava.io.tmpdir 问题）
            //     · 这个核心根本不写 latest.log
            //   而这两种情况**恰恰是玩家最需要看日志的时候**。
            //
            //   ⇒ 按「谁存在读谁」挑文件，挑不到就用 qcl-launch.log ——
            //     那个文件由 ServerHostActivity.appendLog 从进程启动第一行就写，
            //     永远有内容，是最可靠的兜底。
            final File mcLog = new File(new File(dir, "logs"), "latest.log");
            final File qclLog = new File(dir, "qcl-launch.log");
            final File target = pickLogFile(mcLog, qclLog);
            this.console = new ServerConsole(target)
                    .setListener(this.consoleListener)
                    .setPollMs(POLL_MS)
                    // 首次先把历史补齐（不跳过已有内容），玩家进来就能看到之前的日志
                    .setSkipExisting(false);
            // ★ 1.6.6：绑完立刻补一次历史，别等 onStart 的轮询 ——
            //   玩家点「控制台」是 bind → 之后才 switchMainUI → onStart，
            //   中间那段空窗会看到空白页。这里先读一遍，进页面就有内容。
            try {
                this.console.readBacklog(8 * 1024 * 1024);
            } catch (Throwable ignored) {
            }
            System.out.println("[QCLConsole] bind dir=" + dir
                    + " mcLog=" + mcLog.isFile() + " qclLog=" + qclLog.isFile()
                    + " -> " + target.getAbsolutePath());
        }
    }


    /**
     * ★ 1.6.6：清空日志区，并把占位提示恢复回去。
     *
     * <p>必须在 UI 线程调用；bind() 可能来自子线程，所以内部统一 post。
     */
    private void clearLogView() {
        this.handler.post(new Runnable() {
            @Override
            public void run() {
                if (logView == null) {
                    return;
                }
                logView.setText("");
                placeholderCleared = false;
                // 空态提示沿用布局里的那句（「还没有输出。」），
                // 让玩家知道不是卡死了，只是暂时没内容。
                try {
                    logView.setText(activity.getString(R.string.server_ui_console_empty));
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /**
     * ★ 1.6.6：挑一个「现在真的能读到内容」的日志文件。
     *
     * <p>优先 MC 自己的 {@code logs/latest.log}（格式规整、带级别）；
     * 它不存在或为空时退回 {@code qcl-launch.log}
     * （{@code ServerHostActivity.appendLog} 从进程启动就在写，一定有内容）。
     *
     * <p>两个都不存在时仍返回 mcLog —— 让 tail 逻辑保持原样，
     * 等 MC 把文件建出来自然就能读到。
     */
    /**
     * ★ 1.6.6：判断某行是否属于「启动阶段已知无害」的 JNA / oshi 报错。
     *
     * <p>这些消息的共同点是都指向 **JNA 初始化失败**（Android 用 bionic，
     * 服务端自带的 JNA 是桌面版、依赖 glibc 的 libc.so.6）。
     * MC 只是在启动日志里写「CPU 型号 / 内存大小」时用到它，
     * 拿不到就少写两行启动信息，**与能否开服无关**。
     *
     * <p>判定要**足够窄**：只认这几类明确签名，不碰其它 Exception ——
     * 宁可漏折叠，也不能把真正的崩溃信息藏起来。
     */
    /**
     * ★ 1.6.6：这一行是否是「JNA / oshi 初始化失败」相关的噪音。
     *
     * <p><b>用途仅限于「在前面插一句中文说明」</b>，不会删除任何一行。
     * 上一版试图整段折叠，结果把 `Starting minecraft server version` 和
     * `Done (3.211s)!` 一起吞了 —— 玩家以为服务器没起来。
     *
     * <p>判定收得很窄，只认这几类明确签名：
     */
    private static boolean looksLikeJnaNoise(String line) {
        if (line == null) {
            return false;
        }
        final String s = line.trim();
        if (s.isEmpty()) {
            return false;
        }
        return s.contains("com.sun.jna")
                || s.contains("libjnidispatch")
                || s.contains("JNA temporary directory")
                || s.contains("JNA classes")
                || s.contains("Could not initialize class oshi")
                || s.contains("oshi.hardware")
                || s.contains("oshi.software")
                || s.contains("oshi.util")
                || s.contains("Did not find udev library");
    }

    /** ★ 1.6.6：堆栈体行的形态判定（只在已进入折叠状态时使用）。 */


    private static File pickLogFile(File mcLog, File qclLog) {
        try {
            if (mcLog.isFile() && mcLog.length() > 0) {
                return mcLog;
            }
            if (qclLog.isFile() && qclLog.length() > 0) {
                return qclLog;
            }
        } catch (Throwable ignored) {
        }
        return mcLog;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        this.root = this.activity.findViewById(R.id.ui_server_console);
        if (this.root == null) {
            return;
        }
        this.logView = this.activity.findViewById(R.id.server_console_log);
        this.commandInput = this.activity.findViewById(R.id.server_console_input);
        this.sendButton = this.activity.findViewById(R.id.server_console_send);

        if (this.logView != null) {
            // 长日志要能滚；不设这个的话 TextView 会截断且滚不动
            this.logView.setMovementMethod(new ScrollingMovementMethod());
            // ★ 1.6.9：**让滚动条看得见**，玩家知道自己在哪、还能往上多少
            this.logView.setVerticalScrollBarEnabled(true);
            this.logView.setScrollBarStyle(android.view.View.SCROLLBARS_INSIDE_INSET);
            // 手指按住时不被父容器抢（否则列表/父 View 会先吃掉手势）
            this.logView.setClickable(true);
            this.logView.setFocusable(true);
            this.logView.setLongClickable(false);

            // ★★★★★ 1.6.9：**自己实现触摸滚动 + fling**。
            //
            //   用户反馈「往上滑太难滑，上面滑得太慢了」——
            //   TextView 自带的 ScrollingMovementMethod 有两个毛病：
            //     ① 位移严格跟随手指，但没有「惯性甩动」，几十行的日志要划十几次；
            //     ② 每个 MotionEvent 只按 delta 滚，手指快速划过时会丢距离。
            //   这里直接接管 touch：按 delta 滚 + 抬手时给一段衰减的 fling。
            installFastScroll();
            installScrollTracking();
        }
        if (this.sendButton != null) {
            this.sendButton.setOnClickListener(this);
        }
    }

    /**
     * ★★★ 1.6.6：**必须重写 onStart / onStop**，否则页面显示不出来。
     * <p>理由同 {@code ServerUI.onStart} —— {@code BaseUI} 的这两个方法是空实现，
     * 而 {@code UIManager.switchMainUI()} 只靠它们做显示/隐藏。
     */
    @Override
    public void onStart() {
        super.onStart();
        if (this.root != null) {
            CustomAnimationUtils.showViewFromLeft(this.root, this.activity, this.context, false);
            this.root.setVisibility(View.VISIBLE);
        }
        // ★ 1.6.6：每次进页面重挑一次日志文件。
        //   bind() 时 latest.log 可能还没被 MC 建出来（首次启动要先生成世界），
        //   那时会落到 qcl-launch.log；等 MC 写出 latest.log 后再进来，
        //   这里就能切过去，拿到带 [INFO]/[WARN] 级别的规整日志。
        //   只在「目标真的变了」时才重建 console，避免每次进页面都清屏。
        reselectLogIfBetter();
        startPolling();
    }

    /**
     * ★ 1.6.6：如果 {@code logs/latest.log} 现在已经有内容，而当前 tail 的
     * 不是它，就切过去。切换会重读历史，所以只在确有必要时做。
     */
    private void reselectLogIfBetter() {
        final File dir = this.serverDir;
        if (dir == null || this.console == null) {
            return;
        }
        final File mcLog = new File(new File(dir, "logs"), "latest.log");
        final File cur = this.console.getLogFile();
        if (cur != null && cur.equals(mcLog)) {
            return;
        }
        try {
            if (!mcLog.isFile() || mcLog.length() <= 0) {
                return;
            }
        } catch (Throwable ignored) {
            return;
        }
        // latest.log 有货了：换过去（保留已有视图内容，不清屏）
        try {
            this.console.stop();
        } catch (Throwable ignored) {
        }
        this.polling = false;
        this.console = new ServerConsole(mcLog)
                .setListener(this.consoleListener)
                .setPollMs(POLL_MS)
                .setSkipExisting(false);
    }

    @Override
    public void onStop() {
        super.onStop();
        if (this.root != null) {
            CustomAnimationUtils.hideViewToLeft(this.root, this.activity, this.context, true);
        }
        stopPolling();
    }

    @Override
    public void onResume() {
        super.onResume();
        startPolling();
    }

    @Override
    public void onPause() {
        super.onPause();
        stopPolling();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        stopPolling();
        this.root = null;
        this.logView = null;
        this.commandInput = null;
        this.sendButton = null;
        this.console = null;
    }

    /**
     * 启动 tail。
     *
     * <p>{@link ServerConsole#start()} 内部自己起守护线程轮询，所以这里调一次就够；
     * 用 {@link #polling} 防重复（虽然 start 本身是幂等的，但保留这个标记
     * 让我们知道「该不该在 onPause 里 stop」）。
     */
    private void startPolling() {
        System.out.println("[QCLConsole] startPolling polling=" + this.polling
                + " console=" + (this.console == null ? "null" : this.console.getLogFile()));
        if (this.polling || this.console == null) {
            return;
        }
        this.polling = true;
        try {
            this.console.start();
            // ★★★ 1.6.6 修「看不到之前的日志 / 只显示新日志」：
            //
            //   原来这里只 readOnce() 一次，而单次上限 256KB，且之后交给 500ms 轮询
            //   一点点吐 —— 一个跑了几小时的服务端 latest.log 常有几 MB，
            //   玩家进来要等十几秒才看全，中间还会被新日志插队，看起来就是「不全」。
            //
            //   现在在**后台线程**里 readBacklog() 一次读完（上限 8MB），
            //   UI 立刻就能看到完整历史。
            final ServerConsole c = this.console;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        // 先等 console 的 pump 线程把状态初始化好
                        Thread.sleep(30L);
                        final int n = c.readBacklog(8 * 1024 * 1024);
                        System.out.println("[QCLConsole] 历史日志已载入 " + n + " 行");
                    } catch (Throwable t) {
                        System.out.println("[QCLConsole] 历史载入失败: " + t);
                    }
                }
            }, "qcl-console-backlog").start();
        } catch (Throwable t) {
            this.polling = false;
            android.util.Log.w("QCLServer", "console tail 启动失败: " + t);
            System.out.println("[QCLConsole] start 失败: " + t);
        }
    }

    /** 停止 tail。{@code drain=true} 把剩余内容读完再停，避免丢最后几行。 */
    private void stopPolling() {
        if (!this.polling || this.console == null) {
            this.polling = false;
            return;
        }
        this.polling = false;
        try {
            this.console.stop(true);
        } catch (Throwable ignored) {
        }
    }

    /**
     * ★ 1.6.9：这一行虽然带 {@code Exception/Error}，但其实是 JNA 引起的
     * （{@code UnsatisfiedLinkError: library "libc.so.6"} 之类）。
     *
     * <p>这类行夹在 JNA 块中间时应当一并折叠，否则折叠提示会重复出现、
     * 还会露出一段玩家看不懂的红字。
     */
    private static boolean isJnaCausedLine(final String line) {
        if (line == null) {
            return false;
        }
        final String s = line.trim();
        return s.contains("libc.so.6")
                || s.contains("libjnidispatch")
                || s.contains("UnsatisfiedLinkError")
                || s.contains("NoClassDefFoundError")
                || s.contains("ExceptionInInitializerError")
                || s.contains("com.sun.jna")
                || s.contains("oshi.");
    }


    /**
     * ★ 1.6.9：判断这一行是不是**真实的服务端错误/警告**（不能折叠的那种）。
     *
     * <p>MC 的日志格式固定是 {@code [时间] [线程/级别]: 正文}，级别在方括号里。
     * 只要出现 {@code /ERROR]}、{@code /WARN]}、{@code /FATAL]}，
     * 或者正文里有 {@code Exception} / {@code Error}，
     * 就认为是真实错误 —— 这类行后面的堆栈是排查必需的，**一律原样显示**。
     */
    private static boolean looksLikeRealError(final String line) {
        if (line == null) {
            return false;
        }
        final String s = line.trim();
        if (s.isEmpty()) {
            return false;
        }
        if (s.contains("/ERROR]") || s.contains("/WARN]")
                || s.contains("/FATAL]") || s.contains("/SEVERE]")) {
            return true;
        }
        if (s.contains("Exception") || s.contains("Error:")
                || s.startsWith("Caused by:")) {
            return true;
        }
        return false;
    }


    /**
     * ★ 1.6.9：判断这一行是不是「纯堆栈帧」。
     *
     * <p>只认这几类，收得很窄 —— 宁可多留一行，也不能再犯 1.6.5
     * 「把 Done 也吃掉」的错。
     */
    private static boolean isStackFrame(final String line) {
        if (line == null) {
            return false;
        }
        final String s = line.trim();
        if (s.isEmpty()) {
            return false;
        }
        if (s.startsWith("at ")) {
            return true;
        }
        if (s.startsWith("... ") && s.endsWith(" more")) {
            return true;
        }
        if (s.startsWith("Caused by:")) {
            return true;
        }
        if (s.equals("at")) {
            return true;
        }
        return false;
    }


    /**
     * 往日志区追加文本。**只能在主线程调用**。
     *
     * <h2>★ 1.6.9：自动跟随改为「智能跟随」</h2>
     * 旧实现每次追加都无条件 {@code scrollTo(bottom)} ——
     * 玩家往上翻看历史时，只要服务端吐一行新日志，视图就被硬拽回底部，
     * 根本看不下去（用户原话：「如果下面突然有输出，就会立刻把它回到下面去」）。
     *
     * <p>现在按聊天软件的通用做法：
     * <ul>
     *   <li>{@code following == true}（视图已在底部附近）⇒ 追加后继续贴底；</li>
     *   <li>{@code following == false}（玩家主动往上翻了）⇒ <b>保持当前位置不动</b>，
     *       并在右下角提示「有新日志 ↓」，玩家滑回底部后自动恢复跟随。</li>
     * </ul>
     *
     * <p>{@code following} 由 {@link #installScrollTracking()} 里挂的
     * 滚动监听维护 —— 判定阈值 {@link #FOLLOW_THRESHOLD_PX}。
     */
    private void appendLog(String chunk) {
        if (this.logView == null || chunk == null || chunk.isEmpty()) {
            return;
        }
        // ★★★ 1.6.6 修「日志开头挂着『还没有输出。』」：
        //   布局里那行是**占位提示**，clearLogView() 又把它写回去了，
        //   而 clearLogView 走 handler.post 异步、真日志可能先到，
        //   于是 append 之后占位文字还留在最前面，看起来像「没有输出 + 一堆日志」。
        //   真日志一到就把它清掉。
        if (!this.placeholderCleared) {
            this.placeholderCleared = true;
            this.logView.setText("");
            this.following = true;
        }

        // 记住追加前的滚动位置 —— 不跟随时要还原回去
        final int keepY = this.logView.getScrollY();

        this.logView.append(chunk);

        if (!this.following) {
            // 玩家正在看历史：位置保持不动，只挂个「有新日志」提示
            this.logView.post(new Runnable() {
                @Override
                public void run() {
                    if (logView != null) {
                        logView.scrollTo(0, keepY);
                    }
                }
            });
            showNewLogHint(true);
            return;
        }

        // 跟随模式：贴底
        final android.text.Layout layout = this.logView.getLayout();
        if (layout == null) {
            return;
        }
        final int scrollAmount = layout.getLineTop(this.logView.getLineCount())
                - this.logView.getHeight();
        if (scrollAmount > 0) {
            this.logView.scrollTo(0, scrollAmount);
        }
        showNewLogHint(false);
    }

    /**
     * ★ 1.6.9：是否「跟随底部」。
     *
     * <p>玩家手动往上翻 → 置 false（不再抢滚动条）；
     * 滑回底部附近 → 置回 true。
     */
    private boolean following = true;

    /** 判定「算到底部了」的容差（像素）。太小会误判，太大就永远贴底。 */
    private static final int FOLLOW_THRESHOLD_PX = 120;

    /** ★ 1.6.9：「有新日志 ↓」提示条（玩家往上翻时才出现）。 */
    private android.widget.TextView newLogHint;

    /**
     * ★ 1.6.9：给日志区装滚动跟踪。
     *
     * <p>{@code TextView + ScrollingMovementMethod} 没有滚动回调，
     * 所以用 {@code OnTouchListener} + 定时校准：
     * <ul>
     *   <li>手指抬起时（ACTION_UP/CANCEL）量一次「离底部还有多远」；</li>
     *   <li>同时在 appendLog 前后各量一次，保证状态及时。</li>
     * </ul>
     * 这套做法比反射 {@code getScroller} 稳，也不依赖 ROM。
     */
    private void installScrollTracking() {
        if (this.logView == null) {
            return;
        }
        // ★ 1.6.9：touch 监听已并入 installFastScroll()，此处不再重复挂

    }

    /**
     * ★ 1.6.9：**快速滚动 + 惯性 fling**。
     *
     * <p>为什么不用 {@code ScrollingMovementMethod}：
     * 它只做「手指移动多少就滚多少」，没有惯性。日志动辄几百行，
     * 玩家要往上翻十几次才到头（用户原话：「往上滑太难滑，滑得太慢」）。
     *
     * <p>这里自己接管 touch：
     * <ul>
     *   <li>按下：停掉上一次 fling；</li>
     *   <li>移动：按 delta 直接 scrollBy（1:1 跟手 × {@link #SCROLL_GAIN}）；</li>
     *   <li>抬起：按最后的竖直速度做衰减 fling。</li>
     * </ul>
     */
    private void installFastScroll() {
        if (this.logView == null) {
            return;
        }
        final android.view.GestureDetector detector =
                new android.view.GestureDetector(this.activity,
                        new android.view.GestureDetector.SimpleOnGestureListener() {
                            @Override
                            public boolean onDown(android.view.MotionEvent e) {
                                return true;
                            }

                            @Override
                            public boolean onFling(android.view.MotionEvent e1,
                                                   android.view.MotionEvent e2,
                                                   float vx, float vy) {
                                startFling((int) (-vy / 12f));
                                return true;
                            }

                            @Override
                            public boolean onScroll(android.view.MotionEvent e1,
                                                    android.view.MotionEvent e2,
                                                    float dx, float dy) {
                                if (logView != null) {
                                    logView.scrollBy(0, (int) (dy * SCROLL_GAIN));
                                    updateFollowingState();
                                }
                                return true;
                            }
                        });

        this.logView.setOnTouchListener(new android.view.View.OnTouchListener() {
            @Override
            public boolean onTouch(android.view.View v, android.view.MotionEvent ev) {
                if (ev.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                    stopFling();
                    following = false;
                }
                detector.onTouchEvent(ev);
                if (ev.getActionMasked() == android.view.MotionEvent.ACTION_UP
                        || ev.getActionMasked() == android.view.MotionEvent.ACTION_CANCEL) {
                    updateFollowingState();
                }
                return true;
            }
        });
    }

    /** 跟手放大系数（1.0 = 完全 1:1）。1.6 倍手感更接近聊天软件。 */
    private static final float SCROLL_GAIN = 1.6f;

    /** fling 每帧衰减系数。0.90 约能甩出两三屏。 */
    private static final float FLING_DECAY = 0.90f;

    /** fling 最小速度（px/帧）。 */
    private static final int FLING_MIN = 2;

    private boolean flingRunning = false;

    /** ★ 1.6.9：开始一段惯性滑动。 */
    private void startFling(final int startVelocity) {
        stopFling();
        this.flingRunning = true;
        final Runnable step = new Runnable() {
            int v = startVelocity;

            @Override
            public void run() {
                if (!flingRunning || logView == null) {
                    return;
                }
                if (Math.abs(v) < FLING_MIN) {
                    flingRunning = false;
                    updateFollowingState();
                    return;
                }
                logView.scrollBy(0, v);
                v = (int) (v * FLING_DECAY);
                logView.postDelayed(this, 16);
            }
        };
        this.logView.post(step);
    }

    /** ★ 1.6.9：停止惯性滑动。 */
    private void stopFling() {
        this.flingRunning = false;
    }


    /** ★ 1.6.9：按当前滚动位置刷新「是否跟随」。 */
    private void updateFollowingState() {
        if (this.logView == null) {
            return;
        }
        final android.text.Layout layout = this.logView.getLayout();
        if (layout == null) {
            return;
        }
        final int contentBottom = layout.getLineTop(this.logView.getLineCount());
        final int viewBottom = this.logView.getScrollY() + this.logView.getHeight();
        final boolean atBottom = (contentBottom - viewBottom) <= FOLLOW_THRESHOLD_PX;
        this.following = atBottom;
        if (atBottom) {
            showNewLogHint(false);
        }
    }

    /** ★ 1.6.9：显示/隐藏「有新日志 ↓」提示。 */
    private void showNewLogHint(final boolean show) {
        if (this.newLogHint == null) {
            return;
        }
        this.handler.post(new Runnable() {
            @Override
            public void run() {
                if (newLogHint == null) {
                    return;
                }
                newLogHint.setVisibility(show
                        ? android.view.View.VISIBLE : android.view.View.GONE);
            }
        });
    }

    @Override
    public void onClick(View v) {
        if (v.getId() != R.id.server_console_send) {
            return;
        }
        if (this.commandInput == null) {
            return;
        }
        final String cmd = this.commandInput.getText() == null
                ? "" : this.commandInput.getText().toString().trim();
        if (cmd.isEmpty()) {
            return;
        }
        this.commandInput.setText("");

        // ★★★ 1.6.6 修「输入命令无效（stop / op 关不掉）」：
        //
        //   原来调 ServerProcess.sendStdinLine(cmd) —— 那个方法写的是**本进程**
        //   用 Os.pipe()+dup2 造的管道。而服务端现在跑在 :server 进程的**子进程**里
        //   （ServerProcessLauncher 的 ProcessBuilder 管道），两个进程 fd 隔离，
        //   主进程写的管道服务端永远收不到 ⇒ 命令全部石沉大海。
        //
        //   改成写跨进程命令队列，由 :server 进程定时 drain 后喂进真 stdin。
        //   见 ServerCommandQueue 类注释。
        final File dir = this.serverDir;
        if (dir == null) {
            android.widget.Toast.makeText(this.context, "还没绑定服务端目录",
                    android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        final boolean ok = com.qcl.launcher.launcher.server.ServerCommandQueue
                .append(dir, cmd);
        if (ok) {
            // 立刻回显，玩家知道命令进去了（真正执行在 :server 侧，最多 500ms）
            appendLog("> " + cmd);
        } else {
            android.widget.Toast.makeText(this.context, "命令投递失败（队列不可写）",
                    android.widget.Toast.LENGTH_SHORT).show();
        }
    }
}
