package com.qcl.launcher.launcher.tunnel;

import java.io.File;

/**
 * ★★★★★ 1.6.6：【魅 frp 后端 —— ⚠️ 需年满 18 周岁】。
 *
 * <h2>⚠️ 年龄限制</h2>
 * <b>魅 frp 同样要求实名 + 年满 18 周岁。</b>未成年玩家请用
 * {@link StunTunnelBackend STUN 打洞} 或 {@link BoreBackend bore}。
 *
 * <h2>与樱花的差异</h2>
 * 只是 API 端点和字段名不同，流程完全一样：
 * token → 拉隧道 → 拼 frpc 配置 → 交给统一的 {@link FrpcProcessManager}。
 *
 * <p>API 照 Minexa 的 {@code MeFrpApi.kt}。魅 frp 的接口相对简单，
 * 通常一次 {@code GET /api/tunnel} 就返回全部隧道。
 */
public final class MeFrpBackend extends FrpcBackendBase {

    public static final String ID = "mefrp";
    public static final String LANE = "frp";

    /** 魅 frp API 基址。 */
    private static final String API_BASE = "https://api.mefrp.com/api";

    public MeFrpBackend(android.content.Context ctx,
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
        return "魅 frp";
    }

    @Override
    public boolean isAgeRestricted() {
        // ★ 硬性规定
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
        final String token = p.mefrpToken == null ? "" : p.mefrpToken.trim();
        if (token.isEmpty()) {
            throw new IllegalArgumentException(
                    "请填魅 frp 的用户密钥（在 mefrp.com 控制台获取）");
        }

        log("正在从魅 frp 拉取隧道配置…");
        org.json.JSONObject tunnel = null;

        // ① 指定隧道 id
        if (p.mefrpTunnelId != null && !p.mefrpTunnelId.trim().isEmpty()) {
            try {
                final String body = httpGetJson(
                        API_BASE + "/tunnel/" + p.mefrpTunnelId.trim(), token);
                tunnel = unwrap(new org.json.JSONObject(body));
                log("已取到隧道 " + p.mefrpTunnelId);
            } catch (Throwable t) {
                log("取指定隧道失败：" + t + "，改试列表");
            }
        }

        // ② 列表里挑第一条 TCP
        if (tunnel == null) {
            final String body = httpGetJson(API_BASE + "/tunnel", token);
            final org.json.JSONObject root = new org.json.JSONObject(body);
            org.json.JSONArray arr = root.optJSONArray("data");
            if (arr == null) {
                arr = root.optJSONArray("tunnels");
            }
            if (arr == null || arr.length() == 0) {
                throw new IllegalStateException(
                        "魅 frp 账号下没有隧道。请先到 mefrp.com 创建一条 TCP 隧道"
                                + "（本地端口填 " + p.localPort + "）");
            }
            for (int i = 0; i < arr.length(); i++) {
                final org.json.JSONObject t = arr.getJSONObject(i);
                final String type = t.optString("type", "");
                if ("tcp".equalsIgnoreCase(type)) {
                    tunnel = t;
                    break;
                }
            }
            if (tunnel == null) {
                tunnel = arr.getJSONObject(0);
            }
        }

        final String host = firstNonEmpty(tunnel, "serverAddr", "server", "host", "node");
        final int port = firstInt(tunnel, 7000, "serverPort", "port");
        final int remotePort = firstInt(tunnel, 0, "remotePort", "remote_port");
        final String name = firstNonEmpty(tunnel, "name", "id");
        if (host == null || host.isEmpty()) {
            throw new IllegalStateException("魅 frp 返回的隧道信息里没有服务器地址");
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
        log("魅 frp 隧道配置已写入（" + host + ":" + port + "）");
        return f;
    }

    @Override
    protected String pendingPublicAddress(TunnelProfile p) {
        return null;   // 由日志解析
    }

    /** 有的接口把隧道包在 {@code {"data": {...}}} 里。 */
    private static org.json.JSONObject unwrap(org.json.JSONObject o) {
        final org.json.JSONObject d = o.optJSONObject("data");
        return d != null ? d : o;
    }

    private static String httpGetJson(String url, String token) throws Exception {
        final java.net.HttpURLConnection c =
                (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent", "QCL-Launcher");
        // 魅 frp 用自定义头，兼容 Bearer
        c.setRequestProperty("Authorization", token);
        c.setRequestProperty("X-Token", token);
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
                throw new java.io.IOException("密钥无效或已过期（HTTP " + code + "）");
            }
            if (code < 200 || code >= 300) {
                throw new java.io.IOException("HTTP " + code);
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
}
