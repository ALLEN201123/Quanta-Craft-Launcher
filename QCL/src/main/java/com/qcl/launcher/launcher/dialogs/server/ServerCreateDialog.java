package com.qcl.launcher.launcher.dialogs.server;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import com.qcl.launcher.R;
import com.qcl.launcher.launcher.MainActivity;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * ★ 1.6.6：【创建服务端对话框】—— 选核心、选版本、起名字。
 *
 * <p>流程：
 * <ol>
 *   <li>玩家点首页「创建服务器」卡片 → 弹出本对话框</li>
 *   <li>先选<b>核心</b>（Paper / Fabric / Forge …）；核心决定了版本列表从哪个 API 拉</li>
 *   <li>选完核心后<b>异步拉版本列表</b>，拉取期间版本 Spinner 不可点</li>
 *   <li>点「创建」→ 回调把 (名字, 核心 id, 版本) 交出去，由调用方负责下载与落盘</li>
 * </ol>
 *
 * <p><b>为什么核心要先选</b>：不同核心的版本来源完全不同 ——
 * Paper 只有正式版、Fabric 有快照、Forge 的版本号体系是 {@code 1.20.1-47.2.0}。
 * 反过来的顺序（先选版本再选核心）会导致选了 1.7.10 却要显示只有新版的核心。
 *
 * <p><b>为什么版本列表要异步</b>：拉列表是网络请求，在主线程做会 ANR。
 * 这里只负责发请求 + 回主线程更新 Spinner，实际的 HTTP 在
 * {@code ServerCoreVersions}（另一个类）里。
 *
 * <p>★ 本类刻意不依赖 {@code ServerCore} 枚举的具体成员：
 * 核心列表通过 {@link CoreOption} 传进来，调用方决定给哪些核心。
 * 这样另一个开发者改枚举时这里不会被编译错误卡住。
 */
public class ServerCreateDialog extends AlertDialog implements DialogInterface.OnClickListener {

    /** 一个可选核心。id 用于后续下载，label 显示给人看。 */
    public static final class CoreOption {
        public final String id;
        public final String label;

        public CoreOption(String id, String label) {
            this.id = id == null ? "" : id;
            this.label = label == null ? this.id : label;
        }

        @Override
        public String toString() {
            // Spinner 默认会用 toString 显示
            return this.label;
        }
    }

    /** 创建回调。 */
    public interface Callback {
        /**
         * 玩家确认创建。
         *
         * @param displayName 服务器名称（已 trim，非空）
         * @param coreId      核心 id
         * @param mcVersion   游戏版本
         * @param onlineMode  是否开启正版验证（false = 离线模式，任何账号都能进）
         */
        void onServerCreate(String displayName, String coreId, String mcVersion,
                            boolean onlineMode, int memoryMb);
    }

    private final List<CoreOption> coreOptions;
    private final Callback callback;

    /**
     * ★★★ 1.6.6：宿主 Activity，**构造时存下来**。
     *
     * <p>为什么不能像以前那样现取 {@code getContext()} 强转：
     * {@code AlertDialog} 内部用的是 {@code ContextThemeWrapper}（包着 Activity），
     * 强转会抛 {@code ClassCastException}，线上已经崩过一次
     * （点「创建服务器」→ 选完核心拉版本列表 → 子线程回调里崩）。
     *
     * <p>这里存的是构造时传进来的强类型引用，永远安全。
     */
    private final MainActivity hostActivity;

    /**
     * ★ 1.6.6：是否列出快照与远古版（b1.7.3 / a1.2.6 / 周快照）。
     * 对应界面上的复选框 server_create_show_all。
     */
    private android.widget.CheckBox showAllBox;

    /** ★ 1.6.6：正版验证开关（默认关闭 = 离线模式）。 */
    private android.widget.CheckBox onlineModeBox;

    /** ★ 1.6.7：内存分配滑条（玩家自由设置堆大小）。 */
    private android.widget.SeekBar memSeek;
    private android.widget.TextView memLabel;
    private boolean showAllVersions = true;

    private EditText nameInput;
    private Spinner coreSpinner;
    private Spinner versionSpinner;
    private TextView statusText;

    /** 当前核心对应的版本列表（换核心时整体替换）。 */
    /**
     * ★ 1.6.7：内存分配范围与步进。
     *
     * <p>512MB ~ 8192MB，每步 128MB（共 60 步）。
     * 为什么不给更小：MC 1.18+ 服务端低于 512MB 基本必崩。
     * 为什么不给更大：Android 单进程 8GB 已经接近多数手机的物理上限，
     * 再大只会被 LMK 杀掉，反而更不稳。
     */
    private static final int MEM_MIN_MB = 512;
    private static final int MEM_STEP_MB = 128;
    private static final int MEM_MAX_STEPS = 60;      // 512 + 60*128 = 8192
    private static final int MEM_DEFAULT_STEPS = 4;   // 512 + 4*128 = 1024

    /** 当前滑条对应的 MB 值。 */
    private int selectedMemoryMb() {
        if (this.memSeek == null) {
            return MEM_MIN_MB + MEM_DEFAULT_STEPS * MEM_STEP_MB;
        }
        return MEM_MIN_MB + this.memSeek.getProgress() * MEM_STEP_MB;
    }

    /** 刷新「服务端内存：xxxx MB」那行文字。 */
    private void updateMemLabel() {
        if (this.memLabel == null) {
            return;
        }
        try {
            this.memLabel.setText(this.memLabel.getContext()
                    .getString(com.qcl.launcher.R.string.server_ui_memory_mb, selectedMemoryMb()));
        } catch (Throwable ignored) {
        }
    }

    private final List<String> versions = new ArrayList<String>();
    private ArrayAdapter<String> versionAdapter;

    /**
     * 最近一次拉版本列表的失败原因（null = 没失败过 / 还没拉完）。
     *
     * <p>★ 1.6.6：这个字段存在的唯一目的，是让「点创建没反应」不再发生 ——
     * 玩家点创建时如果版本列表是空的，我们要能说清是「还在加载」还是「拉取失败了」。
     */
    private String lastVersionError;

    /**
     * @param activity    宿主 Activity
     * @param coreOptions 可选核心（由调用方从 ServerCore 枚举生成）
     * @param callback    创建回调
     */
    public ServerCreateDialog(MainActivity activity, List<CoreOption> coreOptions,
                              Callback callback) {
        super(activity);
        this.hostActivity = activity;
        this.coreOptions = coreOptions == null ? new ArrayList<CoreOption>() : coreOptions;
        this.callback = callback;
        setTitle(R.string.server_ui_new_title);
        setView(buildView(activity));
        setButton(BUTTON_POSITIVE, activity.getString(R.string.server_ui_create), this);
        setButton(BUTTON_NEGATIVE, activity.getString(android.R.string.cancel), (DialogInterface.OnClickListener) null);
    }

    private View buildView(Context context) {
        final View root = LayoutInflater.from(context)
                .inflate(R.layout.dialog_server_create, null, false);
        this.nameInput = root.findViewById(R.id.server_create_name);
        this.coreSpinner = root.findViewById(R.id.server_create_core);
        this.versionSpinner = root.findViewById(R.id.server_create_version);

        // ★ 1.6.6：快照/远古版开关
        this.showAllBox = (android.widget.CheckBox) root.findViewById(R.id.server_create_show_all);
        this.onlineModeBox = (android.widget.CheckBox) root.findViewById(R.id.server_create_online_mode);
        // ★ 1.7.1：正版验证默认勾选（只允许正版账号进入）；玩家可手动取消。
        if (this.onlineModeBox != null) {
            this.onlineModeBox.setChecked(true);
        }

        // ★ 1.6.7：内存分配滑条（512MB ~ 8192MB，步进 128MB）
        this.memSeek = (android.widget.SeekBar) root.findViewById(R.id.server_create_mem);
        this.memLabel = (android.widget.TextView) root.findViewById(R.id.server_create_mem_label);
        if (this.memSeek != null) {
            this.memSeek.setMax(MEM_MAX_STEPS);
            this.memSeek.setProgress(MEM_DEFAULT_STEPS);
            this.memSeek.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(android.widget.SeekBar sb, int progress, boolean fromUser) {
                    updateMemLabel();
                }

                @Override
                public void onStartTrackingTouch(android.widget.SeekBar sb) {
                }

                @Override
                public void onStopTrackingTouch(android.widget.SeekBar sb) {
                }
            });
            updateMemLabel();
        }
        if (this.showAllBox != null) {
            this.showAllBox.setChecked(true);
            this.showAllVersions = true;
            this.showAllBox.setOnCheckedChangeListener(
                    new android.widget.CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                    showAllVersions = checked;
                    // 重新拉一次（快照/远古版由上游清单决定）
                    final String coreId = currentCoreId();
                    if (coreId != null) {
                        loadVersionsFor(coreId);
                    }
                }
            });
        }
        this.statusText = root.findViewById(R.id.server_create_status);

        // 核心下拉
        final ArrayAdapter<CoreOption> coreAdapter = new ArrayAdapter<CoreOption>(
                context, android.R.layout.simple_spinner_item, this.coreOptions);
        coreAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        if (this.coreSpinner != null) {
            this.coreSpinner.setAdapter(coreAdapter);
        }

        // 版本下拉（初始为空、不可点）
        this.versionAdapter = new ArrayAdapter<String>(
                context, android.R.layout.simple_spinner_item, this.versions);
        this.versionAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        if (this.versionSpinner != null) {
            this.versionSpinner.setAdapter(this.versionAdapter);
            this.versionSpinner.setEnabled(false);
        }

        // ★ 换核心 → 清空版本列表并重新拉。
        //   这里用 OnItemSelectedListener 而不是 OnClickListener，
        //   Spinner 只有前者能拿到"选了第几项"。
        if (this.coreSpinner != null) {
            this.coreSpinner.setOnItemSelectedListener(
                    new android.widget.AdapterView.OnItemSelectedListener() {
                        @Override
                        public void onItemSelected(android.widget.AdapterView<?> parent,
                                                   View view, int position, long id) {
                            if (position < 0 || position >= ServerCreateDialog.this.coreOptions.size()) {
                                return;
                            }
                            final String coreId = ServerCreateDialog.this.coreOptions.get(position).id;
                            loadVersionsFor(coreId);
                        }

                        @Override
                        public void onNothingSelected(android.widget.AdapterView<?> parent) {
                        }
                    });
        } else {
            // 没有核心可选时直接提示，不让玩家点「创建」进死路
            setStatus(context.getString(R.string.server_ui_download_failed, "no core"));
        }
        return root;
    }

    /**
     * 拉某个核心的版本列表。
     *
     * <p>★ 本方法只做「起线程 + 回主线程」，真正的网络在 {@code ServerCoreVersions}。
     *
     * <p>★ 用 {@code ServerCore.fromId} 把字符串换回枚举 —— 对话框对外只认 id
     * （这样 {#link CoreOption} 不必依赖枚举），内部再转成强类型。
     */
    /**
     * 当前选中的核心 id（读取 Spinner 的选中项）。
     *
     * @return 核心 id；还没选中时返回 null
     */
    private String currentCoreId() {
        if (this.coreSpinner == null || this.coreOptions.isEmpty()) {
            return null;
        }
        final int pos = this.coreSpinner.getSelectedItemPosition();
        if (pos < 0 || pos >= this.coreOptions.size()) {
            return null;
        }
        final CoreOption opt = this.coreOptions.get(pos);
        return opt == null ? null : opt.id;
    }

    private void loadVersionsFor(final String coreId) {
        if (this.versionSpinner == null) {
            return;
        }
        setVersionsEnabled(false);
        setStatus(null);
        this.lastVersionError = null;

        new Thread(new Runnable() {
            @Override
            public void run() {
                List<String> fetched = null;
                String error = null;
                try {
                    final com.qcl.launcher.launcher.server.ServerCore core =
                            com.qcl.launcher.launcher.server.ServerCore.fromId(coreId);
                    if (core == null) {
                        error = "unknown core: " + coreId;
                    } else {
                        // 默认**不含快照**：服务端玩家绝大多数只要正式版，
                        // 快照列出来反而让人选错（装了也未必有对应插件）。
                        fetched = com.qcl.launcher.launcher.server.ServerCoreVersions
                                .fetchMcVersions(core, showAllVersions);
                    }
                } catch (Throwable t) {
                    error = t.getMessage() == null ? t.toString() : t.getMessage();
                }
                final List<String> result = fetched;
                final String err = error;
                // ★★★ 1.6.6 崩溃修复：**不能用 getContext() 强转 MainActivity**。
                //
                //   AlertDialog 的 Context 是 ContextThemeWrapper（里面包着 Activity），
                //   不是 MainActivity 本身 —— 强转必抛 ClassCastException：
                //     android.view.ContextThemeWrapper cannot be cast to ...MainActivity
                //   （线上实测：点「创建服务器」→ 选完核心拉版本列表时崩在子线程）
                //
                //   正确做法：用构造时保存下来的那个 Activity 引用。
                final MainActivity act = ServerCreateDialog.this.hostActivity;
                if (act != null && !act.isFinishing()) {
                    act.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            applyVersions(result, err);
                        }
                    });
                }
            }
        }, "qcl-server-versions-" + coreId).start();
    }

    /** 把拉到的版本灌进 Spinner。失败时显示错误并保持不可点。 */
    private void applyVersions(List<String> list, String error) {
        this.lastVersionError = error;
        this.versions.clear();
        if (list != null) {
            this.versions.addAll(list);
        }
        if (this.versionAdapter != null) {
            this.versionAdapter.notifyDataSetChanged();
        }
        if (this.versions.isEmpty()) {
            setVersionsEnabled(false);
            if (error != null) {
                // 带占位符的 %s 版本，直接拼（避免为一次提示再加一个重载）
                setStatus("版本列表拉取失败：" + error);
            }
            return;
        }
        setVersionsEnabled(true);
        setStatus(null);
    }

    private void setVersionsEnabled(boolean enabled) {
        if (this.versionSpinner != null) {
            this.versionSpinner.setEnabled(enabled);
        }
    }

    private void setStatus(String text) {
        if (this.statusText == null) {
            return;
        }
        if (text == null || text.isEmpty()) {
            this.statusText.setVisibility(View.GONE);
        } else {
            this.statusText.setText(text);
            this.statusText.setVisibility(View.VISIBLE);
        }
    }

    @Override
    public void onClick(DialogInterface dialog, int which) {
        if (which != BUTTON_POSITIVE) {
            return;
        }
        // 校验：名字非空、核心已选、版本已选
        //
        // ★★★ 1.6.6 修正：**每一次校验失败都必须给出明确原因**。
        //   之前的写法是 `setStatus(R.string.server_ui_version)`，
        //   而那个字符串的内容就是「游戏版本」四个字 —— 玩家点了「创建」，
        //   只看到标签文字变了一下，看起来就是「打死点不动」。
        //   现在改成完整的一句话，并且把「版本列表还没加载出来」单独说清楚。
        final String name = this.nameInput == null || this.nameInput.getText() == null
                ? "" : this.nameInput.getText().toString().trim();
        if (name.isEmpty()) {
            setStatus("请先填一个服务器名称");
            return;
        }
        final int corePos = this.coreSpinner == null ? -1 : this.coreSpinner.getSelectedItemPosition();
        if (corePos < 0 || corePos >= this.coreOptions.size()) {
            setStatus("请先选择服务端核心");
            return;
        }
        final String coreId = this.coreOptions.get(corePos).id;

        // ★ 版本列表为空是「点了没反应」最常见的原因 —— 单独给提示
        if (this.versions.isEmpty()) {
            if (this.lastVersionError != null) {
                setStatus("版本列表拉取失败：" + this.lastVersionError
                        + "\n可以换一个核心再试，或检查网络。");
            } else {
                setStatus("版本列表还在加载，请稍等一下…");
                // 如果之前没发起过请求（比如 OnItemSelected 没触发），这里补一次
                loadVersionsFor(coreId);
            }
            return;
        }

        final int verPos = this.versionSpinner == null ? -1 : this.versionSpinner.getSelectedItemPosition();
        if (verPos < 0 || verPos >= this.versions.size()) {
            setStatus("请先选择一个游戏版本");
            return;
        }
        final String mcVersion = this.versions.get(verPos);

        if (this.callback != null) {
            final boolean online = this.onlineModeBox != null && this.onlineModeBox.isChecked();
            this.callback.onServerCreate(name, coreId, mcVersion, online, selectedMemoryMb());
        }
    }

    /**
     * 安全取字符串资源。
     *
     * <p>★ 1.6.6：不直接用 {@code getContext()} 强转 —— 见 {@link #hostActivity} 的注释。
     * 这里用 hostActivity 优先、退回 getContext()（后者只用来取资源，不做强转，安全）。
     */
    private String safeGetString(int resId) {
        try {
            if (this.hostActivity != null) {
                return this.hostActivity.getString(resId);
            }
        } catch (Throwable ignored) {
        }
        try {
            return getContext().getString(resId);
        } catch (Throwable t) {
            return "";
        }
    }
}
