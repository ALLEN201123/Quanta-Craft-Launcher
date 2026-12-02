package com.qcl.launcher.launcher.tunnel;

import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * ★★★★★ 1.6.6：【bore 后端 —— 不需要账号、不需要实名、零成本】。
 *
 * <h2>为什么这条对未成年玩家最重要</h2>
 * {@code bore.pub} 是开源项目 {@code ekzhang/bore} 的<b>公共免费实例</b>：
 * <ul>
 *   <li><b>不需要注册</b> —— 没有账号就没有实名，没有 18 岁门槛；</li>
 *   <li><b>不需要花钱</b> —— 不用买服务器；</li>
 *   <li><b>不需要配置</b> —— 连上去服务端直接给一个公网端口。</li>
 * </ul>
 * 代价：公共实例是共享带宽，人多时慢；端口每次启动都会变。
 *
 * <h2>协议（很简单的 JSON 行协议）</h2>
 * <pre>
 *   客户端 → 服务端:  {"Hello": 0}                       // 请求随机端口
 *                     {"Hello": 25565}                   // 请求指定端口
 *   服务端 → 客户端:  {"Hello": 54321}                   // 分配的端口
 *                     {"Error": "..."}                   // 出错
 * </pre>
 * 拿到端口后，bore 在本地开一个 listener，把公网连接转发到
 * {@code 127.0.0.1:<localPort>}。
 *
 * <h2>★ 为什么不复用 frpc 那套进程方案</h2>
 * bore 是 Rust 编译的独立可执行文件。同样受 W^X 限制不能直接 exec，
 * 而 bore 不像 frpc 有 c-shared 版本可以 dlopen。
 *
 * <p>所以这里<b>纯 Java 实现</b> bore 的客户端协议 —— 它本身极简单
 * （一条控制连接 + 每条公网连接再开一条数据连接），用 socket 就能写完，
 * 不需要任何外部二进制。这是本功能里唯一"不依赖任何引擎"的后端。
 */
public final class BoreBackend implements TunnelBackend {

    private static final String TAG = "QCL-Bore";

    public static final String ID = "bore";
    /** 通道：独立，不与 frp 互斥。 */
    public static final String LANE = "bore";

    private final android.content.Context context;
    private volatile TunnelState state = TunnelState.idle();
    private volatile TunnelLogListener logListener;
    private volatile boolean running;

    private java.net.Socket controlSocket;
    private java.net.ServerSocket dataListener;
    private final List<Thread> workers = new ArrayList<>();

    public BoreBackend(android.content.Context ctx) {
        this.context = ctx.getApplicationContext();
    }

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public String getDisplayName() {
        return "bore（公共免费）";
    }

    @Override
    public boolean isAgeRestricted() {
        // ★ 不需要账号 → 不需要实名 → 无年龄门槛
        return false;
    }

    @Override
    public boolean isNeedsAccount() {
        return false;
    }

    @Override
    public String getLane() {
        return LANE;
    }

    @Override
    public TunnelState getState() {
        return this.state;
    }

    @Override
    public void attachLog(TunnelLogListener listener) {
        this.logListener = listener;
    }

    private void log(String msg) {
        final TunnelLogListener l = this.logListener;
        if (l != null) {
            try { l.onLog(msg); } catch (Throwable ignored) {}
        }
        Log.i(TAG, msg);
    }

    @Override
    public TunnelResult start(TunnelProfile p) {
        if (this.state.isRunning() || this.state.isBusy()) {
            return TunnelResult.failure("bore 已在运行");
        }
        final String server = p.boreServer == null || p.boreServer.trim().isEmpty()
                ? "bore.pub" : p.boreServer.trim();
        final int port = p.borePort > 0 ? p.borePort : 7835;
        final int localPort = p.localPort;

        this.state = TunnelState.starting("正在连接 " + server + ":" + port + "…");
        this.running = true;

        try {
            // ① 连控制通道
            final java.net.Socket ctrl = new java.net.Socket();
            ctrl.connect(new java.net.InetSocketAddress(server, port), 15000);
            ctrl.setSoTimeout(20000);
            this.controlSocket = ctrl;
            log("控制通道已连接 " + server + ":" + port);

            // ② 发 Hello，请求端口
            final OutputStream out = ctrl.getOutputStream();
            final String hello = p.boreRemotePort > 0
                    ? "{\"Hello\":" + p.boreRemotePort + "}\n"
                    : "{\"Hello\":0}\n";
            out.write(hello.getBytes("UTF-8"));
            out.flush();
            log("已请求远程端口：" + (p.boreRemotePort > 0
                    ? String.valueOf(p.boreRemotePort) : "随机分配"));

            // ③ 读服务端回复
            final BufferedReader reader = new BufferedReader(
                    new InputStreamReader(ctrl.getInputStream(), "UTF-8"));
            final String line = reader.readLine();
            if (line == null) {
                stop();
                this.state = TunnelState.failed("bore 服务端没有响应");
                return TunnelResult.failure("bore 服务端没有响应");
            }
            log("服务端回复：" + line);

            final Integer assigned = parseAssignedPort(line);
            if (assigned == null) {
                stop();
                final String err = line.contains("Error")
                        ? "bore 拒绝：" + extractError(line)
                        : "无法解析 bore 回复：" + line;
                this.state = TunnelState.failed(err);
                return TunnelResult.failure(err);
            }

            // ④ 开本地 listener，接收公网连接
            final java.net.ServerSocket srv = new java.net.ServerSocket();
            srv.setReuseAddress(true);
            srv.bind(new java.net.InetSocketAddress("127.0.0.1", 0));
            this.dataListener = srv;
            final int dataPort = srv.getLocalPort();

            // ⑤ 告诉服务端"我的数据端口是 N"
            out.write(("{\"Accept\":" + dataPort + "}\n").getBytes("UTF-8"));
            out.flush();
            log("数据通道端口：" + dataPort);

            final String publicAddr = server + ":" + assigned;
            this.state = TunnelState.running(publicAddr);
            log("✅ bore 隧道已通：" + publicAddr + " → 127.0.0.1:" + localPort);

            // ⑥ 后台线程：接受转发
            final Thread acceptor = new Thread(new Runnable() {
                @Override
                public void run() {
                    acceptLoop(srv, localPort);
                }
            }, "qcl-bore-accept");
            acceptor.setDaemon(true);
            acceptor.start();
            this.workers.add(acceptor);

            // ⑦ 后台线程：盯控制连接（断了说明隧道失效）
            final Thread watcher = new Thread(new Runnable() {
                @Override
                public void run() {
                    watchControl(reader);
                }
            }, "qcl-bore-watch");
            watcher.setDaemon(true);
            watcher.start();
            this.workers.add(watcher);

            return TunnelResult.success(publicAddr);
        } catch (Throwable t) {
            Log.e(TAG, "bore 启动失败", t);
            stop();
            final String err = "连接 bore.pub 失败：" + t
                    + "\n（公共实例可能繁忙，或你的网络挡了 7835 端口）";
            this.state = TunnelState.failed(err);
            return TunnelResult.failure(err);
        }
    }

    /** 接受公网连接 → 转发到本地 MC 端口。 */
    private void acceptLoop(java.net.ServerSocket srv, int localPort) {
        while (this.running && !srv.isClosed()) {
            try {
                final java.net.Socket remote = srv.accept();
                log("收到公网连接：" + remote.getRemoteSocketAddress());
                final Thread pipe = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        pipeConnection(remote, localPort);
                    }
                }, "qcl-bore-pipe");
                pipe.setDaemon(true);
                pipe.start();
            } catch (Throwable t) {
                if (this.running) {
                    Log.w(TAG, "accept 结束: " + t);
                }
                break;
            }
        }
    }

    /** 一条公网连接 ↔ 一条本地连接，双向搬数据。 */
    private void pipeConnection(java.net.Socket remote, int localPort) {
        java.net.Socket local = null;
        try {
            local = new java.net.Socket();
            local.connect(new java.net.InetSocketAddress("127.0.0.1", localPort), 10000);
            final java.net.Socket fRemote = remote;
            final java.net.Socket fLocal = local;

            final Thread up = new Thread(new Runnable() {
                @Override
                public void run() {
                    copy(fRemote, fLocal);
                    closeQuietly(fLocal, fRemote);
                }
            }, "qcl-bore-up");
            up.setDaemon(true);
            up.start();

            copy(fLocal, remote);       // 下行在当前线程
            closeQuietly(fRemote, fLocal);
        } catch (Throwable t) {
            Log.w(TAG, "转发失败: " + t);
            closeQuietly(remote, local);
        }
    }

    private static void copy(java.net.Socket from, java.net.Socket to) {
        try {
            final java.io.InputStream in = from.getInputStream();
            final OutputStream out = to.getOutputStream();
            final byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                out.flush();
            }
        } catch (Throwable ignored) {
        }
    }

    private static void closeQuietly(java.net.Socket... socks) {
        for (java.net.Socket s : socks) {
            if (s != null) {
                try { s.close(); } catch (Throwable ignored) {}
            }
        }
    }

    /** 盯控制连接：它一断说明隧道失效。 */
    private void watchControl(BufferedReader reader) {
        try {
            String line;
            while (this.running && (line = reader.readLine()) != null) {
                log("控制通道：" + line);
            }
        } catch (Throwable ignored) {
        }
        if (this.running) {
            this.running = false;
            this.state = TunnelState.failed("与 bore.pub 的连接断开了");
            log("控制连接断开，隧道失效");
        }
    }

    @Override
    public void stop() {
        this.running = false;
        closeQuietly(this.controlSocket);
        try {
            if (this.dataListener != null) {
                this.dataListener.close();
            }
        } catch (Throwable ignored) {
        }
        this.controlSocket = null;
        this.dataListener = null;
        for (Thread t : this.workers) {
            try { t.interrupt(); } catch (Throwable ignored) {}
        }
        this.workers.clear();
        if (this.state.status != TunnelState.Status.FAILED) {
            this.state = TunnelState.stopped();
        }
    }

    // ---------------------------------------------------------------- 解析

    /** 从 {@code {"Hello":54321}} 里取端口。 */
    private static Integer parseAssignedPort(String line) {
        try {
            final org.json.JSONObject o = new org.json.JSONObject(line.trim());
            if (o.has("Hello")) {
                return o.getInt("Hello");
            }
            if (o.has("hello")) {
                return o.getInt("hello");
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String extractError(String line) {
        try {
            final org.json.JSONObject o = new org.json.JSONObject(line.trim());
            if (o.has("Error")) {
                return o.getString("Error");
            }
        } catch (Throwable ignored) {
        }
        return line.trim();
    }
}
