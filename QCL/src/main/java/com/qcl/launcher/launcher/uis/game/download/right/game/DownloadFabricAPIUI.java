package com.qcl.launcher.launcher.uis.game.download.right.game;

import android.content.Context;
import android.content.DialogInterface;
import android.os.Handler;
import android.os.Message;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import com.qcl.launcher.launcher.MainActivity;
import com.qcl.launcher.launcher.list.download.minecraft.DownloadFabricAPIListAdapter;
import com.qcl.launcher.launcher.mod.RemoteMod;
import com.qcl.launcher.launcher.mod.modrinth.ModrinthRemoteModRepository;
import com.qcl.launcher.launcher.uis.tools.BaseUI;
import com.qcl.launcher.utils.animation.CustomAnimationUtils;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.stream.Collectors;

import com.qcl.launcher.R;
/* loaded from: classes2.dex */
public class DownloadFabricAPIUI extends BaseUI implements View.OnClickListener {
    private static final String FABRIC_API_ID = "P7dR8mSH";

    /**
     * ★★★★★ 2026-10-17（1.5.2 新增）**Legacy Fabric API 在 Modrinth 的 project id**。
     *
     * <p>用户需求里点名了「Legacy Fabric API」。
     *
     * <p>依据 FCL 最新源码 {@code LegacyFabricAPIVersionList}：
     * <pre>
     *   ModrinthRemoteModRepository.MODS.getRemoteVersionsById("legacy-fabric-api")
     * </pre>
     * 也就是说它就是一个**普通的 Modrinth 项目**，下载逻辑与 Fabric API 完全一样，
     * 只是 project id 不同 ⇒ 本页只需按 {@link #legacy} 切换 id 即可复用整套流程。
     */
    private static final String LEGACY_FABRIC_API_ID = "legacy-fabric-api";

    private TextView back;
    public LinearLayout downloadFabricAPIUI;
    private ListView fabricAPIListView;
    public boolean install;
    private final Handler loadingHandler;
    private ProgressBar progressBar;
    public String version;

    /** ★ 1.5.2：true = 本页列 **Legacy** Fabric API 的版本。 */
    public boolean legacy;

    /* JADX INFO: Access modifiers changed from: package-private */
    public static /* synthetic */ void lambda$init$0(DialogInterface dialogInterface, int i) {
    }

    public DownloadFabricAPIUI(Context context, MainActivity mainActivity) {
        super(context, mainActivity);
        this.loadingHandler = new Handler() { // from class: com.qcl.launcher.launcher.uis.game.download.right.game.DownloadFabricAPIUI.1
            @Override // android.os.Handler
            public void handleMessage(Message message) {
                super.handleMessage(message);
                if (message.what == 0) {
                    DownloadFabricAPIUI.this.fabricAPIListView.setVisibility(8);
                    DownloadFabricAPIUI.this.progressBar.setVisibility(0);
                    DownloadFabricAPIUI.this.back.setVisibility(8);
                }
                if (message.what == 1) {
                    DownloadFabricAPIUI.this.fabricAPIListView.setVisibility(0);
                    DownloadFabricAPIUI.this.progressBar.setVisibility(8);
                    DownloadFabricAPIUI.this.back.setVisibility(8);
                }
                if (message.what == 2) {
                    DownloadFabricAPIUI.this.fabricAPIListView.setVisibility(8);
                    DownloadFabricAPIUI.this.progressBar.setVisibility(8);
                    DownloadFabricAPIUI.this.back.setVisibility(0);
                }
                if (message.what == 3) {
                    // ★★★ 1.6.6 修复：**异常时不能把三个控件全隐藏**。
                    //
                    //   原来这里把 列表/进度条/返回键 全设成 8(GONE) ——
                    //   玩家看到的是**一整页空白，连返回键都没有，退不出去**
                    //   （用户反馈「有的加载器显示逻辑和别的不一样」）。
                    //
                    //   与其它 6 个加载器对齐：隐藏列表和进度条，**保留返回键**。
                    DownloadFabricAPIUI.this.fabricAPIListView.setVisibility(8);
                    DownloadFabricAPIUI.this.progressBar.setVisibility(8);
                    DownloadFabricAPIUI.this.back.setVisibility(0);
                }
            }
        };
    }

    @Override // com.qcl.launcher.launcher.uis.tools.BaseUI, com.qcl.launcher.launcher.uis.tools.UILifecycleCallbacks
    public void onCreate() {
        super.onCreate();
        this.downloadFabricAPIUI = (LinearLayout) this.activity.findViewById(R.id.ui_install_fabric_api_list);
        // ★ 1.5.0：顶部「提示」条已移除（用户要求：太占地方）。
        //   原来这里对 hintLayout 是**无条件** setOnClickListener(this)，
        //   控件删掉后 findViewById 返回 null → UIManager 构造期 NPE 直接打崩启动器，
        //   所以字段 / 查找 / 监听三处必须一起删。
        this.fabricAPIListView = (ListView) this.activity.findViewById(R.id.fabric_api_version_list);
        this.progressBar = (ProgressBar) this.activity.findViewById(R.id.loading_fabric_api_list_progress);
        this.back = (TextView) this.activity.findViewById(R.id.back_to_install_ui_fabric_api);
        this.back.setOnClickListener(this);
    }

    @Override // com.qcl.launcher.launcher.uis.tools.BaseUI, com.qcl.launcher.launcher.uis.tools.UILifecycleCallbacks
    public void onStart() {
        super.onStart();
        this.activity.showBarTitle(this.context.getResources().getString(R.string.fabric_api_list_ui_title), false, true);
        CustomAnimationUtils.showViewFromLeft(this.downloadFabricAPIUI, this.activity, this.context, true);
        init();
    }

    @Override // com.qcl.launcher.launcher.uis.tools.BaseUI, com.qcl.launcher.launcher.uis.tools.UILifecycleCallbacks
    public void onStop() {
        super.onStop();
        CustomAnimationUtils.hideViewToLeft(this.downloadFabricAPIUI, this.activity, this.context, true);
    }

    private void init() {
        if (!this.install) {
            AlertDialog.Builder builder = new AlertDialog.Builder(this.context);
            builder.setTitle(R.string.fabric_api_list_ui_warn);
            builder.setMessage(R.string.fabric_api_list_ui_warn_text);
            builder.setPositiveButton(R.string.fabric_api_list_ui_positive, new DialogInterface.OnClickListener() { // from class: com.qcl.launcher.launcher.uis.game.download.right.game.DownloadFabricAPIUI$$ExternalSyntheticLambda0
                @Override // android.content.DialogInterface.OnClickListener
                public final void onClick(DialogInterface dialogInterface, int i) {
                    DownloadFabricAPIUI.lambda$init$0(dialogInterface, i);
                }
            });
            builder.create().show();
        }
        refresh();
    }

    private void refresh() {
        new Thread(new Runnable() { // from class: com.qcl.launcher.launcher.uis.game.download.right.game.DownloadFabricAPIUI$$ExternalSyntheticLambda1
            @Override // java.lang.Runnable
            public final void run() {
                DownloadFabricAPIUI.this.m483xe762bac6();
            }
        }).start();
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    /* renamed from: lambda$refresh$2$com-qcl-launcher-launcher-uis-game-download-right-game-DownloadFabricAPIUI, reason: not valid java name */
    public /* synthetic */ void m483xe762bac6() {
        boolean z = false;
        this.loadingHandler.sendEmptyMessage(0);
        ArrayList arrayList = new ArrayList();
        ArrayList arrayList2 = new ArrayList();
        try {
            arrayList.addAll((List) ModrinthRemoteModRepository.MODS.getRemoteVersionsById(
                    this.legacy ? LEGACY_FABRIC_API_ID : FABRIC_API_ID).collect(Collectors.toList()));
            Iterator it = arrayList.iterator();
            while (it.hasNext()) {
                RemoteMod.Version version = (RemoteMod.Version) it.next();
                if (version.getGameVersions().contains(this.version)) {
                    arrayList2.add(version);
                    z = true;
                }
            }
            if (z) {
                final DownloadFabricAPIListAdapter downloadFabricAPIListAdapter = new DownloadFabricAPIListAdapter(this.context, this.activity, this.version, arrayList2, this.install);
                this.loadingHandler.post(new Runnable() { // from class: com.qcl.launcher.launcher.uis.game.download.right.game.DownloadFabricAPIUI$$ExternalSyntheticLambda2
                    @Override // java.lang.Runnable
                    public final void run() {
                        DownloadFabricAPIUI.this.m482xa54b8d67(downloadFabricAPIListAdapter);
                    }
                });
                this.loadingHandler.sendEmptyMessage(1);
                return;
            }
            this.toastNoVersion(this.version);
            this.loadingHandler.sendEmptyMessage(2);
        } catch (Exception e) {
            this.loadingHandler.sendEmptyMessage(3);
            e.printStackTrace();
        }
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    /* renamed from: lambda$refresh$1$com-qcl-launcher-launcher-uis-game-download-right-game-DownloadFabricAPIUI, reason: not valid java name */
    public /* synthetic */ void m482xa54b8d67(DownloadFabricAPIListAdapter downloadFabricAPIListAdapter) {
        this.fabricAPIListView.setAdapter((ListAdapter) downloadFabricAPIListAdapter);
    }

    @Override // android.view.View.OnClickListener
    public void onClick(View view) {
        // ★ 1.5.0：`view == hintLayout` → 打开赞助页的分支已随提示条一起移除。
        if (view == this.back) {
            this.activity.backToLastUI();
        }
    }

    /**
     * ★ 1.6.6：告诉玩家「这个 MC 版本没有对应的加载器」。
     *
     * <p>原来不支持时只 sendEmptyMessage(2)（隐藏列表、显示返回键），
     * 屏幕上一片空白、没有任何文字 —— 玩家以为是 bug。
     * 现在先弹一句原因，做法与 Fabric 页一致。
     */
    private void toastNoVersion(final String mc) {
        final String tip = "Fabric API 没有适用于 Minecraft " + mc + " 的版本。";
        this.activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    android.widget.Toast.makeText(DownloadFabricAPIUI.this.context, tip,
                            android.widget.Toast.LENGTH_LONG).show();
                } catch (Throwable ignored) {
                }
            }
        });
    }
}
