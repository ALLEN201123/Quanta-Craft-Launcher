package com.qcl.launcher.launcher.tunnel;

/**
 * ★★★★★ 1.6.6：【内网穿透 —— 后端统一接口】。
 *
 * <h2>为什么要做成接口</h2>
 * 手机开 MC 服务端后，让外网能连进来有<b>很多种技术路线</b>，各有各的前提：
 * <ul>
 *   <li><b>STUN 打洞</b>：不需要账号、不需要服务器，但要求 NAT 不太严；</li>
 *   <li><b>Bore</b>：公共实例 bore.pub 免费，不需要账号，但共用带宽；</li>
 *   <li><b>自建 frps</b>：最稳，但要有公网服务器（成本高）；</li>
 *   <li><b>樱花 frp / 魅 frp</b>：现成服务，但要注册实名，<b>需年满 18 岁</b>；</li>
 *   <li><b>EasyTier</b>：组虚拟局域网，适合固定小圈子。</li>
 * </ul>
 * 玩家不该被迫理解这些差异 —— 所以统一抽象成 {@code TunnelBackend}，
 * 由 {@link TunnelManager} 按「当前设备条件 + 玩家选择」调度。
 *
 * <h2>生命周期</h2>
 * <pre>
 *   attachLog(listener) → start(profile) → (RUNNING) → stop()
 * </pre>
 *
 * <h2>★ 通道独立性（关键设计，不能合并）</h2>
 * 三条通道<b>可以同时运行</b>：
 * <pre>
 *   LANE_FRP      → frpc 子进程（自建/Sakura/MeFrp 三者共用，彼此互斥）
 *   LANE_STUN     → 应用内 socket 打洞（不占进程）
 *   LANE_BORE     → 独立子进程
 *   LANE_EASYTIER → VpnService + JNI
 * </pre>
 * 「STUN 一开就把 FRP 关掉」这种设计是错的 —— 玩家可能同时想要
 * 「给熟人用 EasyTier、给陌生人用 bore」。
 */
public interface TunnelBackend {

    /** 后端类型 id（持久化用，不要改）。 */
    String getId();

    /** 显示名（界面用）。 */
    String getDisplayName();

    /**
     * 这个后端是否需要年满 18 岁。
     *
     * <p>★ 樱花 frp / 魅 frp 要求实名认证且年满 18 周岁 —— 这是服务方的硬性规定，
     * 不是我们的限制。界面上必须<b>如实标注并先行提示</b>，
     * 不能等玩家点了才报错（那样只会浪费时间）。
     */
    boolean isAgeRestricted();

    /**
     * 这个后端是否需要玩家自备账号/凭据。
     *
     * @return true 表示要先注册（樱花/魅frp/自建 frps）
     */
    boolean isNeedsAccount();

    /** 这个后端所属的通道（决定能否与其他后端并存）。 */
    String getLane();

    /** 当前状态。 */
    TunnelState getState();

    /**
     * 注入日志回调。
     *
     * <p>★ 必须在 {@link #start} 之前调用。管理器会在界面重建后重新 attach，
     * 所以实现里要允许重复 attach（后挂的覆盖先挂的）。
     */
    void attachLog(TunnelLogListener listener);

    /**
     * 启动隧道。
     *
     * <p>★ 实现必须在<b>后台线程</b>执行（可能涉及下载引擎、同步 HTTP 请求）。
     * 调用方是后台线程，实现里不要假设自己在主线程。
     *
     * @param profile 玩家填的配置
     * @return 成功时回调结果里带公网地址
     */
    TunnelResult start(TunnelProfile profile);

    /** 停止隧道，释放所有资源。可重复调用。 */
    void stop();

    /** 日志回调。 */
    interface TunnelLogListener {
        void onLog(String line);
    }
}
