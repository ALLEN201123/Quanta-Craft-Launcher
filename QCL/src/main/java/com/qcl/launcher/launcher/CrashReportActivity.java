package com.qcl.launcher.launcher;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * QCL 崩溃界面：不再直接回主界面 / 直接退出。
 *
 * <p>左边是完整崩溃日志（可横向+纵向滚动），右边是错误摘要与处置建议；
 * 右下角两个按钮：<b>退出</b> / <b>返回启动器</b>。
 */
public class CrashReportActivity extends Activity {

    public static final String EXTRA_CRASH_TEXT = "crash_text";
    public static final String EXTRA_SUMMARY = "crash_summary";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        String crashText = getIntent() != null ? getIntent().getStringExtra(EXTRA_CRASH_TEXT) : null;
        if (crashText == null) {
            crashText = "(没有捕获到崩溃日志)";
        }
        String summary = getIntent() != null ? getIntent().getStringExtra(EXTRA_SUMMARY) : null;
        if (summary == null) {
            summary = firstLines(crashText);
        }

        int pad = dp(12);

        // 根：水平排列 —— 左日志 / 右摘要+按钮
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(0xFF2B2B2B);
        root.setPadding(pad, pad, pad, pad);

        // ===== 左：崩溃日志 =====
        HorizontalScrollView hScroll = new HorizontalScrollView(this);
        ScrollView vScroll = new ScrollView(this);
        TextView logView = new TextView(this);
        logView.setText(crashText);
        logView.setTextColor(0xFFE6E6E6);
        logView.setTextSize(10);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextIsSelectable(true);
        vScroll.addView(logView, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        hScroll.addView(vScroll, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        GradientDrawable logBg = rounded(0xFF1E1E1E, 10);
        hScroll.setBackground(logBg);
        hScroll.setPadding(pad, pad, pad, pad);
        root.addView(hScroll, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1.6f));

        // ===== 右：摘要 + 按钮 =====
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setPadding(pad, 0, 0, 0);

        TextView title = new TextView(this);
        title.setText("启动器 / 游戏出错了");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(16);
        right.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView hint = new TextView(this);
        hint.setText("下面是错误摘要与崩溃日志。\n可以把左侧日志发给作者反馈；\n也可以直接退出或返回启动器重试。");
        hint.setTextColor(0xFFB8B8B8);
        hint.setTextSize(12);
        hint.setPadding(0, dp(6), 0, dp(8));
        right.addView(hint, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView summaryScroll = new ScrollView(this);
        TextView summaryView = new TextView(this);
        summaryView.setText(summary);
        summaryView.setTextColor(0xFFFFCC80);
        summaryView.setTextSize(11);
        summaryView.setTypeface(Typeface.MONOSPACE);
        summaryView.setTextIsSelectable(true);
        summaryScroll.addView(summaryView, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        GradientDrawable sumBg = rounded(0xFF1E1E1E, 10);
        summaryScroll.setBackground(sumBg);
        summaryScroll.setPadding(pad, pad, pad, pad);
        right.addView(summaryScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 右下两个按钮：退出 / 返回启动器
        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.END);
        buttons.setPadding(0, dp(10), 0, 0);

        Button share = new Button(this);
        share.setText("分享给其他人");
        share.setBackground(rounded(0xFF4A6FA5, 12));
        share.setTextColor(Color.WHITE);
        final String shareText = crashText;
        share.setOnClickListener(v -> {
            // ★★★ 1.6.6：**改成分享文件，不再直接甩整段文本**。
            //
            //   为什么改：原来是把整份崩溃日志塞进 EXTRA_TEXT 发出去 ——
            //   崩溃日志动辄几十行，粘到 QQ 群里会刷屏一大片，
            //   既难看又打断别人说话（用户实测指出）。
            //
            //   现在：先写成一个 .txt 文件，然后用 EXTRA_STREAM 分享。
            //   发给别人时是一个「文件卡片」，点开才看到内容，不刷屏。
            //
            //   ★ 兼容性：部分应用（尤其老版本 IM）不认 EXTRA_STREAM，
            //   所以 **同时** 附上 EXTRA_TEXT 的一份短摘要（不是全文），
            //   保证那些应用仍能分享出可读内容。
            try {
                final java.io.File f = writeCrashLogFile(shareText);
                final Intent send = new Intent(Intent.ACTION_SEND);
                if (f != null) {
                    // ★ authority 必须与 FilePicker 模块里注册的那个一致：
                    //   FilePicker/res/values/strings.xml →
                    //   <string name="filebrowser_provider">com.qcl.launcher.filepicker.provider</string>
                    //   复用它而不是新建 provider —— 新建会跟 FilePicker 的
                    //   <provider> 撞 authority，manifest 合并直接失败（试过）。
                    //   好在它的 provider_paths.xml 里有
                    //   <cache-path path="."/>，已经覆盖整个 cache 目录，
                    //   我们的 crash-logs/ 正好在里面，不用改任何 xml。
                    final android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(
                            this,
                            "com.qcl.launcher.filepicker.provider",
                            f);
                    send.setType("text/plain");
                    send.putExtra(Intent.EXTRA_STREAM, uri);
                    send.putExtra(Intent.EXTRA_SUBJECT, "QCL 崩溃日志");
                    // 给不支持 STREAM 的应用留一份**简短**摘要，避免整段刷屏
                    send.putExtra(Intent.EXTRA_TEXT, shortSummary(shareText, f.getName()));
                    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } else {
                    // 落盘失败才退回纯文本（此时也截断，别刷屏）
                    send.setType("text/plain");
                    send.putExtra(Intent.EXTRA_SUBJECT, "QCL 崩溃日志");
                    send.putExtra(Intent.EXTRA_TEXT, shortSummary(shareText, null));
                }
                startActivity(Intent.createChooser(send, "分享崩溃日志"));
            } catch (Throwable t) {
                // 连 FileProvider 都不可用时，最后兜底：仍然做成文件走普通流
                try {
                    final java.io.File f = writeCrashLogFile(shareText);
                    final Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("text/plain");
                    if (f != null) {
                        send.putExtra(Intent.EXTRA_STREAM, android.net.Uri.fromFile(f));
                        send.putExtra(Intent.EXTRA_SUBJECT, "QCL 崩溃日志");
                        send.putExtra(Intent.EXTRA_TEXT, shortSummary(shareText, f.getName()));
                    } else {
                        send.putExtra(Intent.EXTRA_TEXT, shortSummary(shareText, null));
                    }
                    startActivity(Intent.createChooser(send, "分享崩溃日志"));
                } catch (Throwable ignored) {
                }
            }
        });
        buttons.addView(share, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button exit = new Button(this);
        exit.setText("退出");
        exit.setBackground(rounded(0xFF8C5E5E, 12));
        exit.setTextColor(Color.WHITE);
        exit.setOnClickListener(v -> {
            finishAffinity();
            android.os.Process.killProcess(android.os.Process.myPid());
            System.exit(0);
        });
        buttons.addView(exit, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button back = new Button(this);
        back.setText("返回启动器");
        back.setBackground(rounded(0xFF4E8A4E, 12));
        back.setTextColor(Color.WHITE);
        back.setOnClickListener(v -> {
            try {
                Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    startActivity(launch);
                }
            } catch (Throwable ignored) {
            }
            finishAffinity();
            android.os.Process.killProcess(android.os.Process.myPid());
        });
        LinearLayout.LayoutParams backParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        backParams.leftMargin = dp(8);
        buttons.addView(back, backParams);

        right.addView(buttons, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(right, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        setContentView(root);
    }

    private static String firstLines(String text) {
        String[] lines = text.split("\n");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length && i < 25; i++) {
            sb.append(lines[i]).append('\n');
        }
        return sb.toString();
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radiusDp));
        return drawable;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /**
     * ★ 1.6.6：把崩溃日志写成文件，返回文件对象（失败返回 null）。
     *
     * <p>写进 {@code getCacheDir()/crash-logs/} —— 与
     * {@code res/xml/qcl_file_paths.xml} 里声明的 {@code cache-path} 对应。
     *
     * <p>★ 文件名带时间戳：玩家连点几次不会互相覆盖，每次分享都是当次的内容。
     */
    private java.io.File writeCrashLogFile(String text) {
        java.io.FileOutputStream out = null;
        try {
            final java.io.File dir = new java.io.File(getCacheDir(), "crash-logs");
            if (!dir.isDirectory() && !dir.mkdirs()) {
                return null;
            }
            final String stamp = new java.text.SimpleDateFormat(
                    "yyyyMMdd-HHmmss", java.util.Locale.ROOT).format(new java.util.Date());
            final java.io.File f = new java.io.File(dir, "qcl-crash-" + stamp + ".txt");
            out = new java.io.FileOutputStream(f);
            // ★ 显式声明成 byte[]：三元表达式里 "" 是 String、getBytes 是 byte[]，
            //   混在一起会被推断成 Serializable & Comparable，write() 就找不到重载了。
            final byte[] bytes = (text == null ? "" : text).getBytes("UTF-8");
            out.write(bytes);
            out.flush();
            return f;
        } catch (Throwable t) {
            return null;
        } finally {
            if (out != null) {
                try { out.close(); } catch (Throwable ignored) {}
            }
        }
    }

    /**
     * ★ 1.6.6：给「不认 EXTRA_STREAM 的应用」准备的一段**极短**摘要。
     *
     * <p>崩溃日志动辄几十行，直接塞进 EXTRA_TEXT 发到群里就是刷屏。
     * 所以这里只取头部几行（异常类型 + 首个 at 帧），
     * 完整内容让玩家发那个 .txt 文件。
     *
     * @param full     完整日志
     * @param fileName 已写出的文件名（null 表示没写成）
     */
    private String shortSummary(String full, String fileName) {
        final StringBuilder sb = new StringBuilder();
        sb.append("QCL 崩溃日志");
        if (fileName != null) {
            sb.append("（完整内容见附件 ").append(fileName).append("）");
        }
        sb.append("\n");
        if (full != null && !full.isEmpty()) {
            // 只取前 8 行，且总长压到 500 字以内
            final String[] lines = full.split("\n");
            final int n = Math.min(lines.length, 8);
            for (int i = 0; i < n; i++) {
                sb.append(lines[i]).append("\n");
            }
            if (lines.length > n) {
                sb.append("…（还有 ").append(lines.length - n).append(" 行，请查看附件）");
            }
        }
        String result = sb.toString();
        if (result.length() > 500) {
            result = result.substring(0, 500) + "\n…（已截断）";
        }
        return result;
    }
}
