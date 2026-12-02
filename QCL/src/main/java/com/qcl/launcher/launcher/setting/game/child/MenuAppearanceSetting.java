package com.qcl.launcher.launcher.setting.game.child;

/**
 * ★ 1.6.6：游戏内菜单（侧边悬浮条）的外观设置。
 *
 * <p>加这个的原因：{@code MenuView.onDraw()} 原来把颜色写死成
 * {@code R.color.launcher_ui_background}（#00000000，全透明）与
 * {@code launcher_ui_background_light}（#BCE6E6E6）两个常量 ——
 * 玩家在游戏里看到的是一条几乎看不见的透明条，
 * 而设置里**没有任何地方能改它**。这一版把它开放出来。
 *
 * <p>设计取舍：
 * <ul>
 *   <li>颜色用 ARGB int 存，不用资源 id —— 存的是玩家选的实际值，
 *       换主题/换日夜不会把玩家配置顶掉。</li>
 *   <li>圆角与宽度用 dp 存，避免不同密度设备上跑偏。</li>
 *   <li>所有字段都带默认值构造函数，旧 json 反序列化缺字段时拿到的是默认，
 *       不会出现 0（黑色 0 宽）这种"改坏了"的状态。</li>
 * </ul>
 */
public class MenuAppearanceSetting {

    /** 主色（未拖动时的条身颜色）。默认半透明深灰，比原来的全透明可见。 */
    public int menuColor = 0xB31E2126;

    /** 按下 / 拖动时的颜色。默认比主色亮一点，形成反馈。 */
    public int menuColorPressed = 0xCC2E3238;

    /** 图标颜色（那条竖杠）。 */
    public int iconColor = 0xFFE6E8EC;

    /** 圆角（dp）。 */
    public int cornerRadiusDp = 10;

    /** 条身宽度（dp）。 */
    public int widthDp = 10;

    /** 条身总高度（dp）。 */
    public int heightDp = 60;

    /** 是否显示描边（调试用，默认关）。 */
    public boolean showOutline = false;

    // ==================== ★ 1.6.6：游戏内「菜单面板」外观 ====================
    //
    //   注意区分两个东西：
    //     · 悬浮窗（MenuFloat，游戏里那个圆形小按钮）—— 保持原样：透明底
    //       + 深灰圆环，玩家熟悉的样子不动。
    //     · 菜单面板（点开悬浮窗后的那一大块，background=@drawable/game_float_window）
    //       —— 这块原来是写死的 #CCE9E9E9（浅灰白，80% 不透明），
    //       跟 QCL 全局的深色半透明风格完全不是一套，看着像塑料。
    //       这里把它开放成可配置。

    /** 菜单面板底色（默认深色半透明，与 QCL 全站一致）。 */
    public int panelColor = 0xE61A1D22;

    /** 菜单面板描边色。 */
    public int panelStrokeColor = 0x33FFFFFF;

    /** 菜单面板描边宽度（dp，0 = 不描边）。 */
    public int panelStrokeWidthDp = 1;

    /** 菜单面板圆角（dp）。 */
    public int panelCornerDp = 10;

    /** 菜单面板文字颜色。 */
    public int panelTextColor = 0xFFE8EAEF;

    public MenuAppearanceSetting() {
    }

    public MenuAppearanceSetting(int menuColor, int menuColorPressed, int iconColor,
                                 int cornerRadiusDp, int widthDp, int heightDp,
                                 boolean showOutline) {
        this.menuColor = menuColor;
        this.menuColorPressed = menuColorPressed;
        this.iconColor = iconColor;
        this.cornerRadiusDp = cornerRadiusDp;
        this.widthDp = widthDp;
        this.heightDp = heightDp;
        this.showOutline = showOutline;
    }

    /**
     * ★ 把缺省字段补回默认值。
     *
     * <p>Gson 反序列化旧 json 时，文件里没有的字段会保持字段初始化值（不会被置 0），
     * 但如果玩家手动改过 json 把值写成了负数/0，这里兜一下，
     * 避免出现「菜单变成一条看不见的线」这种把自己坑进去的状态。
     */
    public void sanitize() {
        if (cornerRadiusDp < 0) {
            cornerRadiusDp = 10;
        }
        if (widthDp < 2) {
            widthDp = 10;
        }
        if (heightDp < 20) {
            heightDp = 60;
        }
        // 面板：圆角与描边宽度不允许负值；描边 0 表示不要描边，合法。
        if (panelCornerDp < 0) {
            panelCornerDp = 10;
        }
        if (panelStrokeWidthDp < 0) {
            panelStrokeWidthDp = 1;
        }
    }

    /** 面板底色但**强制保留透明度**：太不透明会挡视线，太透明会看不清字。 */
    public int effectivePanelColor() {
        int alpha = (panelColor >>> 24) & 0xFF;
        if (alpha < 0x66) {
            alpha = 0x66;      // 低于 40% 看不清，抬起来
        }
        return (alpha << 24) | (panelColor & 0x00FFFFFF);
    }
}
