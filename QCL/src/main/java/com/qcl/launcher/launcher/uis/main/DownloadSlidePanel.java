package com.qcl.launcher.launcher.uis.main;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.qcl.launcher.R;
import com.qcl.launcher.launcher.download.DownloadCenter;

import java.util.ArrayList;
import java.util.List;

/**
 * ★ 1.7.3：右侧栏下载面板（照 FCL 的 DownloadSlidePanel / DownloadListAdapter）。
 *
 * <p>它被 inflate 在 {@code ui_main_new_right.xml} 里，和账号/版本/启动按钮**同宽同高、互相覆盖**：
 * 有下载任务时显示它并隐藏 {@code new_right_panel}（账号栏）；全部结束后收起它、恢复账号栏。
 * 用户点右上角 ✕ 收起（任务还在下也照样收）；回到主界面时如果没任务也会自动恢复账号栏。
 */
public final class DownloadSlidePanel {

    private final Context context;
    private final View root;
    private final TextView speedText;
    private final ListView listView;
    private final Adapter adapter;
    private final DownloadCenter.Listener listener;
    private boolean visible = false;

    public interface OnCloseListener {
        void onClose();
    }

    private OnCloseListener closeListener;

    public DownloadSlidePanel(Context context, ViewGroup parent) {
        this.context = context;
        this.root = LayoutInflater.from(context).inflate(R.layout.ui_download_panel, parent, false);
        this.speedText = root.findViewById(R.id.download_panel_speed);
        this.listView = root.findViewById(R.id.download_panel_list);
        this.adapter = new Adapter();
        this.listView.setAdapter(adapter);
        ImageButton close = root.findViewById(R.id.download_panel_close);
        if (close != null) {
            close.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (closeListener != null) closeListener.onClose();
                }
            });
        }
        this.root.setVisibility(View.GONE);
        this.listener = new DownloadCenter.Listener() {
            @Override
            public void onDownloadTasksChanged(List<DownloadCenter.Task> tasks) {
                refresh(tasks);
            }
        };
    }

    public View getView() {
        return root;
    }

    public void setOnCloseListener(OnCloseListener l) {
        this.closeListener = l;
    }

    public boolean isVisible() {
        return visible;
    }

    /** 开始监听全局下载中心。 */
    public void attach() {
        DownloadCenter.get().addListener(listener);
        refresh(DownloadCenter.get().snapshot());
    }

    public void detach() {
        DownloadCenter.get().removeListener(listener);
    }

    /** 由外部（MainActivity）控制显示/隐藏。 */
    public void setVisible(boolean show) {
        if (visible == show) return;
        visible = show;
        root.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) refresh(DownloadCenter.get().snapshot());
    }

    private void refresh(List<DownloadCenter.Task> tasks) {
        adapter.setTasks(tasks);
        // 有任务就显示，没任务就收起（若用户手动收起过，关闭状态由 MainActivity 维护）
    }

    private final class Adapter extends BaseAdapter {
        private final List<DownloadCenter.Task> tasks = new ArrayList<>();

        void setTasks(List<DownloadCenter.Task> list) {
            tasks.clear();
            if (list != null) tasks.addAll(list);
            notifyDataSetChanged();
        }

        @Override public int getCount() { return tasks.size(); }
        @Override public Object getItem(int i) { return tasks.get(i); }
        @Override public long getItemId(int i) { return tasks.get(i).id; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView;
            if (v == null) {
                v = LayoutInflater.from(context).inflate(R.layout.item_download_panel_task, parent, false);
            }
            final DownloadCenter.Task t = tasks.get(position);
            TextView title = v.findViewById(R.id.item_dl_title);
            ProgressBar pb = v.findViewById(R.id.item_dl_progress);
            TextView pct = v.findViewById(R.id.item_dl_percent);
            ImageButton cancel = v.findViewById(R.id.item_dl_cancel);
            title.setText(t.title == null ? "" : t.title);
            pb.setProgress(t.progress);
            if (t.done) {
                pct.setText(context.getString(R.string.dialog_positive));
            } else {
                pct.setText(t.progress + "%");
            }
            cancel.setVisibility(t.done ? View.GONE : View.VISIBLE);
            cancel.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v2) {
                    // ★ 1.7.3：取消 = 触发全局取消钩子（等价于原对话框的「取消」按钮），
                    //   同时把该任务从中心移除。
                    DownloadCenter.get().cancelCurrent();
                    DownloadCenter.get().finish(t.id);
                }
            });
            return v;
        }
    }
}
