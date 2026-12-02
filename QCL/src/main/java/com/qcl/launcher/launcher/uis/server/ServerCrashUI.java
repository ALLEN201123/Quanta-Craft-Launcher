package com.qcl.launcher.launcher.uis.server;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.qcl.launcher.R;
import com.qcl.launcher.launcher.MainActivity;
import com.qcl.launcher.launcher.server.ServerConfig;
import com.qcl.launcher.launcher.uis.tools.BaseUI;
import com.qcl.launcher.utils.animation.CustomAnimationUtils;

import java.io.File;
import java.io.FileOutputStream;

/**
 * ★ 1.6.6：【服务端崩溃日志查看页】。
 *
 * <h2>为什么需要它</h2>
 * 服务端异常退出（不是玩家点「停止」）时，玩家手上什么都没有 ——
 * 之前日志只写在那个 1.5 秒后就 {@code finish()} 的 Activity 里，
 * 事后完全查不到，报 bug 只能干说「启动完就停了」。
 *
 * <p>现在：
 * <ol>
 *   <li>卡片上出现红色「已崩溃」+ 「查看崩溃日志 ›」按钮</li>
 *   <li>点进来能看到<b>崩溃原因摘要</b>（从日志里挑出 Exception / Error 那几行）</li>
 *   <li>底部三个按钮：<b>复制全文</b> / <b>分享文件</b> / <b>返回</b></li>
 * </ol>
 *
 * <h2>日志从哪来</h2>
 * 按优先级读三个文件（谁存在读谁，取信息量最大的）：
 * <pre>
 *   ① &lt;serverDir&gt;/logs/latest.log      服务端自己的日志（最全，有完整堆栈）
 *   ② &lt;serverDir&gt;/qcl-launch.log       我们启动时打的（javaHome / 命令 / 退出码）
 *   ③ &lt;serverDir&gt;/crash-reports/*.txt  某些核心会单独写崩溃报告
 * </pre>
 *
 * <h2>★ 为什么同时给「复制」和「分享文件」</h2>
 * 短日志复制粘贴最快；长日志（几百行堆栈）复制到 QQ 会刷屏，
 * 所以第二个按钮把它写成 .txt 文件分享出去 —— 和主崩溃页的处理保持一致。
 */
public class ServerCrashUI extends BaseUI implements View.OnClickListener {

    private LinearLayout root;
    private TextView reasonView;
    private TextView logView;
    private Button copyButton;
    private Button shareButton;
    private Button backButton;

    /** 当前查看的服务端；null 表示还没绑定。 */
    private File serverDir;

    /** 已加载的完整日志文本（按钮直接用，不再重复读盘）。 */
    private String loadedLog = "";

    public ServerCrashUI(Context context, MainActivity mainActivity) {
        super(context, mainActivity);
    }

    /** 由 {@code ServerUI} 在跳转前调用。 */
    public void bind(File dir) {
        this.serverDir = dir;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        this.root = this.activity.findViewById(R.id.ui_server_crash);
        if (this.root == null) {
            return;
        }
        this.reasonView = this.activity.findViewById(R.id.server_crash_reason);
        this.logView = this.activity.findViewById(R.id.server_crash_log);
        this.copyButton = this.activity.findViewById(R.id.server_crash_copy);
        this.shareButton = this.activity.findViewById(R.id.server_crash_share);
        this.backButton = this.activity.findViewById(R.id.server_crash_back);

        if (this.logView != null) {
            this.logView.setMovementMethod(new android.text.method.ScrollingMovementMethod());
        }
        if (this.copyButton != null) {
            this.copyButton.setOnClickListener(this);
        }
        if (this.shareButton != null) {
            this.shareButton.setOnClickListener(this);
        }
        if (this.backButton != null) {
            this.backButton.setOnClickListener(this);
        }
    }

    /**
     * ★ 必须重写 onStart / onStop，理由见 {@code ServerUI.onStart}：
     * {@code BaseUI} 的这两个方法是空实现，{@code UIManager.switchMainUI}
     * 只靠它们做显示/隐藏。
     */
    @Override
    public void onStart() {
        super.onStart();
        if (this.root != null) {
            CustomAnimationUtils.showViewFromLeft(this.root, this.activity, this.context, false);
            this.root.setVisibility(View.VISIBLE);
        }
        loadLog();
    }

    @Override
    public void onStop() {
        super.onStop();
        if (this.root != null) {
            CustomAnimationUtils.hideViewToLeft(this.root, this.activity, this.context, true);
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        this.root = null;
        this.reasonView = null;
        this.logView = null;
        this.copyButton = null;
        this.shareButton = null;
        this.backButton = null;
    }

    /**
     * 读日志并渲染。
     *
     * <p>★ 在后台线程读（日志可能几 MB），读完回主线程设文本。
     */
    private void loadLog() {
        final File dir = this.serverDir;
        if (dir == null) {
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String text = collectLog(dir);
                final String summary = summarize(text);
                final MainActivity act = ServerCrashUI.this.activity;
                if (act != null) {
                    act.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            ServerCrashUI.this.loadedLog = text;
                            if (ServerCrashUI.this.logView != null) {
                                ServerCrashUI.this.logView.setText(text);
                                // 崩在末尾，默认滚到底更有用
                                final android.text.Layout l =
                                        ServerCrashUI.this.logView.getLayout();
                                if (l != null) {
                                    ServerCrashUI.this.logView.scrollTo(0,
                                            Math.max(0, l.getLineTop(
                                                    ServerCrashUI.this.logView.getLineCount())
                                                    - ServerCrashUI.this.logView.getHeight()));
                                }
                            }
                            if (ServerCrashUI.this.reasonView != null) {
                                ServerCrashUI.this.reasonView.setText(summary);
                            }
                        }
                    });
                }
            }
        }, "qcl-crash-read").start();
    }

    /**
     * 按优先级拼出日志全文。
     *
     * <p>★ 三个来源都读、按「谁有内容用谁」的顺序拼接（而不是只取第一个存在的）：
     * {@code qcl-launch.log} 里有 javaHome / 命令 / 退出码这些<b>启动侧</b>信息，
     * 而 {@code logs/latest.log} 里是<b>服务端侧</b>的报错 —— 两边都要看才能定位。
     */
    private String collectLog(File dir) {
        final StringBuilder sb = new StringBuilder();

        sb.append("==== QCL 服务端崩溃报告 ====\n");
        try {
            final ServerConfig cfg = ServerConfig.load(dir);
            if (cfg != null) {
                sb.append("名称: ").append(cfg.displayName).append("\n");
                sb.append("核心: ").append(cfg.coreId).append("\n");
                sb.append("版本: ").append(cfg.mcVersion).append("\n");
                sb.append("端口: ").append(cfg.port).append("\n");
                sb.append("堆内存: ").append(cfg.maxMemoryMb).append(" MB\n");
            }
        } catch (Throwable ignored) {
        }
        sb.append("目录: ").append(dir.getAbsolutePath()).append("\n");
        sb.append("时间: ").append(new java.util.Date().toString()).append("\n\n");

        // ① 启动侧日志（我们自己的）
        appendFile(sb, new File(dir, "qcl-launch.log"), "==== QCL 启动日志 (qcl-launch.log) ====");

        // ② 服务端自己的日志
        appendFile(sb, new File(dir, "logs/latest.log"), "==== 服务端日志 (logs/latest.log) ====");

        // ③ 核心自己写的崩溃报告（Paper/Purpur 等会生成）
        final File crashDir = new File(dir, "crash-reports");
        final File[] reports = crashDir.listFiles();
        if (reports != null && reports.length > 0) {
            // 取最新的那一份
            File newest = null;
            for (File f : reports) {
                if (f != null && f.isFile()) {
                    if (newest == null || f.lastModified() > newest.lastModified()) {
                        newest = f;
                    }
                }
            }
            if (newest != null) {
                appendFile(sb, newest, "==== 崩溃报告 (crash-reports/" + newest.getName() + ") ====");
            }
        }

        final String out = sb.toString();
        // 日志太大时截断尾部（保留最近的，崩溃信息通常在后半段）
        final int limit = 512 * 1024;
        if (out.length() > limit) {
            return "（日志超过 512 KB，只显示最后部分）\n\n"
                    + out.substring(out.length() - limit);
        }
        return out;
    }

    /** 把一个文件追加进 StringBuilder；不存在就写一行说明（比空白好排查）。 */
    private void appendFile(StringBuilder sb, File f, String header) {
        sb.append(header).append("\n");
        if (f == null || !f.isFile()) {
            sb.append("（文件不存在）\n\n");
            return;
        }
        try {
            final byte[] buf = new byte[(int) Math.min(f.length(), 2L * 1024 * 1024)];
            final java.io.FileInputStream in = new java.io.FileInputStream(f);
            try {
                final int n = in.read(buf);
                sb.append(n > 0 ? new String(buf, 0, n, "UTF-8") : "（空文件）");
            } finally {
                in.close();
            }
        } catch (Throwable t) {
            sb.append("（读取失败：").append(t).append("）");
        }
        sb.append("\n\n");
    }

    /**
     * 从日志里挑出「崩溃原因」摘要。
     *
     * <p>规则：只认带 {@code Exception} / {@code Error} / {@code Caused by} 的行，
     * 以及退出码那行。取<b>最后</b>几条 —— 崩在哪通常写在最后。
     * 找不到就返回「未在日志中找到异常信息」，别让玩家以为是空白 bug。
     */
    static String summarize(String log) {
        if (log == null || log.isEmpty()) {
            return "（没有日志内容）";
        }
        final String[] lines = log.split("\n");
        final StringBuilder sb = new StringBuilder();
        int taken = 0;
        // 倒着扫，最多取 5 条
        for (int i = lines.length - 1; i >= 0 && taken < 5; i--) {
            final String line = lines[i];
            if (line == null || line.isEmpty()) {
                continue;
            }
            if (line.contains("Exception") || line.contains("Error")
                    || line.contains("Caused by") || line.contains("退出码")) {
                sb.insert(0, line.trim() + "\n");
                taken++;
            }
        }
        if (sb.length() == 0) {
            return "未在日志里找到异常信息（可能是被强制结束或内存不足）";
        }
        return sb.toString().trim();
    }

    @Override
    public void onClick(View v) {
        final int id = v.getId();
        if (id == R.id.server_crash_copy) {
            copyAll();
            return;
        }
        if (id == R.id.server_crash_share) {
            shareFile();
            return;
        }
        if (id == R.id.server_crash_back) {
            goBack();
            return;
        }
    }

    /** 复制全文到剪贴板。 */
    private void copyAll() {
        try {
            final ClipboardManager cm = (ClipboardManager)
                    this.context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) {
                return;
            }
            cm.setPrimaryClip(ClipData.newPlainText("QCL 服务端崩溃日志", this.loadedLog));
            toast("已复制完整日志到剪贴板");
        } catch (Throwable t) {
            toast("复制失败：" + t);
        }
    }

    /**
     * 把日志写成 .txt 分享出去。
     *
     * <p>★ 用文件而不是 {@code EXTRA_TEXT}：崩溃日志几百行，直接贴到群里会刷屏。
     * authority 复用 FilePicker 模块的 provider（见 crash-logs 那套的注释）。
     */
    private void shareFile() {
        try {
            final File dir = new File(this.context.getCacheDir(), "crash-logs");
            if (!dir.isDirectory() && !dir.mkdirs()) {
                toast("写临时文件失败");
                return;
            }
            final String stamp = new java.text.SimpleDateFormat(
                    "yyyyMMdd-HHmmss", java.util.Locale.ROOT).format(new java.util.Date());
            final File f = new File(dir, "qcl-server-crash-" + stamp + ".txt");
            final FileOutputStream out = new FileOutputStream(f);
            try {
                out.write(this.loadedLog.getBytes("UTF-8"));
                out.flush();
            } finally {
                out.close();
            }

            final android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(
                    this.context,
                    "com.qcl.launcher.filepicker.provider",
                    f);
            final Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.putExtra(Intent.EXTRA_SUBJECT, "QCL 服务端崩溃日志");
            // 摘一段短摘要给不认 STREAM 的应用
            final String brief = summarize(this.loadedLog);
            send.putExtra(Intent.EXTRA_TEXT,
                    "QCL 服务端崩溃日志（完整内容见附件 " + f.getName() + "）\n" + brief);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            this.activity.startActivity(Intent.createChooser(send, "分享崩溃日志"));
        } catch (Throwable t) {
            toast("分享失败：" + t);
        }
    }

    private void goBack() {
        try {
            if (this.activity.uiManager != null && this.activity.uiManager.serverUI != null) {
                this.activity.uiManager.switchMainUI(this.activity.uiManager.serverUI);
                return;
            }
        } catch (Throwable ignored) {
        }
        this.activity.onBackPressed();
    }

    private void toast(final String text) {
        android.widget.Toast.makeText(this.context, text, android.widget.Toast.LENGTH_SHORT).show();
    }
}
