package com.qcl.launcher.launcher.download;

import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

/**
 * ★ 1.7.3：全局下载管理器（照 FCL 的 DownloadManager 语义）。
 *
 * <p>FCL 的下载不是弹一个模态对话框，而是**右侧栏里的一个下载面板**：
 * 有新任务时自动撑开，显示「标题 / 进度条 / 百分比 / 取消」，全部任务结束后收起。
 * QCL 原来的做法是 {@code GameInstallDialog} / {@code DownloadDialog} 这些**模态对话框**，
 * 弹出来挡住屏幕、取消按钮还容易被挤出屏幕外（1.5.x 的两次修补都是往同一个方向打补丁）。
 *
 * <p>这个类是纯状态中心：谁在下载，就把任务进度喂进来；UI（下载面板）监听它的回调刷新。
 * 所有回调都在主线程。
 */
public final class DownloadCenter {

    /** 一条进行中的任务。 */
    public static final class Task {
        public final long id;
        public String title;
        public int progress;      // 0..100
        public String message;    // 可选副标题（例如「下载中…」）
        public boolean cancellable;
        public boolean done;      // 已到 100%（还没被移除）

        Task(long id, String title) {
            this.id = id;
            this.title = title;
            this.progress = 0;
        }
    }

    /** 监听器：任务列表或进度变化。 */
    public interface Listener {
        void onDownloadTasksChanged(List<Task> tasks);
    }

    private static final DownloadCenter INSTANCE = new DownloadCenter();

    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Task> tasks = new ArrayList<>();
    private final List<Listener> listeners = new ArrayList<>();
    private long seq = 0;
    /** ★ 1.7.3：全局取消钩子——右侧面板 ✕ 时调用（等价于原对话框的取消按钮）。 */
    // Hold a cancel callback only for live tasks, never in UI snapshots.
    private final java.util.Map<Long, Runnable> actions = new java.util.HashMap<>();
    private boolean pending;

    public void cancel(long id) {
        Runnable selected;
        synchronized (this) {
            selected = actions.get(id);
            if (selected == null) return;
            actions.values().removeAll(java.util.Collections.singleton(selected));
        }
        selected.run();
    }

    private synchronized void schedule() {
        if (pending) return;
        pending = true;
        main.post(this::notifyChanged);
    }

    public synchronized void pruneFinished() {
        if (tasks.removeIf(t -> t.done)) schedule();
    }

    private DownloadCenter() {
    }

    public static DownloadCenter get() {
        return INSTANCE;
    }

    public synchronized void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) {
            listeners.add(l);
        }
    }

    public synchronized void removeListener(Listener l) {
        listeners.remove(l);
    }

    /** 是否还有未完成（未 done）的任务。 */
    public synchronized boolean hasActive() {
        for (Task t : tasks) {
            if (!t.done) return true;
        }
        return false;
    }

    public synchronized boolean isEmpty() {
        return tasks.isEmpty();
    }

    /** 新建一条任务并返回 id。 */
    public long begin(String title) { return begin(title, null); }

    public long begin(String title, Runnable owner) {
        final Task t;
        long id;
        synchronized (this) {
            id = ++seq;
            t = new Task(id, title);
            tasks.add(t);
            if (owner != null) actions.put(id, owner);
        }
        schedule();
        return id;
    }

    /** 更新进度（0..100）与可选消息。 */
    public void progress(final long id, final int pct, final String msg) {
        synchronized (this) {
            Task t = find(id);
            if (t == null || t.done) return;
            int p = pct < 0 ? 0 : (pct > 100 ? 100 : pct);
            t.progress = p;
            t.message = msg;
        }
        schedule();
    }

    /** 标记为已完成（进度 100）；条目保留在面板里，等用户叉掉 / 或由调用方 finish(id) 移除。 */
    public void complete(final long id) {
        synchronized (this) {
            Task t = find(id);
            if (t == null || t.done) return;
            t.progress = 100;
            t.done = true;
            actions.remove(t.id);
        }
        schedule();
    }

    /** 移除一条任务（取消或完成都走这里）。 */
    public void finish(final long id) {
        boolean removed;
        synchronized (this) {
            Task t = find(id);
            actions.remove(id);
            removed = (t != null) && tasks.remove(t);
        }
        if (removed) {
            schedule();
        }
    }

    /**
     * ★ 1.7.3：把任务标成「已结束/待关闭」而不是直接删掉 —— 供真实下载完成时使用。
     * 面板会保留这条并显示「完成」，直到玩家点 ✕ 关闭（FCL 的语义）。
     */
    public void completeAll(final String msg) {
        synchronized (this) {
            for (Task t : tasks) {
                t.progress = 100;
                t.done = true;
            actions.remove(t.id);
                t.message = msg;
            }
        }
        schedule();
    }

    /** 当前还有多少条「已完成但玩家还没关掉」的任务。 */
    public synchronized int finishedCount() {
        int n = 0;
        for (Task t : tasks) {
            if (t.done) n++;
        }
        return n;
    }

    /** 移除全部任务。 */
    public void clearAll() {
        synchronized (this) {
            tasks.clear();
            actions.clear();
        }
        schedule();
    }

    /** 当前任务快照。 */
    public synchronized List<Task> snapshot() {
        List<Task> result = new ArrayList<>(tasks.size());
        for (Task task : tasks) {
            Task copy = new Task(task.id, task.title);
            copy.progress = task.progress;
            copy.done = task.done;
            copy.message = task.message;
            copy.cancellable = actions.containsKey(task.id);
            result.add(copy);
        }
        return result;
    }

    private Task find(long id) {
        for (Task t : tasks) {
            if (t.id == id) return t;
        }
        return null;
    }

    private void notifyChanged() {
        List<Listener> ls;
        List<Task> copy;
        synchronized (this) {
            ls = new ArrayList<>(listeners);
            pending = false;
            copy = snapshot();
        }
        for (Listener l : ls) {
            try {
                l.onDownloadTasksChanged(copy);
            } catch (Throwable ignored) {
            }
        }
    }
}
