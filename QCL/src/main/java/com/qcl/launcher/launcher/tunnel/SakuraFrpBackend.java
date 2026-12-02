package com.qcl.launcher.launcher.tunnel;

import android.util.Log;

import java.io.File;

/**
 * ★★★★★ 1.6.6：【樱花 frp 后端 —— ⚠️ 需年满 18 周岁】。
 *
 * <h2>⚠️ 年龄限制（必须如实告知，不能含糊）</h2>
 * <b>樱花 frp（SakuraFrp）要求实名认证，且年满 18 周岁。</b>
 * 这不是我们的限制，是服务方的实名合规要求。未成年的玩家<b>用不了这条路</b>，
 * 必须引导他们去用 {@link StunTunnelBackend STUN 打洞} 或
 * {@link BoreBackend bore} —— 那两条不需要账号、不需要实名。
 *
 * <p>界面上要先弹说明，玩家确认已满 18 才继续。绝不能等玩家点了「启动」
 * 才报「认证失败」，那是浪费别人的时间和期待。
 *
 * <h2>工作方式</h2>
 * 用玩家的访问 token 调樱花 API 拿隧道配置，写成 frpc 配置后交给统一的
 * {@link FrpcProcessManager} 运行。与自建 frps 的区别<b>只在配置从哪来</b>。
 *
 * <p>API 端点与流程照 Minexa 的 {@code SakuraFrpApi.kt}。关键：
 * <ol>
 *   <li>{@code POST /auth/login} 换 JWT（部分版本用 token 直接访问）；</li>
 *   <li>{@code GET /tunnels} 列出玩家的隧道；</li>
 *   <li>{@code GET /tunnels/{id}} 拿单条隧道的完整配置（含 frpc 需要的字段）。</li>
 * </ol>
 */
public final class SakuraFrpBackend extends FrpcBackendBase {

    private static final String TAG = "QCL-SakuraFrp";

    public static final String ID = "sakura";
    public static final String LANE = "frp";

    /** 樱花 frp 开放 API 基址。 */
    private static final String API_BASE = "https://api.natfrp.com/v4";

    public SakuraFrpBackend(android.content.Context ctx,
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
        return "樱花 frp";
    }

    @Override
    public boolean isAgeRestricted() {
        // ★ 硬性规定：樱花要求实名 + 年满 18
        return true;
    }

    @Override
    public boolean isNeedsAccount() {
        return true;
    }

    @Override
    public String getLane() {
        return LANE;
    }

    @Override
    protected File prepareConfig(TunnelProfile p) throws Exception {
        final String token = p.sakuraToken == null ? "" : p.sakuraToken.trim();
        if (token.isEmpty()) {
            throw new IllegalArgumentException(
                    "请填樱花 frp 的访问密钥（在 natfrp.com 控制台「访问密钥」页获取）");
        }

        log("正在从樱花 frp 拉取隧道配置…");
        String tunnelJson = null;

        // ① 如果玩家填了隧道 id，直接拿那一条
        if (p.sakuraTunnelId != null && !p.sakuraTunnelId.trim().isEmpty()) {
            try {
                tunnelJson = httpGetJson(
                        API_BASE + "/tunnels/" + p.sakuraTunnelId.trim(), token);
                log("已取到隧道 " + p.sakuraTunnelId);
            } catch (Throwable t) {
                log("取指定隧道失败：" + t + "，改试列表");
            }
        }

        // ② 否则列出来取第一条 TCP 隧道
        if (tunnelJson == null) {
            final String list = httpGetJson(API_BASE + "/tunnels", token);
            final org.json.JSONObject root = new org.json.JSONObject(list);
            final org.json.JSONArray arr = root.optJSONArray("tunnels");
            if (arr == null || arr.length() == 0) {
                throw new IllegalStateException(
                        "樱花账号下没有隧道。请先到 natfrp.com 控制台创建一条 TCP 隧道"
                                + "（本地端口填 " + p.localPort + "）");
            }
            org.json.JSONObject picked = null;
            for (int i = 0; i < arr.length(); i++) {
                final org.json.JSONObject t = arr.getJSONObject(i);
                final String type = t.optString("type", "");
                if ("tcp".equalsIgnoreCase(type)) {
                    picked = t;
                    break;
                }
            }
            if (picked == null) {
                picked = arr.getJSONObject(0);
            }
            tunnelJson = picked.toString();
        }

        // ③ 拼 frpc 配置
        final org.json.JSONObject t = new org.json.JSONObject(tunnelJson);
        final String host = firstNonEmpty(t, "host", "server", "node_host");
        final int port = firstInt(t, 7000, "port", "server_port", "node_port");
        final int remotePort = firstInt(t, 0, "remote_port", "remotePort");
        final String name = firstNonEmpty(t, "name", "id");
        if (host == null || host.isEmpty()) {
            throw new IllegalStateException("樱花返回的隧道信息里没有服务器地址");
        }

        final StringBuilder sb = new StringBuilder();
        sb.append("serverAddr = \"").append(host).append("\"\n");
        sb.append("serverPort = ").append(port).append("\n");
        sb.append("auth.method = \"token\"\n");
        sb.append("auth.token = \"").append(token).append("\"\n");
        sb.append("\n[[proxies]]\n");
        sb.append("name = \"").append(name == null || name.isEmpty() ? "qcl-mc" : name)
                .append("\"\n");
        sb.append("type = \"tcp\"\n");
        sb.append("localIP = \"127.0.0.1\"\n");
        sb.append("localPort = ").append(p.localPort).append("\n");
        if (remotePort > 0) {
            sb.append("remotePort = ").append(remotePort).append("\n");
        }

        final File f = new File(tunnelDir(), "frpc.toml");
        final java.io.Writer w = new java.io.OutputStreamWriter(
                new java.io.FileOutputStream(f), "UTF-8");
        try {
            w.write(sb.toString());
        } finally {
            w.close();
        }
        log("樱花隧道配置已写入（服务器 " + host + ":" + port + "）");
        return f;
    }

    @Override
    protected String pendingPublicAddress(TunnelProfile p) {
        // 樱花的公网地址由服务端分配，配置里可能没有 —— 交给日志解析
        return null;
    }

    // ---------------------------------------------------------------- HTTP

    private static String httpGetJson(String url, String token) throws Exception {
        final java.net.HttpURLConnection c =
                (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent", "QCL-Launcher");
        c.setRequestProperty("Authorization", "Bearer " + token);
        try {
            final int code = c.getResponseCode();
            final java.io.InputStream in = code >= 200 && code < 300
                    ? c.getInputStream() : c.getErrorStream();
            final java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            if (in != null) {
                final byte[] buf = new byte[8 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    bos.write(buf, 0, n);
                }
                in.close();
            }
            final String body = new String(bos.toByteArray(), "UTF-8");
            if (code == 401 || code == 403) {
                throw new java.io.IOException("访问密钥无效或已过期（HTTP " + code + "）");
            }
            if (code < 200 || code >= 300) {
                throw new java.io.IOException("HTTP " + code + "：" + trim(body));
            }
            return body;
        } finally {
            c.disconnect();
        }
    }

    private static String firstNonEmpty(org.json.JSONObject o, String... keys) {
        for (String k : keys) {
            final String v = o.optString(k, "");
            if (!v.isEmpty()) {
                return v;
            }
        }
        return null;
    }

    private static int firstInt(org.json.JSONObject o, int def, String... keys) {
        for (String k : keys) {
            final int v = o.optInt(k, Integer.MIN_VALUE);
            if (v != Integer.MIN_VALUE) {
                return v;
            }
        }
        return def;
    }

    private static String trim(String s) {
        if (s == null) {
            return "";
        }
        final String t = s.replace('\n', ' ').trim();
        return t.length() > 120 ? t.substring(0, 120) : t;
    }
}
