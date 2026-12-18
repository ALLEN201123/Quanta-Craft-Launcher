package com.qcl.launcher.launcher.list.install;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.qcl.launcher.R;
import com.qcl.launcher.launcher.download.DownloadCenter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

@SuppressWarnings("ALL")
public class DownloadTaskListAdapter extends RecyclerView.Adapter<DownloadTaskListAdapter.ViewHolder> {

    private final Context context;
    private final ArrayList<DownloadTaskListBean> list;

    private boolean checkMod = false;

    /** ★ 1.7.3：每个 bean 在全局 DownloadCenter 里的任务 id（右侧下载面板显示用）。 */
    private final Map<DownloadTaskListBean, Long> centerIds = new HashMap<>();

    public DownloadTaskListAdapter(Context context) {
        this.context = context;
        this.list = new ArrayList<>();
    }

    public void setCheckMod(boolean checkMod) {
        this.checkMod = checkMod;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_download_task,parent,false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        DownloadTaskListBean downloadTaskListBean = list.get(position);
        holder.progressBar.setProgress(downloadTaskListBean.progress);
        holder.fileName.setText(downloadTaskListBean.name);
        if (checkMod || (!downloadTaskListBean.name.equals(context.getString(R.string.dialog_install_assets_check)) && !downloadTaskListBean.name.equals(context.getString(R.string.dialog_install_game_install_forge_build)) && (downloadTaskListBean.path == null || downloadTaskListBean.path.equals("")) && (downloadTaskListBean.url == null || downloadTaskListBean.url.equals("")) && (downloadTaskListBean.sha1 == null || downloadTaskListBean.sha1.equals("")))) {
            holder.progressBar.setIndeterminate(true);
        }
        else {
            holder.progressBar.setIndeterminate(false);
        }
    }

    @Override
    public int getItemCount() {
        return list.size();
    }

    public DownloadTaskListBean getItem(int i) {
        return list.get(i);
    }

    public void addDownloadTask(DownloadTaskListBean bean) {
        list.add(bean);
        this.notifyItemInserted(list.size() - 1);
        // ★ 1.7.3：镜像到全局下载中心（右侧下载面板显示）
        try {
            long cid = DownloadCenter.get().begin(bean.name == null ? "" : bean.name);
            centerIds.put(bean, cid);
        } catch (Throwable ignored) {
        }
    }

    public void onProgress(DownloadTaskListBean bean) {
        for(int i = 0; i < list.size(); ++i) {
            if ((list.get(i).url.equals(bean.url) && !bean.url.equals("")) || (list.get(i).name.equals(bean.name) && bean.url.equals(""))) {
                list.set(i, bean);
                this.notifyItemChanged(i);
                try {
                    Long cid = centerIds.get(list.get(i));
                    if (cid != null) {
                        DownloadCenter.get().progress(cid, list.get(i).progress, null);
                    }
                } catch (Throwable ignored) {
                }
            }
        }
    }

    public void onComplete(DownloadTaskListBean bean) {
        for(int i = 0; i < list.size(); ++i) {
            if ((list.get(i).url.equals(bean.url) && !bean.url.equals("")) || (list.get(i).name.equals(bean.name) && bean.url.equals(""))) {
                try {
                    Long cid = centerIds.remove(list.get(i));
                    if (cid != null) {
                        DownloadCenter.get().complete(cid);
                    }
                } catch (Throwable ignored) {
                }
                list.remove(i);
                this.notifyItemRemoved(i);
            }
        }
    }

    /** ★ 1.7.3：下载对话框被关掉/取消时，把还挂在下载中心里的任务清掉。 */
    public void clearFromCenter() {
        try {
            for (Long cid : centerIds.values()) {
                DownloadCenter.get().finish(cid);
            }
            centerIds.clear();
            for (DownloadTaskListBean b : list) {
                Long cid = centerIds.get(b);
                if (cid != null) DownloadCenter.get().finish(cid);
            }
        } catch (Throwable ignored) {
        }
        try {
            // 兜底：把中心里已完成的条目也收掉
            DownloadCenter.get().clearAll();
        } catch (Throwable ignored) {
        }
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {

        private final TextView fileName;
        private final ProgressBar progressBar;

        public ViewHolder(View parent) {
            super(parent);
            this.progressBar = parent.findViewById(R.id.download_task_progress);
            this.fileName = parent.findViewById(R.id.download_task_name);
        }
    }
}
