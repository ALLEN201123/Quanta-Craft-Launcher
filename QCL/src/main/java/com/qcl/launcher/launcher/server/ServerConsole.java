package com.qcl.launcher.launcher.server;

import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * ★★★★★ 1.6.6（开服功能）**服务端控制台 tail**。
 *
 * <h2>为什么读 {@code logs/latest.log} 而不是抓 stdout</h2>
 * <p>理论上有两条路能拿到服务端输出，这里选了读文件：
 * <ol>
 *   <li><b>抓 fd 1/2（stdout）</b>：{@code JREUtils.launchAPIInstaller} 内部会调
 *       {@code redirectAndPrintJRELog}（{@code JREUtils.java:643}），
 *       而它（{@code stdio_is.c:52-54}）把 fd 1/2 {@code dup2} 到一根管道，
 *       由 native 线程读出来交给 {@code net.kdt.pojavlaunch.Logger} 写进
 *       {@code <外部目录>/debug/pojav_latest_log.txt}（{@code Logger.java:24}）。</li>
 *   <li><b>读 {@code logs/latest.log}</b>：MC 服务端自己写这个文件（log4j 的 FileAppender），
 *       路径固定在服务端目录下。</li>
 * </ol>
 * <p><b>选 2 的理由</b>：
 * <ul>
 *   <li>方案 1 的输出会<b>混进启动器自己的日志</b>（渲染、下载、账号全在里面），要按前缀过滤；
 *       而 {@code Logger} 是<b>全局单例</b>（{@code Logger.java:40-49}），服务端停了它也停不下来，
 *       做不到「只关服务端日志」。它还有 {@code shouldCensorLog} 过滤（{@code Logger.java:80}），
 *       对服务端输出做过滤并不合适。</li>
 *   <li>方案 2 是<b>服务端自己认定的日志</b>：连插件、核心（Paper/Purpur 的额外行）、
 *       log4j 格式都在里面；玩家在文件管理器里也能直接看同一个文件。做增量读还天然支持
 *       「先开服 → 再打开控制台页」（历史行不丢）。</li>
 *   <li>方案 2 能拿到 {@code [Server thread/INFO]} 这类前缀，未来的「自动识别开服完成」
 *       （匹配 {@code Done (x.xxxs)! For help, type "help"}）容易实现。</li>
 * </ul>
 *
 * <h2>增量读取的实现要点</h2>
 * <ul>
 *   <li><b>记住文件字节偏移</b>：每次只从上次的 offset 往后读，绝不重读整个文件
 *       （服务端日志会到几十 MB）。</li>
 *   <li><b>字节级残留缓冲</b>：一次读到的是字节块，末尾可能是半行。残留字节留在
 *       {@link #carry} 里，下次读到 {@code \n} 再拼成完整行 —— 这样既不会出现界面上
 *       的截断乱码行，也不会把一个 UTF-8 多字节字符劈成两半分错。</li>
 *   <li><b>文件被截断 / 轮转</b>：MC 每次启动都会把旧的 latest.log 归档并新建，长度会<b>变小</b>；
 *       检测到 {@code length < offset} 就把 offset 归零重读，并回调 {@link Listener#onRotated()}。</li>
 *   <li><b>编码</b>：JVM 参数里已强制 {@code -Dfile.encoding=UTF-8}
 *       （见 {@link ServerRuntime} 的参数拼装），所以这里按 UTF-8 解码；
 *       无法解码的字节用替换符处理，不抛异常、不丢行。</li>
 * </ul>
 *
 * <p>★ 本类自建<b>守护</b>线程轮询：忘了 stop 也不会把 App 拖住不退出。
 */
public final class ServerConsole {

    private static final String TAG = "QCL-ServerConsole";

    /** 单次读取的最大字节数：防止一次性把几十 MB 日志读进内存。 */
    private static final int MAX_READ_PER_TICK = 256 * 1024;

    /** 单行最大字符数：超长行（某些核心会打印 base64）截断，避免 OOM。 */
    private static final int MAX_LINE_CHARS = 8 * 1024;

    /** 残留缓冲上限：正常一行不会超过这个量级，超了就当坏数据丢掉。 */
    private static final int MAX_CARRY_BYTES = 64 * 1024;

    /** 默认轮询间隔：500 ms 足够实时，又不会太费电。 */
    public static final long DEFAULT_POLL_MS = 500L;

    /** 回调。**全部在轮询线程**触发，UI 更新请自行 post 到主线程。 */
    public interface Listener {
        /**
         * 有新的日志行。
         *
         * @param lines 本次新增的行（已去掉行尾 {@code \r}、已清 ANSI 色码；不会为 null）
         */
        void onLines(List<String> lines);

        /** 日志文件被轮转或截断（服务端重启、玩家手动清空）。行号从头开始。 */
        void onRotated();
    }

    /** 简单回调壳，便于调用方只实现关心的部分。 */
    public abstract static class SimpleListener implements Listener {
        @Override
        public void onLines(List<String> lines) {
        }

        @Override
        public void onRotated() {
        }
    }

    private final File logFile;
    private volatile Listener listener;

    /** 上次读到的字节位置。 */
    private long offset;
    /** 上次看到的文件长度，用于判断截断。 */
    private long lastLength = -1;

    /** 未凑成整行的残留字节。 */
    private byte[] carry = new byte[4096];
    private int carryLen = 0;

    private volatile boolean running;
    private volatile Thread pumpThread;
    private volatile long pollMs = DEFAULT_POLL_MS;

    /**
     * 是否跳过已有内容。
     *
     * <p>{@code true}：只显示「从此刻起」的新日志；{@code false}（默认）：
     * 第一次就把文件已有内容全部读出来。
     */
    private volatile boolean skipExisting = false;

    /**
     * @param serverDir 服务端目录（{@code server.properties} 所在那一级）；
     *                  日志路径是 {@code <serverDir>/logs/latest.log}
     */
    public ServerConsole(String serverDir) {
        this.logFile = new File(new File(serverDir, "logs"), "latest.log");
    }

    /** 直接指定日志文件。 */
    public ServerConsole(File logFile) {
        this.logFile = logFile;
    }

    public ServerConsole setListener(Listener l) {
        this.listener = l;
        return this;
    }

    public ServerConsole setPollMs(long ms) {
        if (ms >= 100) {
            this.pollMs = ms;
        }
        return this;
    }

    public ServerConsole setSkipExisting(boolean skip) {
        this.skipExisting = skip;
        return this;
    }

    /** 日志文件是否已经出现（服务端首次启动前是没有的）。 */
    public boolean logFileExists() {
        return this.logFile.isFile();
    }

    public File getLogFile() {
        return this.logFile;
    }

    public boolean isRunning() {
        return this.running;
    }

    /**
     * 开始 tail。重复调用无副作用。
     *
     * <p>★ 不要求日志文件已存在 —— 服务端可能还要几十秒才创建它；线程会一直等。
     */
    public synchronized void start() {
        if (this.running) {
            return;
        }
        this.offset = 0;
        this.lastLength = -1;
        this.carryLen = 0;
        this.running = true;

        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                pumpLoop();
            }
        }, "qcl-server-console");
        t.setDaemon(true);      // ★ 守护线程：绝不能让「忘了 stop」把 App 拖住不能退出
        this.pumpThread = t;
        t.start();
    }

    /** 等价于 {@code stop(true)}。 */
    public void stop() {
        stop(true);
    }

    /**
     * 停止 tail。
     *
     * <p>会先做一次「收尾读」（drain）：服务端刚退出时，最后几行
     * （{@code Stopping the server} / 异常堆栈）可能还没被上一次轮询赶上，
     * 直接停会丢掉它们。
     *
     * @param drain 是否先补读一次再停（建议 true）
     */
    public void stop(boolean drain) {
        if (!this.running) {
            return;
        }
        this.running = false;       // 先置 false：drain 里即使异常也不会让 pump 再跑
        if (drain) {
            try {
                readOnce();
            } catch (Throwable t) {
                Log.w(TAG, "收尾读失败（忽略）: " + t);
            }
        }
        Thread t = this.pumpThread;
        this.pumpThread = null;
        if (t != null) {
            t.interrupt();
        }
    }

    /**
     * 一次性把「当前已写入但还没读」的内容读出来。
     *
     * <p>给 {@link #stop(boolean)} 的 drain 与「玩家手动点刷新」用。
     *
     * @return 本次读到的完整行数
     */
    /**
     * ★ 1.6.6：**一次性把历史日志全部读出来**。
     *
     * <p>为什么需要：{@link #readOnce()} 每轮最多读 {@link #MAX_READ_PER_TICK}（256KB）。
     * 一个跑了几小时的服务端，latest.log 常有几 MB —— 靠 500ms 轮询一点点吐，
     * 玩家进来要等十几秒才看到完整历史，中间还会被新日志插队，
     * 表现就是「之前的日志显示不全 / 顺序乱」。
     *
     * <p>做法：循环调用 readOnce 直到追平文件尾，或达到 {@code maxBytes} 上限。
     * 被调用时**通常在后台线程**（由 UI 的 onStart 触发），不阻塞主线程。
     *
     * @param maxBytes 最多读多少字节（防止几十 MB 的日志把内存吃爆）
     * @return 实际读出的行数
     */
    public int readBacklog(int maxBytes) {
        int total = 0;
        int guard = 0;
        while (this.running && guard++ < 512) {
            final int n = readOnce();
            total += n;
            try {
                if (this.logFile.length() <= this.offset) {
                    break;      // 追平文件尾
                }
            } catch (Throwable ignored) {
                break;
            }
            if (total * 80 > maxBytes) {   // 粗略按每行 80 字节折算
                break;
            }
        }
        return total;
    }

    public int readOnce() {
        try {
            if (!this.logFile.isFile()) {
                return 0;
            }
            long len = this.logFile.length();

            // ① 文件变短 = 被轮转/清空 → 归零重读
            if (this.lastLength >= 0 && len < this.lastLength) {
                this.offset = 0;
                this.carryLen = 0;
                notifyRotated();
            }
            this.lastLength = len;

            // ② 「跳过已有」模式：把 offset 直接顶到末尾
            if (this.skipExisting && this.offset == 0) {
                this.offset = len;
                this.skipExisting = false;
                return 0;
            }
            if (len <= this.offset) {
                return 0;
            }

            // ③ 读到 offset 起的一段
            int want = (int) Math.min(len - this.offset, MAX_READ_PER_TICK);
            byte[] buf = new byte[want];
            int read = readChunk(buf);
            if (read <= 0) {
                return 0;
            }
            this.offset += read;

            return feed(buf, read);
        } catch (Throwable t) {
            Log.w(TAG, "读日志失败: " + t);
            return 0;
        }
    }

    /* =====================================================================
     *  内部
     * ===================================================================== */

    private void pumpLoop() {
        while (this.running) {
            try {
                readOnce();
            } catch (Throwable t) {
                Log.w(TAG, "轮询异常（继续）: " + t);
            }
            try {
                Thread.sleep(this.pollMs);
            } catch (InterruptedException e) {
                break;      // stop() 会 interrupt，正常退出路径
            }
        }
    }

    /** 从 {@link #offset} 起读最多 {@code buf.length} 字节。 */
    private int readChunk(byte[] buf) throws IOException {
        InputStream in = null;
        try {
            in = new FileInputStream(this.logFile);
            long skip = this.offset;
            while (skip > 0) {
                long s = in.skip(skip);
                if (s <= 0) {
                    break;
                }
                skip -= s;
            }
            int read = 0;
            int n;
            while (read < buf.length && (n = in.read(buf, read, buf.length - read)) > 0) {
                read += n;
            }
            return read;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {
                    // 关不掉也无所谓
                }
            }
        }
    }

    /**
     * 把新读到的字节喂进行分割器：与残留拼起来，按 {@code \n} 切成行。
     *
     * @return 产出的完整行数
     */
    private int feed(byte[] buf, int len) {
        // 拼到 carry 后面
        ensureCarry(this.carryLen + len);
        System.arraycopy(buf, 0, this.carry, this.carryLen, len);
        this.carryLen += len;

        List<String> out = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < this.carryLen; i++) {
            if (this.carry[i] == '\n') {
                out.add(decodeLine(start, i));
                start = i + 1;
            }
        }
        // 剩下的搬回 carry 头部
        if (start > 0) {
            int remain = this.carryLen - start;
            if (remain > 0) {
                System.arraycopy(this.carry, start, this.carry, 0, remain);
            }
            this.carryLen = remain;
        }
        // 残留超上限：当坏数据丢掉，避免无限增长
        if (this.carryLen > MAX_CARRY_BYTES) {
            Log.w(TAG, "残留行超过 " + MAX_CARRY_BYTES + " 字节，丢弃");
            this.carryLen = 0;
        }

        if (!out.isEmpty()) {
            Listener l = this.listener;
            if (l != null) {
                try {
                    l.onLines(out);
                } catch (Throwable ignored) {
                    // 回调异常不能停轮询
                }
            }
        }
        return out.size();
    }

    /** 解 {@code carry[from, to)} 成一行（去 \r、清 ANSI、截断超长）。 */
    private String decodeLine(int from, int to) {
        int end = to;
        if (end > from && this.carry[end - 1] == '\r') {
            end--;      // Windows 换行 → 去掉 \r
        }
        String line = new String(this.carry, from, end - from, ServerProcess.UTF8);
        line = stripAnsi(line);
        if (line.length() > MAX_LINE_CHARS) {
            line = line.substring(0, MAX_LINE_CHARS) + " …(已截断)";
        }
        return line;
    }

    private void ensureCarry(int need) {
        if (need <= this.carry.length) {
            return;
        }
        int cap = this.carry.length;
        while (cap < need) {
            cap *= 2;
        }
        byte[] next = new byte[cap];
        System.arraycopy(this.carry, 0, next, 0, this.carryLen);
        this.carry = next;
    }

    private void notifyRotated() {
        Listener l = this.listener;
        if (l == null) {
            return;
        }
        try {
            l.onRotated();
        } catch (Throwable ignored) {
            // 同上
        }
    }

    /**
     * 去掉 ANSI 颜色控制序列。
     *
     * <p>为什么需要：{@code logs/latest.log} 正常不带颜色，但 <b>Paper / Purpur / Velocity</b>
     * 在某些配置下会把控制台配色（{@code §} 转义成的 ANSI）也写进文件；直接显示会是一堆
     * {@code \u001B[32m} 乱码。这里用字符串扫描而不是正则 —— 正则要为每行编译一次
     * {@code Pattern}，而控制台是持续高频调用的。
     */
    static String stripAnsi(String s) {
        if (s == null || s.isEmpty() || s.indexOf('\u001B') < 0) {
            return s;
        }
        StringBuilder sb = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '\u001B' && i + 1 < s.length()) {
                if (s.charAt(i + 1) == '[') {
                    // CSI：参数… 终止字节在 0x40~0x7E
                    i += 2;
                    while (i < s.length()) {
                        char t = s.charAt(i);
                        i++;
                        if (t >= 0x40 && t <= 0x7E) {
                            break;
                        }
                    }
                    continue;
                }
                i += 2;     // 其它 ESC x 形式，跳两个字符
                continue;
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }
}
