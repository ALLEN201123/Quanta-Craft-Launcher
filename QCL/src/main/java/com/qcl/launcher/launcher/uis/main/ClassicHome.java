package com.qcl.launcher.launcher.uis.main;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import com.qcl.launcher.R;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Optional tools for classic home. No right rail or download interception. */
public final class ClassicHome {
    private final Activity activity;
    private Dialog tray;
    private int generation;

    public ClassicHome(Activity activity) {
        this.activity = activity;
    }

    public void bind() {
        View news = activity.findViewById(R.id.classic_news_button);
        View tasks = activity.findViewById(R.id.classic_tasks_button);
        if (news != null) news.setOnClickListener(v -> showNews());
        if (tasks != null) tasks.setOnClickListener(v -> showTasks());
        for (int id : new int[]{R.id.start_ui_account, R.id.start_ui_game_manager,
                R.id.start_ui_version_list, R.id.start_ui_download, R.id.start_ui_lab,
                R.id.start_ui_multi_player, R.id.start_ui_jar_launch, R.id.start_ui_last_log, R.id.start_ui_setting}) {
            View entry = activity.findViewById(id);
            if (entry != null) entry.setTooltipText(entry.getContentDescription());
        }
    }

    public void dismiss() {
        generation++;
        if (tray != null) {
            Dialog previous = tray;
            tray = null;
            previous.dismiss();
        }
    }

    public void showTasks() {
        dismiss();
        if (!alive()) return;
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        FrameLayout body = new FrameLayout(dialog.getContext());
        DownloadSlidePanel panel = new DownloadSlidePanel(dialog.getContext(), body);
        body.addView(panel.getView(), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout content = (LinearLayout) panel.getView();
        ListView list = content.findViewById(R.id.download_panel_list);
        TextView empty = new TextView(dialog.getContext());
        empty.setGravity(Gravity.CENTER);
        empty.setTextColor(activity.getColor(R.color.qcl_detail));
        empty.setText(R.string.qcl_tasks_empty);
        empty.setTextSize(14);
        content.addView(empty, new LinearLayout.LayoutParams(-1, 0, 1));
        list.setEmptyView(empty);
        panel.setOnCloseListener(dialog::dismiss);
        dialog.setContentView(body);
        dialog.setOnDismissListener(d -> {
            panel.detach();
            panel.setOnCloseListener(null);
            if (tray == dialog) tray = null;
        });
        tray = dialog;
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            int width = activity.getWindow().getDecorView().getWidth();
            int height = activity.getWindow().getDecorView().getHeight();
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(Math.min(dp(430), Math.max(dp(220), width - dp(40))),
                    Math.min(dp(360), Math.max(dp(156), height - dp(36))));
        }
        panel.attach();
        panel.setVisible(true);
    }

    public void showNews() {
        dismiss();
        final int request = generation;
        new Thread(() -> {
            ArrayList<Announcement> news = new ArrayList<>();
            try (InputStream in = activity.getAssets().open(Announcement.ASSET_NAME);
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int n;
                while ((n = in.read(buffer)) != -1 && out.size() < 2_000_000) out.write(buffer, 0, n);
                news = Announcement.parseList(new String(out.toByteArray(), StandardCharsets.UTF_8));
            } catch (Exception ignored) {}
            int version = 0;
            try {
                version = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionCode;
            } catch (Exception ignored) {}
            final int code = version;
            final List<Announcement> rows = news;
            activity.runOnUiThread(() -> {
                if (request != generation || !alive()) return;
                List<Announcement> visible = new ArrayList<>();
                if (rows != null) for (Announcement a : rows) {
                    if (a != null && a.shouldDisplay(activity, code)) visible.add(a);
                }
                showNewsPage(visible, 0);
            });
        }, "QCL-classic-news").start();
    }

    void showNewsPage(List<Announcement> rows, int index) {
        if (!alive()) return;
        AlertDialog.Builder b = new AlertDialog.Builder(activity);
        if (rows.isEmpty()) {
            b.setTitle(R.string.qcl_announcement).setMessage(R.string.qcl_news_empty);
        } else {
            Announcement item = rows.get(index);
            b.setTitle(item.getDisplayTitle(activity));
            b.setMessage(item.getDate() + "  (" + (index + 1) + "/" + rows.size() + ")\n\n"
                    + item.getDisplayContent(activity));
            if (index < rows.size() - 1) b.setPositiveButton(R.string.qcl_next, (dialog, which) -> showNewsPage(rows, index + 1));
            if (index > 0) b.setNeutralButton(R.string.qcl_prev, (dialog, which) -> showNewsPage(rows, index - 1));
        }
        b.setNegativeButton(android.R.string.cancel, (dialog, which) -> {});
        AlertDialog dialog = b.create();
        tray = dialog;
        dialog.setOnDismissListener(d -> { if (tray == dialog) tray = null; });
        dialog.show();
    }

    private boolean alive() { return !activity.isDestroyed() && !activity.isFinishing(); }
    private int dp(int n) { return Math.round(n * activity.getResources().getDisplayMetrics().density); }
}
