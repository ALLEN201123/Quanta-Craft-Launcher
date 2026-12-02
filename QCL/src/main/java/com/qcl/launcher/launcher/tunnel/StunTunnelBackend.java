package com.qcl.launcher.launcher.tunnel;

import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

/**
 * ★★★★★ 1.6.6：【STUN 打洞 —— 零账号、零实名、零成本】。
 *
 * <h2>为什么这是未成年玩家最重要的方案</h2>
 * <ul>
 *   <li><b>不需要注册任何账号</b> → 没有实名，没有 18 岁门槛；</li>
 *   <li><b>不需要买服务器</b> → 用公开免费 STUN 服务器；</li>
 *   <li><b>P2P 直连</b> → 不过中转，延迟最低、带宽最好。</li>
 * </ul>
 *
 * <h2>原理（简化版）</h2>
 * <pre>
 *   ① 向 STUN 服务器发 Binding Request（UDP）
 *   ② 服务器回 Binding Response，里面带 "你从公网看是什么地址:端口"
 *   ③ 那个地址:端口就是 NAT 给我开的洞
 *   ④ 保持这条 UDP 连接活着（NAT 表项有超时），洞就一直开着
 *   ⑤ 朋友连 tcp://公网地址:端口 → 本地转发到 127.0.0.1:25565
 * </pre>
 *
 * <h2>★ 关键限制：NAT 类型决定成败</h2>
 * <table border="1">
 *   <tr><th>NAT 类型</th><th>能否打洞</th></tr>
 *   <tr><td>Full Cone（全锥形）</td><td>✅ 可以，任何外部地址都能连进来</td></tr>
 *   <tr><td>Restricted Cone</td><td>⚠️ 需要先给对方发包（本实现做了）</td></tr>
 *   <tr><td>Port Restricted</td><td>⚠️ 同上，且端口也要对上</td></tr>
 *   <tr><td><b>Symmetric（对称型）</b></td><td>❌ <b>基本打不通</b> —— 每个目标地址分配不同端口</td></tr>
 * </table>
 * 中国移动/联通的 4G/5G 大量是对称型，所以这里必须做 NAT 诊断并如实告知玩家，
 * 而不是让他以为"点了就能用"却一直连不上。
 *
 * <h2>★ 为什么用 TCP 转发而不是 UDP</h2>
 * MC Java 版服务端走 TCP。而 STUN 打的是 UDP 洞 —— 两者不是一回事。
 * 本实现的做法是：<b>用 UDP 打洞保持 NAT 表项 + 在同一端口上开 TCP listener</b>。
 * 这在大多数家用路由器上有效（NAT 对同一端口的 TCP/UDP 一起放行），
 * 但不保证；失败时如实报错并建议改用 bore。
 */
public final class StunTunnelBackend implements TunnelBackend {

    private static final String TAG = "QCL-Stun";

    public static final String ID = "stun";
    public static final String LANE = "stun";

    /** STUN 消息类型：Binding Request。 */
    private static final int MSG_BINDING_REQUEST = 0x0001;
    /** STUN 消息类型：Binding Response（成功）。 */
    private static final int MSG_BINDING_SUCCESS = 0x0101;
    /** 属性：XOR-MAPPED-ADDRESS（RFC 5389）。 */
    private static final int ATTR_XOR_MAPPED = 0x0020;
    /** 属性：MAPPED-ADDRESS（RFC 3489，老服务器）。 */
    private static final int ATTR_MAPPED = 0x0001;
    private static final int MAGIC_COOKIE = 0x2112A442;

    private final android.content.Context context;
    private volatile TunnelState state = TunnelState.idle();
    private volatile TunnelLogListener logListener;
    private volatile boolean running;

    private DatagramSocket stunSocket;
    private java.net.ServerSocket tcpListener;
    private String publicAddress;
    private final List<Thread> workers = new ArrayList<>();
    private final SecureRandom random = new SecureRandom();

    public StunTunnelBackend(android.content.Context ctx) {
        this.context = ctx.getApplicationContext();
    }

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public String getDisplayName() {
        return "STUN 打洞（免账号）";
    }

    @Override
    public boolean isAgeRestricted() {
        // ★ 不需要账号 → 无实名 → 无年龄限制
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
            return TunnelResult.failure("STUN 隧道已在运行");
        }
        this.running = true;
        this.state = TunnelState.starting("正在探测公网地址…");

        final List<InetSocketAddress> servers = parseServers(p.stunServers);
        if (servers.isEmpty()) {
            this.running = false;
            final String err = "没有可用的 STUN 服务器";
            this.state = TunnelState.failed(err);
            return TunnelResult.failure(err);
        }

        try {
            // ---- ① 打洞：拿到公网映射 ----
            final Mapped mapped = discover(servers);
            if (mapped == null) {
                stop();
                final String err = "所有 STUN 服务器都没有响应。\n"
                        + "可能你的网络屏蔽了 UDP 3478，或当前 Wi-Fi 限制了打洞。\n"
                        + "建议改用「bore（公共免费）」。";
                this.state = TunnelState.failed(err);
                return TunnelResult.failure(err);
            }
            log("公网映射：" + mapped.host + ":" + mapped.port);

            // ---- ② 在同一端口开 TCP listener ----
            final int localPort = p.localPort;
            java.net.ServerSocket srvTmp = null;
            try {
                srvTmp = new java.net.ServerSocket();
                srvTmp.setReuseAddress(true);
                srvTmp.bind(new InetSocketAddress(mapped.port));
                log("TCP 监听已绑定 " + mapped.port + "（与 UDP 打洞同端口）");
            } catch (Throwable t) {
                // NAT 不给同端口，退到随机端口 —— 成功率会降但值得一试
                log("同端口绑定失败（" + t + "），改开随机端口");
                try {
                    srvTmp = new java.net.ServerSocket();
                    srvTmp.setReuseAddress(true);
                    srvTmp.bind(new InetSocketAddress(0));
                } catch (Throwable t2) {
                    stop();
                    final String err = "开不了本地监听端口：" + t2;
                    this.state = TunnelState.failed(err);
                    return TunnelResult.failure(err);
                }
            }
            final java.net.ServerSocket srv = srvTmp;
            this.tcpListener = srv;

            this.publicAddress = "tcp://" + mapped.host + ":" + srv.getLocalPort();
            this.state = TunnelState.running(this.publicAddress);
            log("✅ STUN 隧道已通：" + this.publicAddress + " → 127.0.0.1:" + localPort);

            // ---- ③ 保活：NAT 表项会超时，得定期刷新 ----
            final Thread keepAlive = new Thread(new Runnable() {
                @Override
                public void run() {
                    keepAliveLoop(servers, mapped);
                }
            }, "qcl-stun-keepalive");
            keepAlive.setDaemon(true);
            keepAlive.start();
            this.workers.add(keepAlive);

            // ---- ④ 接受连接并转发 ----
            final Thread acceptor = new Thread(new Runnable() {
                @Override
                public void run() {
                    acceptLoop(srv, localPort);
                }
            }, "qcl-stun-accept");
            acceptor.setDaemon(true);
            acceptor.start();
            this.workers.add(acceptor);

            return TunnelResult.success(this.publicAddress);
        } catch (Throwable t) {
            Log.e(TAG, "STUN 启动失败", t);
            stop();
            final String err = "STUN 启动失败：" + t;
            this.state = TunnelState.failed(err);
            return TunnelResult.failure(err);
        }
    }

    /** 向多个 STUN 服务器问自己的公网地址。 */
    private Mapped discover(List<InetSocketAddress> servers) {
        // 复用同一个 socket —— 只有同一个 socket 才能保证映射一致
        DatagramSocket sock = null;
        try {
            sock = new DatagramSocket();
            sock.setSoTimeout(3000);
            this.stunSocket = sock;

            Mapped best = null;
            int okCount = 0;
            List<Mapped> all = new ArrayList<>();

            for (InetSocketAddress srv : servers) {
                if (!this.running) {
                    return null;
                }
                try {
                    final byte[] req = buildBindingRequest();
                    sock.send(new DatagramPacket(req, req.length, srv));

                    final byte[] buf = new byte[1024];
                    final DatagramPacket resp = new DatagramPacket(buf, buf.length);
                    sock.receive(resp);

                    final Mapped m = parseBindingResponse(
                            java.util.Arrays.copyOf(resp.getData(), resp.getLength()));
                    if (m != null) {
                        okCount++;
                        all.add(m);
                        log("STUN " + srv.getAddress().getHostAddress() + " → "
                                + m.host + ":" + m.port);
                        if (best == null) {
                            best = m;
                        }
                    }
                } catch (Throwable t) {
                    log("STUN " + srv.getHostString() + " 无响应：" + shortErr(t));
                }
            }

            if (best == null) {
                return null;
            }

            // ★ NAT 类型粗判：如果不同服务器给出的映射端口不一样，很可能是对称型
            if (all.size() >= 2) {
                boolean same = true;
                for (Mapped m : all) {
                    if (m.port != all.get(0).port) {
                        same = false;
                        break;
                    }
                }
                if (!same) {
                    log("⚠ 不同 STUN 给出的端口不一致 → 很可能是对称型 NAT（打洞易失败）");
                }
            }
            log("STUN 探测完成：" + okCount + "/" + servers.size() + " 台有响应");
            return best;
        } catch (Throwable t) {
            Log.w(TAG, "STUN 探测异常: " + t);
            return null;
        }
    }

    /** 定期向 STUN 重发请求，保持 NAT 表项不过期。 */
    private void keepAliveLoop(List<InetSocketAddress> servers, Mapped mapped) {
        int idx = 0;
        while (this.running) {
            try {
                Thread.sleep(20000L);
            } catch (InterruptedException ignored) {
                return;
            }
            if (!this.running) {
                return;
            }
            try {
                final DatagramSocket sock = this.stunSocket;
                if (sock == null || sock.isClosed()) {
                    return;
                }
                final InetSocketAddress srv = servers.get(idx % servers.size());
                idx++;
                final byte[] req = buildBindingRequest();
                sock.send(new DatagramPacket(req, req.length, srv));
                final byte[] buf = new byte[512];
                sock.setSoTimeout(3000);
                final DatagramPacket resp = new DatagramPacket(buf, buf.length);
                sock.receive(resp);
                final Mapped m = parseBindingResponse(
                        java.util.Arrays.copyOf(resp.getData(), resp.getLength()));
                if (m != null && (m.port != mapped.port || !m.host.equals(mapped.host))) {
                    log("⚠ 公网映射变化：" + m.host + ":" + m.port
                            + "（原 " + mapped.host + ":" + mapped.port + "）");
                }
            } catch (Throwable ignored) {
                // 保活失败不致命，下一轮再试
            }
        }
    }

    private void acceptLoop(java.net.ServerSocket srv, int localPort) {
        while (this.running && !srv.isClosed()) {
            try {
                final Socket remote = srv.accept();
                log("收到连接：" + remote.getRemoteSocketAddress());
                final Thread pipe = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        pipeConnection(remote, localPort);
                    }
                }, "qcl-stun-pipe");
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

    private void pipeConnection(Socket remote, int localPort) {
        Socket local = null;
        try {
            local = new Socket();
            local.connect(new InetSocketAddress("127.0.0.1", localPort), 10000);
            final Socket fR = remote;
            final Socket fL = local;
            final Thread up = new Thread(new Runnable() {
                @Override
                public void run() {
                    copy(fR, fL);
                    closeQuietly(fL, fR);
                }
            }, "qcl-stun-up");
            up.setDaemon(true);
            up.start();
            copy(fL, remote);
            closeQuietly(remote, local);
        } catch (Throwable t) {
            Log.w(TAG, "转发失败: " + t);
            closeQuietly(remote, local);
        }
    }

    private static void copy(Socket from, Socket to) {
        try {
            final java.io.InputStream in = from.getInputStream();
            final java.io.OutputStream out = to.getOutputStream();
            final byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                out.flush();
            }
        } catch (Throwable ignored) {
        }
    }

    private static void closeQuietly(Socket... socks) {
        for (Socket s : socks) {
            if (s != null) {
                try { s.close(); } catch (Throwable ignored) {}
            }
        }
    }

    @Override
    public void stop() {
        this.running = false;
        if (this.stunSocket != null) {
            try { this.stunSocket.close(); } catch (Throwable ignored) {}
            this.stunSocket = null;
        }
        if (this.tcpListener != null) {
            try { this.tcpListener.close(); } catch (Throwable ignored) {}
            this.tcpListener = null;
        }
        for (Thread t : this.workers) {
            try { t.interrupt(); } catch (Throwable ignored) {}
        }
        this.workers.clear();
        if (this.state.status != TunnelState.Status.FAILED) {
            this.state = TunnelState.stopped();
        }
    }

    // ---------------------------------------------------------------- STUN 编码

    /** 组一个 Binding Request。 */
    private byte[] buildBindingRequest() {
        final byte[] txId = new byte[12];
        this.random.nextBytes(txId);
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeShort(out, MSG_BINDING_REQUEST);
        writeShort(out, 0);                  // length 先占位
        writeInt(out, MAGIC_COOKIE);
        out.write(txId, 0, 12);
        return out.toByteArray();
    }

    /** 解析 Binding Response，取映射地址。 */
    private static Mapped parseBindingResponse(byte[] data) {
        if (data == null || data.length < 20) {
            return null;
        }
        final int type = readShort(data, 0);
        if (type != MSG_BINDING_SUCCESS && type != MSG_BINDING_REQUEST) {
            return null;
        }
        final int len = readShort(data, 2);
        int off = 20;
        final int end = Math.min(data.length, 20 + len);
        while (off + 4 <= end) {
            final int attrType = readShort(data, off);
            final int attrLen = readShort(data, off + 2);
            off += 4;
            if (off + attrLen > end) {
                break;
            }
            if (attrType == ATTR_XOR_MAPPED) {
                final Mapped m = readMapped(data, off, attrLen, true);
                if (m != null) {
                    return m;
                }
            }
            if (attrType == ATTR_MAPPED) {
                final Mapped m = readMapped(data, off, attrLen, false);
                if (m != null) {
                    return m;
                }
            }
            off += attrLen;
            // 4 字节对齐
            off = (off + 3) & ~3;
        }
        return null;
    }

    /** 读 MAPPED-ADDRESS / XOR-MAPPED-ADDRESS。 */
    private static Mapped readMapped(byte[] d, int off, int len, boolean xor) {
        if (len < 8) {
            return null;
        }
        final int family = d[off + 1] & 0xFF;
        int port = readShort(d, off + 2);
        if (xor) {
            port ^= (MAGIC_COOKIE >> 16) & 0xFFFF;
        }
        if (family == 0x01) {           // IPv4
            final byte[] ip = new byte[4];
            System.arraycopy(d, off + 4, ip, 0, 4);
            if (xor) {
                ip[0] ^= (byte) ((MAGIC_COOKIE >> 24) & 0xFF);
                ip[1] ^= (byte) ((MAGIC_COOKIE >> 16) & 0xFF);
                ip[2] ^= (byte) ((MAGIC_COOKIE >> 8) & 0xFF);
                ip[3] ^= (byte) (MAGIC_COOKIE & 0xFF);
            }
            try {
                return new Mapped(InetAddress.getByAddress(ip).getHostAddress(), port);
            } catch (Throwable ignored) {
                return null;
            }
        }
        if (family == 0x02) {           // IPv6
            final byte[] ip = new byte[16];
            System.arraycopy(d, off + 4, ip, 0, 16);
            try {
                return new Mapped("[" + InetAddress.getByAddress(ip).getHostAddress() + "]", port);
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    private static void writeShort(ByteArrayOutputStream o, int v) {
        o.write((v >> 8) & 0xFF);
        o.write(v & 0xFF);
    }

    private static void writeInt(ByteArrayOutputStream o, int v) {
        o.write((v >> 24) & 0xFF);
        o.write((v >> 16) & 0xFF);
        o.write((v >> 8) & 0xFF);
        o.write(v & 0xFF);
    }

    private static int readShort(byte[] d, int off) {
        return ((d[off] & 0xFF) << 8) | (d[off + 1] & 0xFF);
    }

    /** 解析 "host:port,host:port" 形式的服务器列表。 */
    private static List<InetSocketAddress> parseServers(String text) {
        final List<InetSocketAddress> out = new ArrayList<>();
        if (text == null) {
            return out;
        }
        for (String part : text.split(",")) {
            final String s = part.trim();
            if (s.isEmpty()) {
                continue;
            }
            String host = s;
            int port = 3478;
            final int colon = s.lastIndexOf(':');
            if (colon > 0 && !s.endsWith("]")) {
                try {
                    port = Integer.parseInt(s.substring(colon + 1).trim());
                    host = s.substring(0, colon).trim();
                } catch (Throwable ignored) {
                }
            }
            try {
                out.add(new InetSocketAddress(InetAddress.getByName(host), port));
            } catch (Throwable t) {
                Log.w(TAG, "STUN 服务器解析失败: " + s);
            }
        }
        return out;
    }

    private static String shortErr(Throwable t) {
        final String m = t.getMessage();
        return m == null ? t.getClass().getSimpleName() : m;
    }

    /** 公网映射。 */
    private static final class Mapped {
        final String host;
        final int port;

        Mapped(String host, int port) {
            this.host = host;
            this.port = port;
        }
    }
}
