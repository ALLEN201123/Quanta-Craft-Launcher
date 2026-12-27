package com.qcl.launcher.launcher.list.local.game;

/**
 * ★ 1.6.6：版本列表条目。
 *
 * <p><b>本次新增两个字段</b>（{@link #realId} / {@link #releaseTimeMs}），
 * 解决「玩家把文件夹改名后排序全乱」的根本问题。
 *
 * <h2>为什么不能只看 {@link #name}</h2>
 * {@code name} 是**文件夹名**。玩家完全可以把它改成任意字符串：
 * <pre>
 *   1.0        → 10      （去掉小数点）
 *   1.0        → 001.0   （前面补零）
 *   1.0        → 1.00    （后面补零）
 *   1.0        → 我的一把刀
 * </pre>
 * 一旦按文件夹名排序，这些都会排错位置（实测：改过名的 1.0 会跑到 26.4 前面）。
 *
 * <h2>可靠依据是版本 json</h2>
 * 每个版本目录里的 {@code <文件夹名>.json}（Minecraft 官方版本清单的副本）
 * 自带两个**玩家改不了**的字段：
 * <ul>
 *   <li>{@code id} —— 官方版本号（如 {@code "1.0"}、{@code "b1.7.3"}），
 *       即使文件夹改名，json 里的 id 仍是原值；</li>
 *   <li>{@code releaseTime} —— 官方发布时间戳，**排序最准确的依据**，
 *       直接对应「版本的新旧」。</li>
 * </ul>
 *
 * <p>所以排序优先级是：<b>{@code releaseTimeMs} &gt; {@code realId} &gt; {@code name}</b>。
 * 前两个从 json 读，只有 json 缺失或损坏时才退化到文件夹名。
 */
public class GameListBean {

    public String iconPath;
    public transient String loader;
    public boolean isSelected;

    /** 文件夹名（玩家可改，界面上显示的也是它）。 */
    public String name;

    /** 界面第二行显示的版本描述（如「1.7.10-Fabric 0.15.11」）。 */
    public String version;

    /**
     * ★ 1.6.6：版本 json 里的**官方 id**（如 {@code "1.0"} / {@code "b1.7.3"}）。
     *
     * <p>为 null 表示这个版本的 json 读不出来（损坏 / 缺失），
     * 此时排序退化到用 {@link #name}。这与「远古版判定」用的是同一个口径 ——
     * 都尽量读 json，读不到才看名字。
     */
    public String realId;

    /**
     * ★ 1.6.6：版本 json 里的**官方发布时间**（毫秒时间戳）。
     *
     * <p>0 表示拿不到。排序时**优先**用它：这是唯一不受文件夹改名影响的「新旧」依据。
     */
    public long releaseTimeMs;

    /**
     * ★ 1.6.6：版本 json 里的 {@code type}（release / snapshot / old_beta / old_alpha）。
     *
     * <p>用于「远古版」分类的**首选**依据：
     * {@code old_alpha} / {@code old_beta} 天然就是远古版，与文件夹名无关。
     */
    public String type;

    public GameListBean(String str, String str2, String str3, boolean z) {
        this.name = str;
        this.version = str2;
        this.iconPath = str3;
        this.isSelected = z;
    }

    /** ★ 1.6.6：是否拿得到可靠的官方元数据（json 读成功时为 true）。 */
    public boolean hasOfficialMeta() {
        return this.releaseTimeMs > 0L || (this.type != null && !this.type.isEmpty());
    }
}
