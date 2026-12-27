package com.qcl.launcher.launcher.list.local.game;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.TextView;
import androidx.appcompat.view.ContextThemeWrapper;
import androidx.appcompat.widget.PopupMenu;
import com.qcl.launcher.launcher.MainActivity;
import com.qcl.launcher.launcher.download.modloader.ModLoaderDetector;
import com.qcl.launcher.launcher.dialogs.CopyVersionDialog;
import com.qcl.launcher.launcher.dialogs.RenameVersionDialog;
import com.qcl.launcher.launcher.launch.check.LaunchTools;
import com.qcl.launcher.launcher.setting.game.PrivateGameSetting;
import com.qcl.launcher.manifest.AppManifest;
import com.qcl.launcher.utils.file.DrawableUtils;
import com.qcl.launcher.utils.gson.GsonUtils;
import com.tungsten.filepicker.FileBrowser;
import java.io.File;
import java.util.ArrayList;

import com.qcl.launcher.R;
/* loaded from: classes2.dex */
public class GameListAdapter extends BaseAdapter {
    private MainActivity activity;
    private Context context;
    private ArrayList<GameListBean> list;

    /* JADX INFO: Access modifiers changed from: package-private */
    public static /* synthetic */ void lambda$getView$9(DialogInterface dialogInterface, int i) {
    }

    @Override // android.widget.Adapter
    public long getItemId(int i) {
        return 0L;
    }

    /* JADX INFO: Access modifiers changed from: private */
    /* loaded from: classes2.dex */
    public class ViewHolder {
        ImageView icon;
        LinearLayout item;
        ImageButton moreVert;
        TextView name;
        RadioButton radioButton;
        ImageButton startGame;
        TextView version;
        /**
         * ★★★ 1.5.5：跳转该版本 Minecraft Wiki 页的地球图标（照 FCL 的 @+id/wiki）。
         */
        ImageButton wiki;

        private ViewHolder() {
        }
    }

    public GameListAdapter(Context context, MainActivity mainActivity, ArrayList<GameListBean> arrayList) {
        this.context = context;
        this.activity = mainActivity;
        this.list = arrayList;
    }

    private void testGame(String str) {
        String str2 = this.activity.launcherSetting.gameFileDirectory + "/versions/" + str + "/qcl.cfg";
        if (!new File(str2).exists() || GsonUtils.getPrivateGameSettingFromFile(str2) == null || (!GsonUtils.getPrivateGameSettingFromFile(str2).forceEnable && !GsonUtils.getPrivateGameSettingFromFile(str2).enable)) {
            str2 = AppManifest.SETTING_DIR + "/private_game_setting.json";
        }
        Bundle bundle = new Bundle();
        bundle.putString("setting_path", str2);
        bundle.putBoolean("test", true);
        bundle.putString("version", this.activity.launcherSetting.gameFileDirectory + "/versions/" + str);
        LaunchTools.launch(this.context, this.activity, this.activity.launcherSetting.gameFileDirectory + "/versions/" + str, bundle);
    }

    public void refreshCurrentVersion(String selected) {
        for (GameListBean bean : list) {
            bean.isSelected = com.qcl.launcher.utils.file.VersionFiles.selected(
                    activity.launcherSetting.gameFileDirectory, bean.name, selected);
        }
        notifyDataSetChanged();
    }

    @Override // android.widget.Adapter
    public int getCount() {
        return this.list.size();
    }

    @Override // android.widget.Adapter
    public Object getItem(int i) {
        return this.list.get(i);
    }

    @Override // android.widget.Adapter
    public View getView(final int i, View view, ViewGroup viewGroup) {
        View view2;
        final ViewHolder viewHolder;
        if (view == null) {
            viewHolder = new ViewHolder();
            view2 = LayoutInflater.from(this.context).inflate(R.layout.item_local_version, (ViewGroup) null);
            viewHolder.item = (LinearLayout) view2.findViewById(R.id.local_version_item);
            viewHolder.radioButton = (RadioButton) view2.findViewById(R.id.select_version);
            viewHolder.icon = (ImageView) view2.findViewById(R.id.version_icon);
            viewHolder.name = (TextView) view2.findViewById(R.id.version_name);
            viewHolder.version = (TextView) view2.findViewById(R.id.version_id);
            viewHolder.startGame = (ImageButton) view2.findViewById(R.id.test_game);
            viewHolder.wiki = (ImageButton) view2.findViewById(R.id.version_wiki);
            viewHolder.moreVert = (ImageButton) view2.findViewById(R.id.more_vert);
            this.activity.exteriorConfig.apply(viewHolder.radioButton);
            view2.setTag(viewHolder);
        } else {
            view2 = view;
            viewHolder = (ViewHolder) view.getTag();
        }
        viewHolder.item.setOnClickListener(new View.OnClickListener() { // from class: com.qcl.launcher.launcher.list.local.game.GameListAdapter$$ExternalSyntheticLambda4
            @Override // android.view.View.OnClickListener
            public final void onClick(View view3) {
                GameListAdapter.this.m438x121fb4fc(i, view3);
            }
        });
        viewHolder.radioButton.setChecked(list.get(i).isSelected);
        viewHolder.radioButton.setOnClickListener(new View.OnClickListener() { // from class: com.qcl.launcher.launcher.list.local.game.GameListAdapter$$ExternalSyntheticLambda5
            @Override // android.view.View.OnClickListener
            public final void onClick(View view3) {
                GameListAdapter.this.m439x22d581bd(i, view3);
            }
        });
        // ★★★ 1.5.5：地球图标 = 跳转该版本对应的 Minecraft Wiki 页（照 FCL）。
        //   刻意**不**复用整行点击（那是选中该版本）——两件事必须分开。
        //   Wiki 页面名走 WikiUtils：先查实测表（覆盖全部 920 个官方版本），查不到才回退规则。
        //   注意这里用的是**版本 id**（name 列）而不是显示名：Wiki 页面按 id 命名。
        if (viewHolder.wiki != null) {
            final String wikiVid = this.list.get(i).name;
            viewHolder.wiki.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!com.qcl.launcher.utils.game.WikiUtils.openWiki(GameListAdapter.this.context, wikiVid)) {
                        android.widget.Toast.makeText(GameListAdapter.this.context,
                                GameListAdapter.this.context.getString(R.string.wiki_jump_no_browser),
                                android.widget.Toast.LENGTH_SHORT).show();
                    }
                }
            });
        }
        // A recycled row must reject a late icon decode, including cache hits and defaults.
        GameListBean bean = list.get(i);
        viewHolder.icon.setTag(null);
        int icon = ModLoaderDetector.isLegacyVersion(bean.name) ? R.drawable.ic_cobble
                : ModLoaderDetector.iconForLoader(bean.loader);
        viewHolder.icon.setBackgroundResource(icon == 0 ? R.drawable.ic_grass : icon);
        LocalIconLoader.loadBackground(viewHolder.icon, bean.iconPath);
        viewHolder.name.setText(this.list.get(i).name);
        viewHolder.version.setText(this.list.get(i).version);
        viewHolder.startGame.setOnClickListener(new View.OnClickListener() { // from class: com.qcl.launcher.launcher.list.local.game.GameListAdapter$$ExternalSyntheticLambda6
            @Override // android.view.View.OnClickListener
            public final void onClick(View view3) {
                GameListAdapter.this.m442x338b4e7e(i, view3);
            }
        });
        viewHolder.moreVert.setOnClickListener(new View.OnClickListener() { // from class: com.qcl.launcher.launcher.list.local.game.GameListAdapter$$ExternalSyntheticLambda7
            @Override // android.view.View.OnClickListener
            public final void onClick(View view3) {
                GameListAdapter.this.m441x531b52f8(viewHolder, i, view3);
            }
        });
        return view2;
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    /* renamed from: lambda$getView$0$com-qcl-launcher-launcher-list-local-game-GameListAdapter, reason: not valid java name */
    public /* synthetic */ void m438x121fb4fc(int i, View view) {
        this.activity.uiManager.gameManagerUI.versionName = this.list.get(i).name;
        this.activity.uiManager.switchMainUI(this.activity.uiManager.gameManagerUI);
        this.activity.uiManager.gameManagerUI.gameManagerUIManager.switchGameManagerUIs(this.activity.uiManager.gameManagerUI.gameManagerUIManager.versionSettingUI);
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    /* renamed from: lambda$getView$1$com-qcl-launcher-launcher-list-local-game-GameListAdapter, reason: not valid java name */
    public /* synthetic */ void m439x22d581bd(int i, View view) {
        if (this.list.get(i).isSelected) {
            return;
        }
        for (int i2 = 0; i2 < this.list.size(); i2++) {
            if (i2 == i) {
                this.list.get(i2).isSelected = true;
            } else {
                this.list.get(i2).isSelected = false;
            }
        }
        this.activity.publicGameSetting.currentVersion = this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.list.get(i).name;
        // ★ 1.5.0：切了当前版本后立刻刷新主界面「启动游戏」上方的版本名/图标。
        //   判空：这 3 处赋值里有的在**构造函数**里，那时 uiManager/mainUI 可能还没就绪。
        if (this.activity.uiManager != null && this.activity.uiManager.mainUI != null) {
            this.activity.uiManager.mainUI.refreshCurrentVersionDisplay();
        }
        if (this.activity.privateGameSetting.gameDirSetting.type == 1) {
            this.activity.uiManager.settingUI.settingUIManager.universalGameSettingUI.gameDirText.setText(this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.list.get(i).name);
        }
        GsonUtils.savePublicGameSetting(this.activity.publicGameSetting, AppManifest.SETTING_DIR + "/public_game_setting.json");
        notifyDataSetChanged();
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    /* renamed from: lambda$getView$2$com-qcl-launcher-launcher-list-local-game-GameListAdapter, reason: not valid java name */
    public /* synthetic */ void m442x338b4e7e(int i, View view) {
        testGame(this.list.get(i).name);
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    /* renamed from: lambda$getView$11$com-qcl-launcher-launcher-list-local-game-GameListAdapter, reason: not valid java name */
    public /* synthetic */ void m441x531b52f8(ViewHolder viewHolder, final int i, View view) {
        PopupMenu popupMenu = new PopupMenu(new ContextThemeWrapper(this.context, R.style.MenuStyle), viewHolder.item, 8388613);
        popupMenu.inflate(R.menu.local_version_menu);
        popupMenu.setForceShowIcon(true);
        popupMenu.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() { // from class: com.qcl.launcher.launcher.list.local.game.GameListAdapter$$ExternalSyntheticLambda8
            @Override // androidx.appcompat.widget.PopupMenu.OnMenuItemClickListener
            public final boolean onMenuItemClick(MenuItem menuItem) {
                return GameListAdapter.this.m440x42658637(i, menuItem);
            }
        });
        popupMenu.show();
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    /* renamed from: lambda$getView$10$com-qcl-launcher-launcher-list-local-game-GameListAdapter, reason: not valid java name */
    public /* synthetic */ boolean m440x42658637(final int i, MenuItem menuItem) {
        PrivateGameSetting privateGameSetting;
        String str;
        PrivateGameSetting privateGameSetting2;
        PrivateGameSetting privateGameSetting3;
        String str2;
        switch (menuItem.getItemId()) {
            case R.id.local_version_menu_copy:
                String str3 = this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.list.get(i).name + "/qcl.cfg";
                if (new File(str3).exists() && GsonUtils.getPrivateGameSettingFromFile(str3) != null && (GsonUtils.getPrivateGameSettingFromFile(str3).forceEnable || GsonUtils.getPrivateGameSettingFromFile(str3).enable)) {
                    privateGameSetting = GsonUtils.getPrivateGameSettingFromFile(str3);
                } else {
                    privateGameSetting = this.activity.privateGameSetting;
                }
                PrivateGameSetting privateGameSetting4 = privateGameSetting;
                if (privateGameSetting4.gameDirSetting.type == 0) {
                    str = this.activity.launcherSetting.gameFileDirectory;
                } else if (privateGameSetting4.gameDirSetting.type == 1) {
                    str = this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.list.get(i).name;
                } else {
                    str = privateGameSetting4.gameDirSetting.path;
                }
                new CopyVersionDialog(this.context, this.list, privateGameSetting4, str, this.activity.launcherSetting.gameFileDirectory + "/versions/", this.list.get(i).name, new CopyVersionDialog.CopyVersionCallback() { // from class: com.qcl.launcher.launcher.list.local.game.GameListAdapter$$ExternalSyntheticLambda9
                    @Override // com.qcl.launcher.launcher.dialogs.CopyVersionDialog.CopyVersionCallback
                    public final void onFinish() {
                        GameListAdapter.this.m446x76628182();
                    }
                }).show();
                return true;
            case R.id.local_version_menu_delete:
                String str4 = this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.list.get(i).name + "/qcl.cfg";
                AlertDialog.Builder builder = new AlertDialog.Builder(this.context);
                builder.setTitle(this.context.getString(R.string.dialog_delete_version_title));
                String deleteName = list.get(i).name;
                String deleteRoot = activity.launcherSetting.gameFileDirectory;
                builder.setPositiveButton(context.getString(R.string.dialog_delete_version_positive),
                        (dialog, which) -> activity.uiManager.versionListUI.deleteConfirmed(deleteRoot, deleteName));
                builder.setNegativeButton(this.context.getString(R.string.dialog_delete_version_negative), new DialogInterface.OnClickListener() { // from class: com.qcl.launcher.launcher.list.local.game.GameListAdapter$$ExternalSyntheticLambda3
                    @Override // android.content.DialogInterface.OnClickListener
                    public final void onClick(DialogInterface dialogInterface, int i2) {
                        GameListAdapter.lambda$getView$9(dialogInterface, i2);
                    }
                });
                if (new File(str4).exists() && GsonUtils.getPrivateGameSettingFromFile(str4) != null && (GsonUtils.getPrivateGameSettingFromFile(str4).forceEnable || GsonUtils.getPrivateGameSettingFromFile(str4).enable)) {
                    privateGameSetting2 = GsonUtils.getPrivateGameSettingFromFile(str4);
                } else {
                    privateGameSetting2 = this.activity.privateGameSetting;
                }
                if (privateGameSetting2.gameDirSetting.type == 1) {
                    builder.setMessage(this.context.getString(R.string.dialog_delete_version_isolate_msg).replace("%s", this.list.get(i).name));
                } else {
                    builder.setMessage(this.context.getString(R.string.dialog_delete_version_msg).replace("%s", this.list.get(i).name));
                }
                builder.create().show();
                return true;
            case R.id.local_version_menu_export_pack:
                this.activity.uiManager.switchMainUI(this.activity.uiManager.exportPackageTypeUI);
                return true;
            case R.id.local_version_menu_game_folder:
                String str5 = this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.list.get(i).name + "/qcl.cfg";
                if (new File(str5).exists() && GsonUtils.getPrivateGameSettingFromFile(str5) != null && (GsonUtils.getPrivateGameSettingFromFile(str5).forceEnable || GsonUtils.getPrivateGameSettingFromFile(str5).enable)) {
                    privateGameSetting3 = GsonUtils.getPrivateGameSettingFromFile(str5);
                } else {
                    privateGameSetting3 = this.activity.privateGameSetting;
                }
                if (privateGameSetting3.gameDirSetting.type == 0) {
                    str2 = this.activity.launcherSetting.gameFileDirectory;
                } else if (privateGameSetting3.gameDirSetting.type == 1) {
                    str2 = this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.list.get(i).name;
                } else {
                    str2 = privateGameSetting3.gameDirSetting.path;
                }
                Intent intent = new Intent(this.context, (Class<?>) FileBrowser.class);
                intent.putExtra("INITIAL_DIRECTORY", str2);
                this.context.startActivity(intent);
                return true;
            case R.id.local_version_menu_game_manage:
                this.activity.uiManager.gameManagerUI.versionName = this.list.get(i).name;
                this.activity.uiManager.switchMainUI(this.activity.uiManager.gameManagerUI);
                this.activity.uiManager.gameManagerUI.gameManagerUIManager.switchGameManagerUIs(this.activity.uiManager.gameManagerUI.gameManagerUIManager.versionSettingUI);
                return true;
            // ★★★★★ 2026-10-17（1.5.2 新增）跳转该版本对应的 Minecraft Wiki 页面。
            //
            //   用户需求原话：「跳转对应版本 Wiki 页」。
            //
            //   版本名与 Wiki 页面名不是一回事（Beta / Alpha / Classic / Indev / Infdev 的
            //   前缀规则全都不同），转换逻辑统一放在 WikiUtils.toWikiPageName() 里，
            //   这里只负责发起 Intent；没有浏览器时明确提示，不静默失败。
            case R.id.local_version_menu_wiki:
                try {
                    String wikiVid = this.list.get(i).name;
                    if (!com.qcl.launcher.utils.game.WikiUtils.openWiki(this.context, wikiVid)) {
                        android.widget.Toast.makeText(this.context,
                                "没有找到可用的浏览器",
                                android.widget.Toast.LENGTH_SHORT).show();
                    }
                } catch (Throwable t) {
                    android.widget.Toast.makeText(this.context,
                            "打开 Wiki 失败：" + t.getMessage(),
                            android.widget.Toast.LENGTH_SHORT).show();
                }
                return true;
            case R.id.local_version_menu_rename:
                String original = list.get(i).name;
                String root = activity.launcherSetting.gameFileDirectory;
                new RenameVersionDialog(context, original,
                        name -> activity.uiManager.versionListUI.renameInstance(root, original, name)).show();
                return true;
            case R.id.local_version_menu_generate_launch_script:
                return true;
            case R.id.local_version_menu_test_game:
                testGame(this.list.get(i).name);
                return true;
            default:
                return false;
        }
    }

    private void m446x76628182() {
        activity.uiManager.versionListUI.refreshVersionList();
    }
}
