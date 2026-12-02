package com.qcl.launcher.launcher.tunnel;

/**
 * ★★★★★ 1.6.6：隧道配置（玩家填的东西）。
 *
 * <p>一个类装下所有后端需要的字段 —— 而不是每个后端一个配置类：
 * 界面上也就一份表单，切后端时只显示相关字段，比来回 new 对象简单。
 */
public final class TunnelProfile {

    /** 要暴露的本地端口（MC 服务端默认 25565）。 */
    public int localPort = 25565;

    // ---------------- 自建 frps ----------------
    /** frps 服务器地址，如 {@code 1.2.3.4}。 */
    public String frpServerAddr = "";
    /** frps 端口，默认 7000。 */
    public int frpServerPort = 7000;
    /** frp 认证 token。 */
    public String frpToken = "";
    /** 远程端口（服务端分配给你的公网端口）。 */
    public int frpRemotePort = 0;
    /**
     * 直接粘贴完整 frpc.toml。
     *
     * <p>★ 优先级高于上面的分字段：玩家从服务商那儿拿到配置文本，
     * 直接粘进来最省事，也避免我们漏写某个新版字段。
     */
    public String frpConfigText = "";

    // ---------------- 樱花 frp ----------------
    /** 樱花 frp 的访问 token（在它面板「访问密钥」页拿）。 */
    public String sakuraToken = "";
    /** 樱花隧道 id（可选；空则自动建一条）。 */
    public String sakuraTunnelId = "";

    // ---------------- 魅 frp ----------------
    /** 魅 frp 的用户 token。 */
    public String mefrpToken = "";
    /** 魅 frp 隧道 id。 */
    public String mefrpTunnelId = "";

    // ---------------- bore ----------------
    /** bore 服务端地址，默认 {@code bore.pub}。 */
    public String boreServer = "bore.pub";
    /** bore 控制端口，默认 7835。 */
    public int borePort = 7835;
    /** 想要的公网端口（0 = 让服务端随机分配）。 */
    public int boreRemotePort = 0;

    // ---------------- STUN ----------------
    /**
     * STUN 服务器列表（逗号分隔）。
     *
     * <p>默认用公开免费的那些 —— 不需要注册，这是未成年玩家唯一零门槛的路。
     */
    public String stunServers = DEFAULT_STUN_SERVERS;

    // ---------------- EasyTier ----------------
    /** EasyTier 网络名。 */
    public String easyTierNetworkName = "";
    /** EasyTier 网络密码。 */
    public String easyTierNetworkSecret = "";

    /**
     * 公开 STUN 服务器（照 Minexa 实测可用的那批）。
     *
     * <p>★ 这些都不需要账号。但要注意：STUN 只负责「发现自己公网地址」，
     * 后续还得能打洞成功（取决于 NAT 类型），所以 {@link StunTunnelBackend}
     * 里会做 NAT 诊断。
     */
    public static final String DEFAULT_STUN_SERVERS =
            "stun.nextcloud.com:3478,"
                    + "stun.freeswitch.org:3478,"
                    + "stun.telnyx.com:3478,"
                    + "stun.sonetel.com:3478,"
                    + "fwa.lifesizecloud.com:3478";

    /** 深拷贝（管理器会缓存一份，避免玩家改表单影响到运行中的隧道）。 */
    public TunnelProfile copy() {
        final TunnelProfile p = new TunnelProfile();
        p.localPort = this.localPort;
        p.frpServerAddr = this.frpServerAddr;
        p.frpServerPort = this.frpServerPort;
        p.frpToken = this.frpToken;
        p.frpRemotePort = this.frpRemotePort;
        p.frpConfigText = this.frpConfigText;
        p.sakuraToken = this.sakuraToken;
        p.sakuraTunnelId = this.sakuraTunnelId;
        p.mefrpToken = this.mefrpToken;
        p.mefrpTunnelId = this.mefrpTunnelId;
        p.boreServer = this.boreServer;
        p.borePort = this.borePort;
        p.boreRemotePort = this.boreRemotePort;
        p.stunServers = this.stunServers;
        p.easyTierNetworkName = this.easyTierNetworkName;
        p.easyTierNetworkSecret = this.easyTierNetworkSecret;
        return p;
    }
}
