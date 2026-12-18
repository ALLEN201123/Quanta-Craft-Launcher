package com.qcl.launcher.utils.ui;

import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.WeakHashMap;

/**
 * ★ 1.7.3：**动态染色监听**（修「版本列表里突然冒出一个颜色与众不同的条目、几乎所有的列表都有」）。
 *
 * <p><b>根因</b>：1.5.2 的 {@link ThemeRefreshUtils#apply(android.app.Activity, int)} 只在
 * 调用那一刻对**当时已经在视图树里**的 View 做一次性遍历染色（{@code retintButtons} /
 * {@code CheckBoxTintUtils.apply}）。而 ListView / RecyclerView 的行是**按需 inflate + 复用**的：
 * <ul>
 *   <li>启动那一刻已在屏上的行：被染过（图标带主题色半透明）；</li>
 *   <li>之后滚动才新建出来的行：从没被染过，图标保留原色（日间纯黑 / 夜间纯白）——
 *       于是同一屏里「突然冒出来一个颜色与众不同的」，滚一下又换另一个；</li>
 *   <li>所有用 {@code ThemeRefreshUtils} 染色的列表、对话框都有同样的毛病。</li>
 * </ul>
 *
 * <p><b>修法</b>：在染色遍历时顺手给遇到的每个 {@link ViewGroup} 挂
 * {@link ViewGroup.OnHierarchyChangeListener}；之后任何新加进来的孩子（新 inflate 的行）
 * 一挂上就立刻按**同一个主题色、同一套规则**补染，并递归挂钩它的子容器。
 * 这样无论行是启动时就有的、还是滚动新建的，外观完全一致。
 *
 * <p>说明：本工程没有任何地方使用 OnHierarchyChangeListener（已全工程检索确认），
 * 所以这里直接设置不会覆盖业务监听器。
 */
public final class ThemeTintWatcher {

    /** 最近一次染色用的主题色（全应用同一主题色）。 */
    private static volatile int currentColor = 0;

    /** 已挂过监听的容器（弱引用，避免泄漏已销毁的视图）。 */
    private static final WeakHashMap<ViewGroup, Boolean> HOOKED = new WeakHashMap<>();

    private ThemeTintWatcher() {
    }

    /**
     * 给 Activity 的 decorView 安装动态染色（幂等）。
     */
    public static void install(android.app.Activity activity, int color) {
        if (activity == null || color == 0) {
            return;
        }
        try {
            View decor = activity.getWindow() == null ? null : activity.getWindow().getDecorView();
            if (decor != null) {
                currentColor = color;
                hookAndTint(decor, color);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 给任意视图树（例如对话框的 decorView）安装动态染色（幂等）。
     */
    public static void install(View root, int color) {
        if (root == null || color == 0) {
            return;
        }
        try {
            currentColor = color;
            hookAndTint(root, color);
        } catch (Throwable ignored) {
        }
    }

    /** 递归：对当前节点染色 + 给容器挂监听 + 递归孩子。 */
    private static void hookAndTint(final View view, final int color) {
        if (view == null) {
            return;
        }
        tintNode(view, color);
        if (view instanceof ViewGroup) {
            final ViewGroup g = (ViewGroup) view;
            attachHook(g);
            int n = g.getChildCount();
            for (int i = 0; i < n; i++) {
                hookAndTint(g.getChildAt(i), color);
            }
        }
    }

    /** 给容器挂上层级变化监听（用 WeakHashMap 保证只挂一次）。 */
    private static void attachHook(final ViewGroup g) {
        if (g == null) {
            return;
        }
        synchronized (HOOKED) {
            if (HOOKED.containsKey(g)) {
                return;
            }
            HOOKED.put(g, Boolean.TRUE);
        }
        try {
            g.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
                @Override
                public void onChildViewAdded(View parent, View child) {
                    try {
                        int c = currentColor;
                        if (c != 0 && child != null) {
                            hookAndTint(child, c);
                        }
                    } catch (Throwable ignored) {
                    }
                }

                @Override
                public void onChildViewRemoved(View parent, View child) {
                }
            });
        } catch (Throwable ignored) {
        }
    }

    /**
     * 对单个节点按与 {@code ThemeRefreshUtils.retintButtons} / {@code CheckBoxTintUtils}
     * 完全一致的规则染色（幂等）。
     */
    private static void tintNode(View view, int color) {
        if (view == null || color == 0) {
            return;
        }
        try {
            if (view instanceof Switch) {
                Switch sw = (Switch) view;
                ColorStateList cs = ColorStateList.valueOf(color);
                sw.setThumbTintList(cs);
                sw.setTrackTintList(cs);
                return;
            }
            if (view instanceof CompoundButton) {
                ((CompoundButton) view).setButtonTintList(ColorStateList.valueOf(color));
                return;
            }
            if (view instanceof ProgressBar) {
                ProgressBar pb = (ProgressBar) view;
                ColorStateList cs = ColorStateList.valueOf(color);
                pb.setIndeterminateTintList(cs);
                pb.setProgressTintList(cs);
                return;
            }
            if (view instanceof ImageView && !(view instanceof ImageButton)) {
                ImageView iv = (ImageView) view;
                Drawable d = iv.getDrawable();
                if (d != null && iv.getImageTintList() != null) {
                    iv.setImageTintList(ColorStateList.valueOf(color));
                }
                return;
            }
            if (view instanceof Button || view instanceof ImageButton) {
                Drawable bg = view.getBackground();
                if (bg instanceof GradientDrawable) {
                    Drawable m = bg.mutate();
                    if (m instanceof GradientDrawable) {
                        ((GradientDrawable) m).setColor(color);
                    }
                } else if (bg != null) {
                    Drawable m = bg.mutate();
                    m.setTintList(ColorStateList.valueOf(withAlpha(color, 0x55)));
                    m.setTintMode(android.graphics.PorterDuff.Mode.SRC_IN);
                    view.setBackground(m);
                }
                return;
            }
            if (view instanceof TextView && view.isClickable()) {
                Drawable bg = view.getBackground();
                if (bg != null) {
                    Drawable m = bg.mutate();
                    m.setTintList(ColorStateList.valueOf(withAlpha(color, 0x33)));
                    m.setTintMode(android.graphics.PorterDuff.Mode.SRC_IN);
                    view.setBackground(m);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static int withAlpha(int color, int alpha0to255) {
        int a = Math.max(0, Math.min(255, alpha0to255));
        return (color & 0x00FFFFFF) | (a << 24);
    }
}
