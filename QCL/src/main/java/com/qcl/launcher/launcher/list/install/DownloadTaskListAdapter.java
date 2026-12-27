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
    private final java.util.Set<Long> owned = new java.util.HashSet<>();
    private Runnable cancelGroup;
    private boolean closed;

    public void setCancelGroup(Runnable owner) {
        cancelGroup = owner;
    }

    public void endGroup(boolean success) {
        closed = true;
        cancelGroup = null;
        DownloadCenter center = DownloadCenter.get();
        for (long id : owned) {
            if (success) center.complete(id); else center.finish(id);
        }
        owned.clear();
        centerIds.clear();
    }

    private int indexFor(DownloadTaskListBean incoming) {
        int exact = list.indexOf(incoming);
        if (exact >= 0) return exact;
        int candidate = -1;
        for (int i=0; i<list.size(); ++i) {
            DownloadTaskListBean row = list.get(i);
            if (!row.matches(incoming)) continue;
            if (candidate >= 0) return -1; // Ambiguous: don't overwrite another file.
            candidate = i;
        }
        return candidate;
    }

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
        if (checkMod || (!context.getString(R.string.dialog_install_assets_check).equals(downloadTaskListBean.name) && !context.getString(R.string.dialog_install_game_install_forge_build).equals(downloadTaskListBean.name) && (downloadTaskListBean.path == null || downloadTaskListBean.path.equals("")) && (downloadTaskListBean.url == null || downloadTaskListBean.url.equals("")) && (downloadTaskListBean.sha1 == null || downloadTaskListBean.sha1.equals("")))) {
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
        if (closed || bean == null || centerIds.containsKey(bean)) return;
        list.add(bean);
        long id = DownloadCenter.get().begin(bean.name == null ? "" : bean.name, cancelGroup);
        owned.add(id);
        centerIds.put(bean, id);
        notifyItemInserted(list.size() - 1);
    }

    public void onProgress(DownloadTaskListBean bean) {
        if (closed || bean == null) return;
        int i = indexFor(bean);
        if (i < 0) return;
        // Keep the original key. Workers may report a fresh bean for the same target.
        DownloadTaskListBean original = list.get(i);
        original.progress = Math.max(0, Math.min(100, bean.progress));
        Long id = centerIds.get(original);
        if (id != null) DownloadCenter.get().progress(id, original.progress, null);
        notifyItemChanged(i);
    }

    public void onComplete(DownloadTaskListBean bean) {
        if (closed || bean == null) return;
        int i = indexFor(bean);
        if (i < 0) return;
        Long id = centerIds.remove(list.remove(i));
        if (id != null) DownloadCenter.get().complete(id);
        notifyItemRemoved(i);
    }

    public void clearFromCenter() { endGroup(false); }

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
