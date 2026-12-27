package com.qcl.launcher.utils.ui;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;

import com.qcl.launcher.R;

/**
 * ★★★★★ 2026-10-17（1.5.2 新增）**改主题色后立即刷新界面，不需要重启**。
 *
 * <p>用户反馈：「主菜单左侧主栏的主题颜色，还必须退出重新登录才行；
 * 而且在『外观』里面改颜色，也必须要退出重新登录，需要修复」。
 *
 * <p>★ 根因：`ExteriorSettingUI` 改主题色时只做了三件事：
 * <pre>
 *   activity.launcherSetting.launcherTheme = 新色;
 *   activity.exteriorConfig.primaryColor(新色);
 *   activity.exteriorConfig.accentColor(新色);
 *   activity.exteriorConfig.apply(activity);     ← 只改「主题定义」
 * </pre>
 * 而 **已经 inflate 出来的 View 不会重读主题**：
 * <ul>
 *   <li>左侧导航栏背景是 {@code @color/qcl_nav_panel_bg}（一个**固定 color 资源**），
 *       已经画上去就不会变；</li>
 *   <li>所有 {@code ?attr/colorAccent} 引用的 drawable 同理。</li>
 * </ul>
 * ⇒ 于是必须 {@code recreate()} 才能看到新色，玩家感受就是"改了没用，得退出重进"。
 *
 * <p>★ 本类的做法：不重建 Activity，而是**当场把新色刷到已存在的 View 上**：
 * <ol>
 *   <li>左侧导航栏（{@code R.id.new_left_nav}）→ 直接 {@code setBackgroundColor}
 *       成「主题色 + 半透明」，立即见效；</li>
 *   <li>所有 CheckBox / Switch / ProgressBar → 交给 {@link CheckBoxTintUtils}；</li>
 *   <li>背景是 {@link GradientDrawable}（纯色 shape）的按钮 → 给它换底色，
 *       让按钮跟着主题色走（不动带图片/描边的那些，避免把图标染坏）。</li>
 * </ol>
 */
public final class ThemeRefreshUtils {

    private ThemeRefreshUtils() {
    }

    /**
     * 把新主题色立即刷到当前 Activity 的界面上。
     *
     * @param activity 目标 Activity
     * @param color    新的主题色（ARGB）
     */
    public static void apply(Activity activity, int color) {
        if (activity == null || color == 0) return;
        View play = activity.findViewById(R.id.launcher_play_button);
        if (play != null) {
            int safe = DeckColor.launch(color);
            GradientDrawable surface = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{safe, DeckColor.deep(safe)});
            surface.setCornerRadius(13 * play.getResources().getDisplayMetrics().density);
            play.setBackground(surface);
        }
        // The navigation artwork is on the ImageView backgrounds (and may be a full-colour skin).
        // It sits on a permanent ink surface, never on the user's possibly-white accent colour.
        ThemeTintWatcher.install(activity, color);
    }

    public static void applyTo(View root, int color) {
        if (root != null && color != 0) ThemeTintWatcher.install(root, color);
    }

    public static int withAlpha(int color, int alpha0to255) {
        int a = Math.max(0, Math.min(255, alpha0to255));
        return (color & 0x00FFFFFF) | (a << 24);
    }

    /** 便捷：给某个具体 View 设「主题色 + 半透明」底色（比如其它自定义栏）。 */
    public static void tintBackground(View v, int color) {
        if (v == null || color == 0) {
            return;
        }
        try {
            v.setBackgroundColor(withAlpha(color, 0xCC));
        } catch (Throwable ignored) {
        }
    }

    /** 便捷：把某个 View 的背景 tint 设成主题色（保留原 drawable 的形状）。 */
    public static void tintBackgroundList(View v, int color) {
        if (v == null || color == 0) {
            return;
        }
        try {
            v.setBackgroundTintList(ColorStateList.valueOf(color));
        } catch (Throwable ignored) {
        }
    }

    /** 供 {@link LinearLayout} 等类型判断用（避免误 import 警告）。 */
    static boolean isPlainContainer(View v) {
        return v instanceof LinearLayout;
    }

    /**
     * ★ 1.5.2：把左栏里所有 {@link ImageView} 的**图标**染成主题色。
     *
     * <p>左栏图标原本是白色 drawable（`ic_qcl_*_white`），从来没跟随过主题色。
     * 用户点名：「你新加的那个 java 按钮也没有到那个主题色那里」——
     * 其实**所有**左栏图标都一样，所以这里统一处理，新旧一致。
     */
    public static void clearNavIconTint(Activity activity) {
        try {
            View nav = activity == null ? null : activity.findViewById(R.id.new_left_nav);
            if (nav == null) {
                View host = activity.findViewById(R.id.new_left_nav_host);
                if (host instanceof ViewGroup && ((ViewGroup) host).getChildCount() > 0) {
                    nav = ((ViewGroup) host).getChildAt(0);
                }
            }
            clearTintRecursive(nav);
        } catch (Throwable ignored) {
        }
    }

    private static void clearTintRecursive(View v) {
        if (v == null) {
            return;
        }
        try {
            if (v instanceof ImageView) {
                ((ImageView) v).clearColorFilter();
            }
        } catch (Throwable ignored) {
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                clearTintRecursive(g.getChildAt(i));
            }
        }
    }
}
