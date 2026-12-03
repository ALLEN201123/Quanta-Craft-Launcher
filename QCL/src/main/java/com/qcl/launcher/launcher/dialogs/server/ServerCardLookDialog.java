package com.qcl.launcher.launcher.dialogs.server;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.qcl.launcher.R;
import com.qcl.launcher.launcher.server.ServerConfig;

/**
 * ★ 1.6.9：**服务器卡片的「外观」设置**。
 *
 * <h2>能改什么</h2>
 * <ul>
 *   <li>卡片底色不透明度（0~255）—— 默认 0，即沿用全站玻璃拟态底色；</li>
 *   <li>自定义背景图（从相册/文件里挑一张）；</li>
 *   <li>那张图的显示不透明度；</li>
 *   <li>铺满方式（裁剪铺满 / 完整显示）。</li>
 * </ul>
 *
 * <h2>为什么是对话框而不是新页面</h2>
 * 只有 4 个控件，单页跳转反而更绕；对话框改完直接「保存」就走，
 * 与「内网穿透」「删除服务器」等既有入口一致。
 *
 * <p>改完立刻 {@link #save(ServerConfig)} 写盘，并回调 {@code onChanged}
 * 让列表刷新 —— 玩家不需要退出重进。
 */
public final class ServerCardLookDialog {

    /** 玩家确认后回调（通常是 notifyDataSetChanged）。 */
    public interface OnChanged {
        void onChanged();
    }

    /** 选图请求码（由调用方在 onActivityResult 里转发）。 */
    public static final int REQ_PICK_IMAGE = 0x5EED;

    private ServerCardLookDialog() {
    }

    /**
     * 弹出设置框。
     *
     * @param ctx       上下文
     * @param cfg       目标服务器配置（会被就地修改并保存）
     * @param onChanged 保存后的回调，可为 null
     */
    public static void show(final Context ctx, final ServerConfig cfg, final OnChanged onChanged) {
        if (ctx == null || cfg == null) {
            return;
        }

        final LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        final int pad = dp(ctx, 18);
        root.setPadding(pad, dp(ctx, 8), pad, dp(ctx, 4));

        // ───────── ① 底色不透明度 ─────────
        final TextView alphaLabel = new TextView(ctx);
        alphaLabel.setTextSize(13);
        alphaLabel.setTextColor(0xFF888888);
        alphaLabel.setText("卡片底色不透明度：" + cfg.cardAlpha + " / 255（0 = 全透明）");
        root.addView(alphaLabel);

        final SeekBar alphaBar = new SeekBar(ctx);
        alphaBar.setMax(255);
        alphaBar.setProgress(Math.max(0, Math.min(255, cfg.cardAlpha)));
        alphaBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                alphaLabel.setText("卡片底色不透明度：" + p + " / 255（0 = 全透明）");
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
            }
        });
        root.addView(alphaBar);

        root.addView(divider(ctx));

        // ───────── ② 自定义背景图 ─────────
        final TextView imgLabel = new TextView(ctx);
        imgLabel.setTextSize(13);
        imgLabel.setTextColor(0xFF888888);
        imgLabel.setText(cfg.cardImagePath == null || cfg.cardImagePath.isEmpty()
                ? "自定义背景图：未设置"
                : "自定义背景图：已设置");
        root.addView(imgLabel);

        final LinearLayout imgRow = new LinearLayout(ctx);
        imgRow.setOrientation(LinearLayout.HORIZONTAL);
        imgRow.setPadding(0, dp(ctx, 6), 0, 0);

        final Button pick = new Button(ctx);
        pick.setText("选择图片");
        pick.setAllCaps(false);
        imgRow.addView(pick, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final Button clear = new Button(ctx);
        clear.setText("清除");
        clear.setAllCaps(false);
        imgRow.addView(clear, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        root.addView(imgRow);

        // 图片预览（小方块）
        final ImageView preview = new ImageView(ctx);
        final int ps = dp(ctx, 96);
        final LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ps, ps);
        plp.topMargin = dp(ctx, 8);
        plp.gravity = Gravity.CENTER_HORIZONTAL;
        preview.setLayoutParams(plp);
        preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        refreshPreview(preview, cfg);
        root.addView(preview);

        pick.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    final Intent it = new Intent(Intent.ACTION_GET_CONTENT);
                    it.setType("image/*");
                    it.addCategory(Intent.CATEGORY_OPENABLE);
                    // 用 Activity 上下文才能拿到结果；这里用 chooser 形式让玩家自己选
                    ctx.startActivity(Intent.createChooser(it, "选择卡片背景图"));
                } catch (Throwable t) {
                    android.widget.Toast.makeText(ctx, "打不开图片选择器：" + t.getMessage(),
                            android.widget.Toast.LENGTH_LONG).show();
                }
            }
        });

        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cfg.cardImagePath = "";
                imgLabel.setText("自定义背景图：未设置");
                refreshPreview(preview, cfg);
            }
        });

        root.addView(divider(ctx));

        // ───────── ③ 图片不透明度 ─────────
        final TextView imgAlphaLabel = new TextView(ctx);
        imgAlphaLabel.setTextSize(13);
        imgAlphaLabel.setTextColor(0xFF888888);
        imgAlphaLabel.setText("图片不透明度：" + cfg.cardImageAlpha + " / 255");
        root.addView(imgAlphaLabel);

        final SeekBar imgAlphaBar = new SeekBar(ctx);
        imgAlphaBar.setMax(255);
        imgAlphaBar.setProgress(Math.max(1, Math.min(255, cfg.cardImageAlpha)));
        imgAlphaBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                imgAlphaLabel.setText("图片不透明度：" + p + " / 255");
                preview.setAlpha(Math.max(1, p) / 255f);
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
            }
        });
        root.addView(imgAlphaBar);

        root.addView(divider(ctx));

        // ───────── ④ 铺满方式 ─────────
        final TextView scaleLabel = new TextView(ctx);
        scaleLabel.setTextSize(13);
        scaleLabel.setTextColor(0xFF888888);
        scaleLabel.setText("铺满方式：" + (cfg.cardImageScale == 1 ? "完整显示" : "裁剪铺满"));
        scaleLabel.setPadding(0, dp(ctx, 6), 0, 0);
        scaleLabel.setClickable(true);
        scaleLabel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cfg.cardImageScale = cfg.cardImageScale == 1 ? 0 : 1;
                scaleLabel.setText("铺满方式："
                        + (cfg.cardImageScale == 1 ? "完整显示" : "裁剪铺满"));
            }
        });
        root.addView(scaleLabel);

        final TextView tip = new TextView(ctx);
        tip.setTextSize(11);
        tip.setTextColor(0xFF999999);
        tip.setPadding(0, dp(ctx, 10), 0, 0);
        tip.setText("提示：图片选完后如果没立刻显示，关掉这个对话框再长按一次即可。\n"
                + "底色 0 = 完全透明（沿用全站玻璃拟态）；255 = 纯色不透明。");
        root.addView(tip);

        new AlertDialog.Builder(ctx)
                .setTitle("卡片外观 · " + (cfg.displayName == null ? "" : cfg.displayName))
                .setView(root)
                .setPositiveButton("保存", (d, w) -> {
                    cfg.cardAlpha = alphaBar.getProgress();
                    cfg.cardImageAlpha = Math.max(1, imgAlphaBar.getProgress());
                    cfg.save();
                    if (onChanged != null) {
                        onChanged.onChanged();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 刷新预览图（没图就清掉）。 */
    private static void refreshPreview(ImageView preview, ServerConfig cfg) {
        try {
            if (cfg.cardImagePath == null || cfg.cardImagePath.isEmpty()) {
                preview.setImageDrawable(null);
                final GradientDrawable g = new GradientDrawable();
                g.setColor(0xFF333333);
                g.setCornerRadius(dp(preview.getContext(), 8));
                preview.setBackground(g);
                return;
            }
            final android.graphics.Bitmap bmp =
                    android.graphics.BitmapFactory.decodeFile(cfg.cardImagePath);
            if (bmp == null) {
                preview.setImageDrawable(null);
                return;
            }
            preview.setImageBitmap(bmp);
            preview.setAlpha(Math.max(1, cfg.cardImageAlpha) / 255f);
        } catch (Throwable ignored) {
        }
    }

    private static View divider(Context ctx) {
        final View v = new View(ctx);
        final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(ctx, 1)));
        lp.topMargin = dp(ctx, 8);
        lp.bottomMargin = dp(ctx, 4);
        v.setLayoutParams(lp);
        v.setBackgroundColor(0x22888888);
        return v;
    }

    private static int dp(Context ctx, int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics()));
    }
}
