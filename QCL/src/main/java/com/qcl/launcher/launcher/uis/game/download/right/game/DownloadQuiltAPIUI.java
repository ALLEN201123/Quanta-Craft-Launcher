package com.qcl.launcher.launcher.uis.game.download.right.game;

import android.content.Context;
import android.os.Handler;
import android.os.Message;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import com.qcl.launcher.launcher.MainActivity;
import com.qcl.launcher.launcher.list.download.minecraft.DownloadQuiltAPIListAdapter;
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
public class DownloadQuiltAPIUI extends BaseUI implements View.OnClickListener {
    private static final String QUILT_API_ID = "qsl";
    private TextView back;
    public LinearLayout downloadQuiltAPIUI;
    public boolean install;
    private final Handler loadingHandler;
    private ProgressBar progressBar;
    private ListView quiltAPIListView;
    public String version;

    public DownloadQuiltAPIUI(Context context, MainActivity mainActivity) {
        super(context, mainActivity);
        this.loadingHandler = new Handler() { // from class: com.qcl.launcher.launcher.uis.game.download.right.game.DownloadQuiltAPIUI.1
            @Override // android.os.Handler
            public void handleMessage(Message message) {
                super.handleMessage(message);
                if (message.what == 0) {
                    DownloadQuiltAPIUI.this.quiltAPIListView.setVisibility(8);
                    DownloadQuiltAPIUI.this.progressBar.setVisibility(0);
                    DownloadQuiltAPIUI.this.back.setVisibility(8);
                }
                if (message.what == 1) {
                    DownloadQuiltAPIUI.this.quiltAPIListView.setVisibility(0);
                    DownloadQuiltAPIUI.this.progressBar.setVisibility(8);
                    DownloadQuiltAPIUI.this.back.setVisibility(8);
                }
                if (message.what == 2) {
                    DownloadQuiltAPIUI.this.quiltAPIListView.setVisibility(8);
                    DownloadQuiltAPIUI.this.progressBar.setVisibility(8);
                    DownloadQuiltAPIUI.this.back.setVisibility(0);
                }
                if (message.what == 3) {
                    // ★★★ 1.6.6 修复：**异常时保留返回键**（原来三个全隐藏 → 纯白页退不出去）。
                    //   与其它 6 个加载器对齐。
                    DownloadQuiltAPIUI.this.quiltAPIListView.setVisibility(8);
                    DownloadQuiltAPIUI.this.progressBar.setVisibility(8);
                    DownloadQuiltAPIUI.this.back.setVisibility(0);
                }
            }
        };
    }

    @Override // com.qcl.launcher.launcher.uis.tools.BaseUI, com.qcl.launcher.launcher.uis.tools.UILifecycleCallbacks
    public void onCreate() {
        super.onCreate();
        this.downloadQuiltAPIUI = (LinearLayout) this.activity.findViewById(R.id.ui_install_quilt_api_list);
        // ★ 1.5.0：顶部「提示」条已移除（用户要求：太占地方）。
        //   原来这里对 hintLayout 是**无条件** setOnClickListener(this)，
        //   控件删掉后 findViewById 返回 null → UIManager 构造期 NPE 直接打崩启动器，
        //   所以字段 / 查找 / 监听三处必须一起删。
        this.quiltAPIListView = (ListView) this.activity.findViewById(R.id.quilt_api_version_list);
        this.progressBar = (ProgressBar) this.activity.findViewById(R.id.loading_quilt_api_list_progress);
        this.back = (TextView) this.activity.findViewById(R.id.back_to_install_ui_quilt_api);
        this.back.setOnClickListener(this);
    }

    @Override // com.qcl.launcher.launcher.uis.tools.BaseUI, com.qcl.launcher.launcher.uis.tools.UILifecycleCallbacks
    public void onStart() {
        super.onStart();
        this.activity.showBarTitle(this.context.getResources().getString(R.string.quilt_api_list_ui_title), false, true);
        CustomAnimationUtils.showViewFromLeft(this.downloadQuiltAPIUI, this.activity, this.context, true);
        init();
    }

    @Override // com.qcl.launcher.launcher.uis.tools.BaseUI, com.qcl.launcher.launcher.uis.tools.UILifecycleCallbacks
    public void onStop() {
        super.onStop();
        CustomAnimationUtils.hideViewToLeft(this.downloadQuiltAPIUI, this.activity, this.context, true);
    }

    private void init() {
        refresh();
    }

    private void refresh() {
        new Thread(new Runnable() { // from class: com.qcl.launcher.launcher.uis.game.download.right.game.DownloadQuiltAPIUI$$ExternalSyntheticLambda0
            @Override // java.lang.Runnable
            public final void run() {
                DownloadQuiltAPIUI.this.m493xedcf9e83();
            }
        }).start();
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    /* renamed from: lambda$refresh$1$com-qcl-launcher-launcher-uis-game-download-right-game-DownloadQuiltAPIUI, reason: not valid java name */
    public /* synthetic */ void m493xedcf9e83() {
        boolean z = false;
        this.loadingHandler.sendEmptyMessage(0);
        ArrayList arrayList = new ArrayList();
        ArrayList arrayList2 = new ArrayList();
        try {
            arrayList.addAll((List) ModrinthRemoteModRepository.MODS.getRemoteVersionsById("qsl").collect(Collectors.toList()));
            Iterator it = arrayList.iterator();
            while (it.hasNext()) {
                RemoteMod.Version version = (RemoteMod.Version) it.next();
                if (version.getGameVersions().contains(this.version)) {
                    arrayList2.add(version);
                    z = true;
                }
            }
            if (z) {
                final DownloadQuiltAPIListAdapter downloadQuiltAPIListAdapter = new DownloadQuiltAPIListAdapter(this.context, this.activity, this.version, arrayList2, this.install);
                this.loadingHandler.post(new Runnable() { // from class: com.qcl.launcher.launcher.uis.game.download.right.game.DownloadQuiltAPIUI$$ExternalSyntheticLambda1
                    @Override // java.lang.Runnable
                    public final void run() {
                        DownloadQuiltAPIUI.this.m492xba2173c2(downloadQuiltAPIListAdapter);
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
    /* renamed from: lambda$refresh$0$com-qcl-launcher-launcher-uis-game-download-right-game-DownloadQuiltAPIUI, reason: not valid java name */
    public /* synthetic */ void m492xba2173c2(DownloadQuiltAPIListAdapter downloadQuiltAPIListAdapter) {
        this.quiltAPIListView.setAdapter((ListAdapter) downloadQuiltAPIListAdapter);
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
        final String tip = "Quilt API 没有适用于 Minecraft " + mc + " 的版本。";
        this.activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    android.widget.Toast.makeText(DownloadQuiltAPIUI.this.context, tip,
                            android.widget.Toast.LENGTH_LONG).show();
                } catch (Throwable ignored) {
                }
            }
        });
    }
}
