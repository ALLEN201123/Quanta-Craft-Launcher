package com.qcl.launcher.launcher.tunnel;

import java.io.File;

/**
 * ★★★★★ 1.6.6：【自建 frps 后端】。
 *
 * <p>玩家自己有一台公网服务器，跑着 frps，这里只需要把 frpc 配置写对。
 *
 * <h2>为什么这条路最稳</h2>
 * 自建 frps 不经过任何第三方，带宽和端口都由自己控制 —— 缺点是要花钱买服务器。
 * 玩家如果有服务器，这是首选；没有就选 STUN 或 bore。
 *
 * <h2>两种填法</h2>
 * <ol>
 *   <li><b>贴完整配置</b>（推荐）：从服务商或自己的 frps 配置里复制 frpc.toml
 *       全文粘进来，原样落盘。这样兼容所有 frp 版本的新字段，我们不漏。</li>
 *   <li><b>分字段填</b>：serverAddr / serverPort / token / remotePort。
 *       只在玩家懒得写 toml 时用。</li>
 * </ol>
 */
public final class FrpBackend extends FrpcBackendBase {

    public static final String ID = "frp";
    /** 通道：与 SakuraFrp / MeFrp 共用（frpc 单进程）。 */
    public static final String LANE = "frp";

    public FrpBackend(android.content.Context ctx,
                      FrpcEngineInstaller installer,
                      FrpcProcessManager pm) {
        super(ctx, installer, pm);
    }

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public String getDisplayName() {
        return "自建 frps";
    }

    @Override
    public boolean isAgeRestricted() {
        // 自己搭服务器，不涉及任何实名要求
        return false;
    }

    @Override
    public boolean isNeedsAccount() {
        // 需要自己有一台服务器 + frps 的 token
        return true;
    }

    @Override
    public String getLane() {
        return LANE;
    }

    @Override
    protected File prepareConfig(TunnelProfile p) throws Exception {
        final String raw = p.frpConfigText == null ? "" : p.frpConfigText.trim();
        final String toml;
        if (!raw.isEmpty()) {
            // 玩家贴了完整配置，原样用（只做最基本的换行归一）
            toml = raw.replace("\r\n", "\n");
            log("使用玩家粘贴的 frpc 配置（" + toml.length() + " 字符）");
        } else {
            // 分字段拼
            if (p.frpServerAddr == null || p.frpServerAddr.trim().isEmpty()) {
                throw new IllegalArgumentException(
                        "请填 frps 服务器地址，或直接粘贴完整的 frpc.toml");
            }
            final int remotePort = p.frpRemotePort > 0
                    ? p.frpRemotePort : p.localPort;
            final StringBuilder sb = new StringBuilder();
            sb.append("serverAddr = \"").append(p.frpServerAddr.trim()).append("\"\n");
            sb.append("serverPort = ").append(p.frpServerPort > 0 ? p.frpServerPort : 7000)
                    .append("\n");
            if (p.frpToken != null && !p.frpToken.trim().isEmpty()) {
                sb.append("auth.method = \"token\"\n");
                sb.append("auth.token = \"").append(p.frpToken.trim()).append("\"\n");
            }
            sb.append("\n[[proxies]]\n");
            sb.append("name = \"qcl-mc\"\n");
            sb.append("type = \"tcp\"\n");
            sb.append("localIP = \"127.0.0.1\"\n");
            sb.append("localPort = ").append(p.localPort).append("\n");
            sb.append("remotePort = ").append(remotePort).append("\n");
            toml = sb.toString();
            log("已按字段生成 frpc 配置");
        }

        final File f = new File(tunnelDir(), "frpc.toml");
        writeText(f, toml);
        return f;
    }

    @Override
    protected String pendingPublicAddress(TunnelProfile p) {
        // 自建 frps：公网地址 = 服务器地址 + 远程端口
        if (p.frpServerAddr == null || p.frpServerAddr.trim().isEmpty()) {
            // 贴的是完整配置，地址在里面 —— 让 StateSink 走日志解析
            final String raw = p.frpConfigText == null ? "" : p.frpConfigText;
            final String addr = matchToml(raw, "serverAddr");
            final String rp = matchToml(raw, "remotePort");
            if (addr != null && rp != null) {
                return addr + ":" + rp;
            }
            return null;
        }
        final int rp = p.frpRemotePort > 0 ? p.frpRemotePort : p.localPort;
        return p.frpServerAddr.trim() + ":" + rp;
    }

    /** 从 toml 文本里抠一个 {@code key = "value"} 或 {@code key = 数字}。 */
    private static String matchToml(String text, String key) {
        if (text == null) {
            return null;
        }
        final java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?m)^\\s*" + key + "\\s*=\\s*\"?([^\"\\n#]+)\"?")
                .matcher(text);
        return m.find() ? m.group(1).trim() : null;
    }

    private static void writeText(File f, String text) throws Exception {
        final java.io.Writer w = new java.io.OutputStreamWriter(
                new java.io.FileOutputStream(f), "UTF-8");
        try {
            w.write(text);
        } finally {
            w.close();
        }
    }
}
