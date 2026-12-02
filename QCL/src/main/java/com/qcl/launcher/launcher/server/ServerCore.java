package com.qcl.launcher.launcher.server;

import java.util.ArrayList;
import java.util.List;

/**
 * Minecraft Java 版**服务端核心**类型。
 *
 * <p>为什么用枚举而不是一堆字符串常量：核心类型会一路贯穿「选核心 → 拉版本 → 拼下载地址 →
 * 决定启动参数」，中间任何一处写成魔法字符串都可能拼错（比如 {@code "neoforge"} 与
 * {@code "neoForge"}）。枚举把「显示名 / 目录名 / 是否要跑安装器 / 是否支持 --nogui」
 * 这些**跟核心强绑定的事实**收在一处，UI 与运行时都只读这里，不会各写一份。
 *
 * <p>★ 各核心的差异（不是拍脑袋，是逐个核对官方文档/实测得出的）：
 * <ul>
 *   <li><b>原版</b>：启动器只需下官方 {@code server.jar}，无安装步骤。</li>
 *   <li><b>Paper / Purpur</b>：直接给可执行的核心 jar（Paper 由 build 号区分，Purpur 的下载地址带 build 号）。</li>
 *   <li><b>Fabric</b>：官方给的是**服务端启动器 jar**（{@code .../server/jar}），
 *       jar 里只有一个 {@code ServerLauncher}，**首次启动时自己联网拉 loader + 原版库**。
 *       所以它「不用装安装器，但首启必须联网」。</li>
 *   <li><b>Quilt</b>：官方**没有** {@code /server/jar} 这个接口（实测 404），
 *       只能用 quilt-installer 装出服务端目录，所以算「需要安装器」。</li>
 *   <li><b>Forge / NeoForge</b>：只发布 installer jar，必须先在本地跑一遍安装器生成
 *       {@code libraries/} 与启动参数文件，因此算「需要安装器」。</li>
 *   <li><b>Velocity</b>：代理端，不是游戏服；它的「版本」是 Velocity 自己的版本号（3.x/4.x），
 *       不是 Minecraft 版本。默认端口同 25565，但没有 GUI 一说，也没有 {@code --nogui}。</li>
 * </ul>
 */
public enum ServerCore {

    VANILLA("vanilla", "原版 (Vanilla)", false, true, false, false, 25565),

    PAPER("paper", "Paper", false, true, false, false, 25565),

    PURPUR("purpur", "Purpur", false, true, false, false, 25565),

    FABRIC("fabric", "Fabric", false, true, false, true, 25565),

    QUILT("quilt", "Quilt", true, true, false, true, 25565),

    FORGE("forge", "Forge", true, true, false, false, 25565),

    NEOFORGE("neoforge", "NeoForge", true, true, false, false, 25565),

    VELOCITY("velocity", "Velocity（代理端）", false, false, true, false, 25565);

    /** 目录名 / 存档里用的稳定标识，**不要随版本改名**，否则老目录会找不到 */
    private final String id;
    /** 界面显示名 */
    private final String displayName;
    /** 是否必须先跑安装器（Forge/NeoForge/Quilt） */
    private final boolean requiresInstaller;
    /** 是否支持关闭 GUI 的参数（Velocity 没有 GUI，传了会被当成未知参数） */
    private final boolean supportsNoGui;
    /** 是否代理端（Velocity）：代理端不生成世界、玩法也不同，UI 要分开列 */
    private final boolean proxy;
    /** 首次启动时 jar 自己联网补库（Fabric/Quilt 的启动器 jar 就是这个行为） */
    private final boolean needsOnlineBootstrap;
    /** 默认端口 */
    private final int defaultPort;

    ServerCore(String id, String displayName, boolean requiresInstaller, boolean supportsNoGui,
               boolean proxy, boolean needsOnlineBootstrap, int defaultPort) {
        this.id = id;
        this.displayName = displayName;
        this.requiresInstaller = requiresInstaller;
        this.supportsNoGui = supportsNoGui;
        this.proxy = proxy;
        this.needsOnlineBootstrap = needsOnlineBootstrap;
        this.defaultPort = defaultPort;
    }

    /** 目录名 / 配置里的稳定标识 */
    public String getId() {
        return id;
    }

    /** 界面显示名（中文） */
    public String getDisplayName() {
        return displayName;
    }

    /** 需要先跑安装器（installer jar）才能得到可启动的服务端 */
    public boolean isRequiresInstaller() {
        return requiresInstaller;
    }

    /** 支持 {@code --nogui}（代理端没有 GUI，返回 false） */
    public boolean isSupportsNoGui() {
        return supportsNoGui;
    }

    /** 代理端（Velocity） */
    public boolean isProxy() {
        return proxy;
    }

    /** 首次启动要联网补库（Fabric/Quilt 的启动器 jar） */
    public boolean isNeedsOnlineBootstrap() {
        return needsOnlineBootstrap;
    }

    /** 默认端口（server.properties 的 server-port / velocity.toml 的 bind） */
    public int getDefaultPort() {
        return defaultPort;
    }

    /** 游戏服核心（排除代理端），给「新建服务器」列表用 */
    public static List<ServerCore> gameServers() {
        List<ServerCore> list = new ArrayList<>();
        for (ServerCore core : values()) {
            if (!core.proxy) {
                list.add(core);
            }
        }
        return list;
    }

    /** 代理端核心（目前只有 Velocity） */
    public static List<ServerCore> proxies() {
        List<ServerCore> list = new ArrayList<>();
        for (ServerCore core : values()) {
            if (core.proxy) {
                list.add(core);
            }
        }
        return list;
    }

    /**
     * 按 id 反查。配置/数据库里只存 id，读回来必须能还原成枚举；
     * 未知 id 返回 null（让调用方显式处理，不要静默退化成 VANILLA —— 那会把用户的服务端装成原版）。
     */
    public static ServerCore fromId(String id) {
        if (id == null) {
            return null;
        }
        String trim = id.trim();
        for (ServerCore core : values()) {
            if (core.id.equalsIgnoreCase(trim)) {
                return core;
            }
        }
        return null;
    }

    /**
     * 关闭 GUI 的参数。
     *
     * <p>★ 分界线在 **1.14**，这是从官方 server.jar 里核对出来的（不是凭印象）：
     * <ul>
     *   <li>1.13.2 的 {@code net/minecraft/server/MinecraftServer.class} **不引用 joptsimple**，
     *       参数是裸的 {@code nogui}（{@code args[0].equals("nogui")}）；</li>
     *   <li>1.14.4 起同一个类改用 joptsimple，选项名在 class 里仍是字面量 {@code "nogui"}
     *       （joptparse 的选项名不带横线），但**命令行形式变成 {@code --nogui}**。</li>
     * </ul>
     * 所以直接按「class 里有没有 {@code --nogui} 字面量」判断会误判 —— 两种版本都只有 {@code "nogui"}
     * 这五个字母，差别在于有没有 joptparser。这也是为什么这里要按 MC 版本给，而不能写死一个。
     *
     * <p>Forge / NeoForge 也沿用这条规则：它们的启动入口最终把参数转交给原版的参数解析器，
     * 所以 1.13 及更早给 {@code nogui}、1.14 起给 {@code --nogui}。若真机上发现某个
     * Forge 版本不认，运行层应「先试本方法给的、失败再试另一种」—— 不要在枚举里加第三套规则。
     *
     * @return 该传的参数；不支持（Velocity）返回 null
     */
    public String noGuiArgument(String mcVersion) {
        if (!this.supportsNoGui) {
            // 代理端（Velocity）没有 GUI 概念，传了会被当未知参数
            return null;
        }
        // ★ 1.6.6：与 ServerConfig.noGuiArgument 保持**完全一致**的口径。
        //   实测分界在 1.14：≤1.13.2 的 MinecraftServer.class 不引用 joptsimple，
        //   只认裸 nogui；1.14 起改用 joptsimple 解析，要写 --nogui。
        return "nogui".equals(com.qcl.launcher.launcher.server.ServerConfig
                .noGuiArgument(mcVersion)) ? "nogui" : "--nogui";
    }

    /** mcVersion 的主版本号 ≤ minor（如 "1.13.2" ≤ 13）。解析不出来时按 false 处理（宁可用新参数）。 */
    private static boolean isAtMost(String mcVersion, int minor) {
        if (mcVersion == null) {
            return false;
        }
        String[] parts = mcVersion.trim().split("\\.");
        if (parts.length < 2) {
            return false;
        }
        try {
            return Integer.parseInt(parts[0]) == 1 && Integer.parseInt(parts[1]) <= minor;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
