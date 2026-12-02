package com.qcl.launcher.launcher.server;

import android.system.Os;
import android.util.Log;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FileDescriptor;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.Charset;

/**
 * ★★★★★ 1.6.6（开服功能）**服务端「喂命令」通道** —— 解决「{@code VMLauncher.launchJVM} 没有 stdin」。
 *
 * <h2>一、为什么这是个真问题（调研结论，2026-11-20 逐文件核实）</h2>
 * <ol>
 *   <li>{@code com.oracle.dalvik.VMLauncher.launchJVM(String[])} 在 Java 侧只有一个 native 方法，
 *       <b>没有任何写入 stdin 的接口</b>（{@code VMLauncher.java} 全文 9 行）。</li>
 *   <li>native 侧（{@code PojavLauncher/src/main/jni_new/jre_launcher.c:131}）把参数转成
 *       {@code char**} 后直接调 {@code JLI_Launch}（同文件 :109）。{@code JLI_Launch} 阻塞运行，
 *       返回值就是 JVM 退出码 —— <b>全程不碰 fd 0</b>。</li>
 *   <li>本工程的 {@code istdio}（{@code PojavLauncher/src/main/jni/stdio_is.c:52-54}）只做了
 *       {@code pipe(pfd); dup2(pfd[1], 1); dup2(pfd[1], 2);}
 *       —— <b>只接管 stdout / stderr（fd 1/2），fd 0 原样不动</b>，而且方向是「JVM → 日志窗」，
 *       根本没有反向通道。</li>
 * </ol>
 *
 * <h2>二、因此「给服务端发 stop」只有三条路，选了哪条、为什么</h2>
 * <table border="1">
 *   <tr><th>方案</th><th>可行性</th><th>结论</th></tr>
 *   <tr>
 *     <td>写文件让服务端读</td>
 *     <td><b>不可行</b></td>
 *     <td>Minecraft 服务端<b>不轮询任何命令文件</b>。它的控制台命令只来自
 *         {@code ServerConsoleHandler} 线程里的 {@code BufferedReader(System.in)}
 *         （{@code DedicatedServer.initServer()} 的非 GUI 分支）。没有任何「读某个文件当命令」的机制，
 *         所以这条方案是<b>想象出来的</b>，写进去也不会被读到。</td>
 *   </tr>
 *   <tr>
 *     <td><b>把 fd 0 换成我们自己造的管道，再往里写</b></td>
 *     <td><b>可行，且是最正确的</b></td>
 *     <td>服务端 JVM 与宿主 App <b>是同一个 Linux 进程</b>（{@code JLI_Launch} 是进程内创建 JVM，
 *         不是 fork）。既然同进程，宿主就能在调用 {@code launchJVM} <b>之前</b>
 *         {@code Os.pipe()} + {@code Os.dup2(readEnd, 0)}，把 fd 0 换成一根管道的读端。
 *         之后 guest JVM 的 {@code System.in} 读的就是这根管道，
 *         我们 {@code Os.write(writeEnd, "stop\n")} 就能<b>精确投递到 MC 的控制台处理器</b>。
 *         这正是 {@code ServerConsoleHandler} 期待的东西 —— 等价于在终端里敲 {@code stop}，
 *         会走 {@code MinecraftServer.stopServer()} 正常存档、踢人、关端口。</td>
 *   </tr>
 *   <tr>
 *     <td>RCON（TCP）</td>
 *     <td>可行，但需要重启服务端才生效</td>
 *     <td>{@code server.properties} 里的 {@code enable-rcon} 是<b>启动时读一次</b>的，
 *         中途改文件不生效。所以 RCON 不能当「主通道」（第一次开服就没开，等于没有），
 *         但它是<b>最可靠的后备</b>：不依赖 fd、不依赖 JVM 内部状态，纯 TCP。
 *         这里作为 plan B 实现（{@link #rconCommand}）。</td>
 *   </tr>
 * </table>
 *
 * <h2>三、⚠️ 一个必须避免的致命细节：SIGPIPE 会直接杀掉整个 App</h2>
 * {@code jre_launcher.c:40} 的 {@code #define TRY_SIG2JVM} 是<b>被注释掉的</b>，
 * 所以 {@code JVM_handle_linux_signal} 恒为 NULL，{@code android_sigaction}（同文件 :58）
 * 会走到 {@code __old_sa(...)} —— 也就是<b>系统默认动作</b>。
 * 对 SIGPIPE 来说默认动作是「终止进程」。
 * <p>
 * 什么情况下会触发？<b>往一根没有读端的管道里写</b>。如果服务端 JVM 退出时把 fd 0 关掉了，
 * 而我们之后还往 write 端写一次 → EPIPE → SIGPIPE → <b>整个 QCL 被内核杀掉</b>，
 * 连「服务端已停止」的界面都看不到。
 * <p>
 * 所以这里做了两重防护：
 * <ol>
 *   <li><b>永远保留自己的读端 {@link #sStdinRead} 且不关闭</b> —— 管道永远有一个 reader，
 *       从根上杜绝 EPIPE；</li>
 *   <li>累计写入字节数封顶 {@link #MAX_STDIN_BYTES}（8 KB），远小于 Linux 管道缓冲 64 KB，
 *       保证 {@code write} <b>不会阻塞</b>调用线程（哪怕调用方是 UI 线程）。</li>
 * </ol>
 *
 * <p>★ 本类只做「送字节」和「RCON 协议」，<b>不知道</b>服务端在跑什么、也不做线程调度 ——
 * 与谁配合见 {@link ServerRuntime}。
 */
public final class ServerProcess {

    private static final String TAG = "QCL-ServerProc";

    /** 服务端日志、控制台命令统一用 UTF-8（MC 从 1.18 起强制，老版本也认）。 */
    static final Charset UTF8 = Charset.forName("UTF-8");

    /**
     * stdin 累计写入上限。Linux 管道默认缓冲 64 KB，写满后 {@code write} 会阻塞；
     * 这里封顶 8 KB（≈ 40 条命令），确保任何调用都不会卡死。
     */
    private static final int MAX_STDIN_BYTES = 8 * 1024;

    /* ------------------------- RCON 协议常量 ------------------------- */

    /** 包体最小长度：requestId(4) + type(4) + 2 个结束符。 */
    private static final int RCON_MIN_PACKET = 10;
    /** 单个包上限（1.16+ 的 RCON 响应可能很长，给 8 KB 富余量）。 */
    private static final int RCON_MAX_PACKET = 8 * 1024;
    private static final int RCON_TYPE_AUTH = 3;
    private static final int RCON_TYPE_AUTH_RESPONSE = 2;
    private static final int RCON_TYPE_COMMAND = 2;
    private static final int RCON_TYPE_RESPONSE = 0;

    /* ------------------------- stdin 管道状态 ------------------------- */

    /**
     * 管道读端的原始 FileDescriptor。
     *
     * <p>★ 两个作用，<b>缺一不可</b>：
     * <ol>
     *   <li>持有强引用，防止被 GC 当成垃圾关掉（{@code FileDescriptor} 有 cleaner）；</li>
     *   <li>作为「保活读端」让管道永不为空 —— 见类注释第三节，这是防 SIGPIPE 的关键。</li>
     * </ol>
     */
    private static FileDescriptor sStdinRead;
    /** 管道写端。我们要写的对象。 */
    private static FileDescriptor sStdinWrite;
    private static boolean sInstalled;
    private static int sWrittenBytes;
    private static String sFailReason;

    private ServerProcess() {
    }

    /* =====================================================================
     *  第一通道：进程内 stdin 管道
     * ===================================================================== */

    /**
     * 把当前进程的 fd 0 换成一根管道的读端。
     *
     * <p><b>必须在 {@code VMLauncher.launchJVM(...)} 之前调用</b>：JVM 启动时才初始化
     * {@code System.in}（内部就是 {@code FileInputStream(FileDescriptor.in)}，读的是 fd 0），
     * 换完之后 guest 读到的就是我们的管道。
     *
     * <p>幂等：重复调用只有第一次生效（fd 0 一旦被换掉，再换就得重来一遍 JVM）。
     *
     * @return 是否就绪（已就绪或本次成功都算 true）
     */
    public static synchronized boolean installStdinPipe() {
        if (sInstalled) {
            return true;
        }
        try {
            FileDescriptor[] pipe = Os.pipe();
            FileDescriptor readEnd = pipe[0];
            FileDescriptor writeEnd = pipe[1];
            // dup2：让 fd 0 指向管道读端（readEnd 本身保持有效，下面故意不关）
            Os.dup2(readEnd, 0);
            sStdinRead = readEnd;
            sStdinWrite = writeEnd;
            sWrittenBytes = 0;
            sFailReason = null;
            sInstalled = true;
            Log.i(TAG, "stdin 管道已就位（fd 0 指向管道读端，写端保留用于投递 stop）");
            return true;
        } catch (Throwable t) {
            // 拿不到管道也不致命：只是失去优雅停止能力，退到 RCON / 强杀。
            sFailReason = String.valueOf(t);
            Log.w(TAG, "安装 stdin 管道失败，优雅停止将退到 RCON: " + t);
            return false;
        }
    }

    /** 管道是否可用。 */
    public static synchronized boolean isStdinReady() {
        return sInstalled && sStdinWrite != null;
    }

    /** 安装失败的原因（给界面显示「为什么只能强杀」用），成功时为 null。 */
    public static synchronized String stdinFailReason() {
        return sFailReason;
    }

    /**
     * 往服务端控制台投递一行命令（自动补 {@code \n}）。
     *
     * <p>等价于在服务端终端里敲这行字。常用值：
     * <ul>
     *   <li>{@code stop} —— 正常关服（存档、踢人、关端口）</li>
     *   <li>{@code say 你好} —— 全服公告</li>
     *   <li>{@code save-all} / {@code whitelist add <玩家>} / {@code op <玩家>} …</li>
     * </ul>
     *
     * <p>★ 不会阻塞：写入总量被 {@link #MAX_STDIN_BYTES} 封顶（详见类注释第三节）。
     *
     * @return 是否写成功
     */
    public static synchronized boolean sendStdinLine(String line) {
        if (!sInstalled || sStdinWrite == null) {
            return false;
        }
        String text = (line == null ? "" : line) + "\n";
        byte[] data = text.getBytes(UTF8);
        if (sWrittenBytes + data.length > MAX_STDIN_BYTES) {
            sFailReason = "stdin 累计写入超过上限（" + MAX_STDIN_BYTES + " 字节），已拒绝继续写入";
            Log.w(TAG, sFailReason);
            return false;
        }
        try {
            int off = 0;
            while (off < data.length) {
                int n = Os.write(sStdinWrite, data, off, data.length - off);
                if (n <= 0) {
                    break;
                }
                off += n;
            }
            sWrittenBytes += off;
            return off == data.length;
        } catch (Throwable t) {
            sFailReason = String.valueOf(t);
            Log.w(TAG, "写 stdin 失败: " + t);
            return false;
        }
    }

    /**
     * 释放管道引用。
     *
     * <p>★ <b>不要</b>在服务端 JVM 还活着时调用 —— 关掉读端会让后续写入变成 EPIPE/SIGPIPE。
     * 只在确认整个进程即将退出（或被 {@code killProcess} 干掉）时清理。
     */
    public static synchronized void releaseStdinPipe() {
        try {
            if (sStdinWrite != null) {
                Os.close(sStdinWrite);
            }
        } catch (Throwable ignored) {
            // 已经关了就算了
        }
        try {
            if (sStdinRead != null) {
                Os.close(sStdinRead);
            }
        } catch (Throwable ignored) {
            // 同上
        }
        sStdinWrite = null;
        sStdinRead = null;
        sInstalled = false;
    }

    /* =====================================================================
     *  第二通道：RCON
     * ===================================================================== */

    /** RCON 单次调用的结果。 */
    public static final class RconResult {
        /** 协议上是否成功（认证通过且服务端回了包）。 */
        public final boolean ok;
        /** 服务端返回的正文（可能为空串）。 */
        public final String body;
        /** 失败原因；成功时为 null。 */
        public final String error;

        RconResult(boolean ok, String body, String error) {
            this.ok = ok;
            this.body = body == null ? "" : body;
            this.error = error;
        }

        @Override
        public String toString() {
            return ok ? ("RCON OK: " + body) : ("RCON FAIL: " + error);
        }
    }

    /**
     * 走 RCON 执行一条命令。
     *
     * <p>前提（服务端<b>启动前</b>就要写好，中途改不生效）：
     * <pre>
     *   enable-rcon=true
     *   rcon.port=25575
     *   rcon.password=你的密码
     * </pre>
     *
     * <p>协议就是官方的 Source RCON：包体 = 长度(4) + requestId(4) + type(4) + payload + \0\0，
     * 全部小端。这里手写，<b>不引第三方库</b>（工程里也没有 RCON 依赖，加依赖要动 build.gradle，
     * 而 build.gradle 属于禁止修改的文件）。
     *
     * @param host      一般 {@code 127.0.0.1}
     * @param port      {@code rcon.port}
     * @param password  {@code rcon.password}
     * @param command   命令正文，如 {@code stop}
     * @param timeoutMs 连接 + 读超时
     */
    public static RconResult rconCommand(String host, int port, String password,
                                         String command, int timeoutMs) {
        if (host == null || host.isEmpty()) {
            host = "127.0.0.1";
        }
        if (timeoutMs < 1000) {
            timeoutMs = 3000;
        }
        Socket socket = null;
        try {
            socket = new Socket();
            socket.connect(new InetSocketAddress(host, port), timeoutMs);
            socket.setSoTimeout(timeoutMs);
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
            DataInputStream in = new DataInputStream(socket.getInputStream());

            // ① 认证
            writePacket(out, 1, RCON_TYPE_AUTH, password == null ? "" : password);
            int[] head = readPacketHead(in);          // [requestId, type]
            if (head == null) {
                return new RconResult(false, "", "认证包没有响应（端口通了但不是 RCON？）");
            }
            String authBody = readPacketBody(in, head[2]);
            if (head[1] == RCON_TYPE_AUTH_RESPONSE && head[0] == -1) {
                return new RconResult(false, authBody, "RCON 密码错误");
            }
            if (head[1] != RCON_TYPE_AUTH_RESPONSE) {
                return new RconResult(false, authBody, "认证响应类型异常: type=" + head[1]);
            }

            // ② 执行命令
            writePacket(out, 2, RCON_TYPE_COMMAND, command == null ? "" : command);
            StringBuilder body = new StringBuilder();
            // 有的实现会回一条空的 SERVERDATA_RESPONSE_VALUE 再回正文，循环到拿到 type=0 为止（最多 4 个包）
            for (int i = 0; i < 4; i++) {
                int[] h = readPacketHead(in);
                if (h == null) {
                    break;
                }
                String part = readPacketBody(in, h[2]);
                if (h[1] == RCON_TYPE_RESPONSE) {
                    body.append(part);
                    if (part.isEmpty() && body.length() > 0) {
                        break;
                    }
                }
                if (body.length() > 0) {
                    break;
                }
            }
            return new RconResult(true, body.toString(), null);
        } catch (Throwable t) {
            return new RconResult(false, "", String.valueOf(t));
        } finally {
            if (socket != null) {
                try {
                    socket.close();
                } catch (Throwable ignored) {
                    // 无所谓
                }
            }
        }
    }

    /** 发一个 RCON 包。 */
    private static void writePacket(DataOutputStream out, int requestId, int type, String payload)
            throws Exception {
        byte[] body = payload.getBytes(UTF8);
        out.writeInt(Integer.reverseBytes(4 + 4 + body.length + 2));   // 长度（不含自身）
        out.writeInt(Integer.reverseBytes(requestId));
        out.writeInt(Integer.reverseBytes(type));
        out.write(body);
        out.writeByte(0);
        out.writeByte(0);
        out.flush();
    }

    /**
     * 读包头（长度 + requestId + type）。
     *
     * @return {@code [requestId, type, payloadLength]}；流已结束返回 null
     */
    private static int[] readPacketHead(DataInputStream in) throws Exception {
        int length;
        try {
            length = Integer.reverseBytes(in.readInt());
        } catch (Throwable eof) {
            return null;
        }
        if (length < RCON_MIN_PACKET || length > RCON_MAX_PACKET) {
            throw new IllegalStateException("RCON 包长度异常: " + length);
        }
        int requestId = Integer.reverseBytes(in.readInt());
        int type = Integer.reverseBytes(in.readInt());
        return new int[]{requestId, type, length - 4 - 4 - 2};
    }

    /** 读包头声明过的正文（含尾部 \0\0，这里一并读掉但不返回）。 */
    private static String readPacketBody(DataInputStream in, int payloadLength) throws Exception {
        if (payloadLength < 0) {
            return "";
        }
        byte[] buf = new byte[payloadLength + 2];
        in.readFully(buf);
        return new String(buf, 0, payloadLength, UTF8);
    }
}
