/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  android.annotation.SuppressLint
 *  android.app.AlertDialog$Builder
 *  android.content.Context
 *  android.content.Intent
 *  android.os.Bundle
 *  android.util.Log
 *  android.view.View
 *  android.view.View$OnClickListener
 *  android.widget.LinearLayout
 *  androidx.appcompat.view.ContextThemeWrapper
 *  androidx.appcompat.widget.PopupMenu
 *  com.tungsten.filepicker.FileBrowser
 */
package com.qcl.launcher.launcher.uis.game.manager;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.LinearLayout;
import androidx.appcompat.view.ContextThemeWrapper;
import androidx.appcompat.widget.PopupMenu;
import com.qcl.launcher.launcher.MainActivity;
import com.qcl.launcher.launcher.dialogs.CopyVersionDialog;
import com.qcl.launcher.launcher.dialogs.RenameVersionDialog;
import com.qcl.launcher.launcher.download.AssetsUpdateDialog;
import com.qcl.launcher.launcher.launch.check.LaunchTools;
import com.qcl.launcher.launcher.setting.game.PrivateGameSetting;
import com.qcl.launcher.launcher.uis.game.manager.GameManagerUIManager;
import com.qcl.launcher.launcher.uis.tools.BaseUI;
import com.qcl.launcher.manifest.AppManifest;
import com.qcl.launcher.utils.animation.CustomAnimationUtils;
import com.qcl.launcher.utils.file.FileUtils;
import com.qcl.launcher.utils.gson.GsonUtils;
import com.tungsten.filepicker.FileBrowser;
import java.io.File;
import java.util.ArrayList;

import com.qcl.launcher.R;
public class GameManagerUI
extends BaseUI
implements View.OnClickListener {
    public LinearLayout gameManagerUI;
    public GameManagerUIManager gameManagerUIManager;
    public String versionPath;
    public String versionName;
    public LinearLayout startGameSetting;
    public LinearLayout startModManager;
    public LinearLayout startAutoInstall;
    public LinearLayout startWorldManager;
    private LinearLayout testGame;
    private LinearLayout browse;
    private LinearLayout manage;

    public GameManagerUI(Context context, MainActivity activity) {
        super(context, activity);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        this.gameManagerUI = (LinearLayout)this.activity.findViewById(R.id.ui_game_manager);
        this.startGameSetting = (LinearLayout)this.activity.findViewById(R.id.game_manager_game_setting);
        this.startModManager = (LinearLayout)this.activity.findViewById(R.id.game_manager_manage_mod);
        this.startAutoInstall = (LinearLayout)this.activity.findViewById(R.id.game_manager_auto_install);
        this.startWorldManager = (LinearLayout)this.activity.findViewById(R.id.game_manager_world);
        this.testGame = (LinearLayout)this.activity.findViewById(R.id.game_manager_test_game);
        this.browse = (LinearLayout)this.activity.findViewById(R.id.game_manager_browse);
        this.manage = (LinearLayout)this.activity.findViewById(R.id.game_manager_manage);
        this.startGameSetting.setOnClickListener((View.OnClickListener)this);
        this.startModManager.setOnClickListener((View.OnClickListener)this);
        this.startAutoInstall.setOnClickListener((View.OnClickListener)this);
        this.startWorldManager.setOnClickListener((View.OnClickListener)this);
        this.testGame.setOnClickListener((View.OnClickListener)this);
        this.browse.setOnClickListener((View.OnClickListener)this);
        this.manage.setOnClickListener((View.OnClickListener)this);
        this.gameManagerUIManager = new GameManagerUIManager(this.context, this.activity);
    }

    @Override
    public void onStart() {
        super.onStart();
        this.activity.showBarTitle(this.context.getResources().getString(R.string.game_manager_ui_title) + " - " + this.versionName, this.canGoBackToLast(), false);
        CustomAnimationUtils.showViewFromLeft((View)this.gameManagerUI, this.activity, this.context, true);
        this.init();
    }

    @Override
    public void onStop() {
        super.onStop();
        CustomAnimationUtils.hideViewToLeft((View)this.gameManagerUI, this.activity, this.context, true);
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        this.gameManagerUIManager.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onPause() {
        super.onPause();
        this.gameManagerUIManager.onPause();
    }

    @Override
    public void onResume() {
        super.onResume();
        this.gameManagerUIManager.onResume();
    }

    @SuppressLint(value={"NonConstantResourceId"})
    public void onClick(View v) {
        PopupMenu menu2;
        ContextThemeWrapper wrapper;
        if (v == this.startGameSetting) {
            this.gameManagerUIManager.switchGameManagerUIs(this.gameManagerUIManager.versionSettingUI);
        }
        if (v == this.startModManager) {
            this.gameManagerUIManager.switchGameManagerUIs(this.gameManagerUIManager.modManagerUI);
        }
        if (v == this.startAutoInstall) {
            this.gameManagerUIManager.switchGameManagerUIs(this.gameManagerUIManager.autoInstallUI);
        }
        if (v == this.startWorldManager) {
            this.gameManagerUIManager.switchGameManagerUIs(this.gameManagerUIManager.worldManagerUI);
        }
        if (v == this.testGame) {
            this.testGame(this.versionName);
        }
        if (v == this.browse) {
            wrapper = new ContextThemeWrapper(this.context, R.style.MenuStyle);
            menu2 = new PopupMenu((Context)wrapper, (View)this.browse, 5);
            menu2.inflate(R.menu.browse_menu);
            menu2.setForceShowIcon(true);
            menu2.setOnMenuItemClickListener(item -> {
                String settingPath = this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName + "/qcl.cfg";
                PrivateGameSetting privateGameSetting = new File(settingPath).exists() && GsonUtils.getPrivateGameSettingFromFile(settingPath) != null && (GsonUtils.getPrivateGameSettingFromFile((String)settingPath).forceEnable || GsonUtils.getPrivateGameSettingFromFile((String)settingPath).enable) ? GsonUtils.getPrivateGameSettingFromFile(settingPath) : this.activity.privateGameSetting;
                String gameDir = privateGameSetting.gameDirSetting.type == 0 ? this.activity.launcherSetting.gameFileDirectory : (privateGameSetting.gameDirSetting.type == 1 ? this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName : privateGameSetting.gameDirSetting.path);
                Intent intent = new Intent(this.context, FileBrowser.class);
                switch (item.getItemId()) {
                    case R.id.browse_game_dir: {
                        intent.putExtra("INITIAL_DIRECTORY", gameDir);
                        this.context.startActivity(intent);
                        return true;
                    }
                    case R.id.browse_mod_dir: {
                        FileUtils.createDirectory(gameDir + "/mods");
                        intent.putExtra("INITIAL_DIRECTORY", gameDir + "/mods");
                        this.context.startActivity(intent);
                        return true;
                    }
                    case R.id.browse_setting_dir: {
                        FileUtils.createDirectory(gameDir + "/config");
                        intent.putExtra("INITIAL_DIRECTORY", gameDir + "/config");
                        this.context.startActivity(intent);
                        return true;
                    }
                    case R.id.browse_resource_dir: {
                        FileUtils.createDirectory(gameDir + "/resourcepacks");
                        intent.putExtra("INITIAL_DIRECTORY", gameDir + "/resourcepacks");
                        this.context.startActivity(intent);
                        return true;
                    }
                    case R.id.browse_screenshots_dir: {
                        FileUtils.createDirectory(gameDir + "/screenshots");
                        intent.putExtra("INITIAL_DIRECTORY", gameDir + "/screenshots");
                        this.context.startActivity(intent);
                        return true;
                    }
                    case R.id.browse_save_dir: {
                        FileUtils.createDirectory(gameDir + "/saves");
                        intent.putExtra("INITIAL_DIRECTORY", gameDir + "/saves");
                        this.context.startActivity(intent);
                        return true;
                    }
                }
                return false;
            });
            menu2.show();
        }
        if (v == this.manage) {
            wrapper = new ContextThemeWrapper(this.context, R.style.MenuStyle);
            menu2 = new PopupMenu((Context)wrapper, (View)this.manage, 5);
            menu2.inflate(R.menu.manage_menu);
            menu2.setForceShowIcon(true);
            menu2.setOnMenuItemClickListener(item -> {
                String settingPath = this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName + "/qcl.cfg";
                PrivateGameSetting privateGameSetting = new File(settingPath).exists() && GsonUtils.getPrivateGameSettingFromFile(settingPath) != null && (GsonUtils.getPrivateGameSettingFromFile((String)settingPath).forceEnable || GsonUtils.getPrivateGameSettingFromFile((String)settingPath).enable) ? GsonUtils.getPrivateGameSettingFromFile(settingPath) : this.activity.privateGameSetting;
                String gameDir = privateGameSetting.gameDirSetting.type == 0 ? this.activity.launcherSetting.gameFileDirectory : (privateGameSetting.gameDirSetting.type == 1 ? this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName : privateGameSetting.gameDirSetting.path);
                switch (item.getItemId()) {
                    case R.id.manage_test_game: {
                        this.testGame(this.versionName);
                        return true;
                    }
                    case R.id.manage_rename: {
                        String original = versionName;
                        String root = activity.launcherSetting.gameFileDirectory;
                        RenameVersionDialog dialog = new RenameVersionDialog(context, original,
                                name -> activity.uiManager.versionListUI.renameInstance(root, original, name));
                        dialog.show();
                        return true;
                    }
                    case R.id.manage_copy: {
                        CopyVersionDialog copyVersionDialog = new CopyVersionDialog(this.context, this.activity.uiManager.versionListUI.gameList, privateGameSetting, gameDir, this.activity.launcherSetting.gameFileDirectory + "/versions/", this.versionName, () -> new Thread(() -> this.activity.uiManager.versionListUI.refreshVersionList()).start());
                        copyVersionDialog.show();
                        return true;
                    }
                    case R.id.manage_delete_version: {
                        AlertDialog.Builder deleteAlertBuilder = new AlertDialog.Builder(this.context);
                        deleteAlertBuilder.setTitle((CharSequence)this.context.getString(R.string.dialog_delete_version_title));
                        String original = versionName;
                        String root = activity.launcherSetting.gameFileDirectory;
                        deleteAlertBuilder.setPositiveButton(context.getString(R.string.dialog_delete_version_positive),
                                (dialog, which) -> activity.uiManager.versionListUI.deleteConfirmed(root, original));
                        deleteAlertBuilder.setNegativeButton((CharSequence)this.context.getString(R.string.dialog_delete_version_negative), (dialogInterface, i) -> {});
                        if (privateGameSetting.gameDirSetting.type == 1) {
                            deleteAlertBuilder.setMessage((CharSequence)this.context.getString(R.string.dialog_delete_version_isolate_msg).replace("%s", this.versionName));
                        } else {
                            deleteAlertBuilder.setMessage((CharSequence)this.context.getString(R.string.dialog_delete_version_msg).replace("%s", this.versionName));
                        }
                        deleteAlertBuilder.create().show();
                        return true;
                    }
                    case R.id.manage_export_package: {
                        this.activity.uiManager.switchMainUI(this.activity.uiManager.exportPackageTypeUI);
                        return true;
                    }
                    case R.id.manage_update_assets: {
                        AssetsUpdateDialog assetsUpdateDialog = new AssetsUpdateDialog(this.context, this.activity, this.versionName);
                        assetsUpdateDialog.show();
                        return true;
                    }
                    case R.id.manage_delete_libs: {
                        new Thread(() -> FileUtils.deleteDirectory(this.activity.launcherSetting.gameFileDirectory + "/libraries")).start();
                        return true;
                    }
                    case R.id.manage_clear_logs: {
                        new Thread(() -> {
                            FileUtils.deleteDirectory(gameDir + "/logs");
                            FileUtils.deleteDirectory(gameDir + "/crash-reports");
                        }).start();
                        return true;
                    }
                }
                return false;
            });
            menu2.show();
        }
    }

    private void testGame(String name) {
        String settingPath = this.activity.launcherSetting.gameFileDirectory + "/versions/" + name + "/qcl.cfg";
        String finalPath = new File(settingPath).exists() && GsonUtils.getPrivateGameSettingFromFile(settingPath) != null && (GsonUtils.getPrivateGameSettingFromFile((String)settingPath).forceEnable || GsonUtils.getPrivateGameSettingFromFile((String)settingPath).enable) ? settingPath : AppManifest.SETTING_DIR + "/private_game_setting.json";
        Bundle bundle = new Bundle();
        bundle.putString("setting_path", finalPath);
        bundle.putBoolean("test", true);
        bundle.putString("version", this.activity.launcherSetting.gameFileDirectory + "/versions/" + name);
        LaunchTools.launch(this.context, this.activity, this.activity.launcherSetting.gameFileDirectory + "/versions/" + name, bundle);
    }

    public void onInstanceChanged(String original, String replacement) {
        if (!original.equals(versionName)) return;
        versionPath = null;
        versionName = replacement;
        if (replacement == null) {
            if (activity.uiManager.currentUI == this) {
                activity.uiManager.switchMainUI(activity.uiManager.versionListUI);
            }
            activity.uiManager.removeUIIfExist(this);
        } else if (activity.uiManager.currentUI == this) {
            activity.showBarTitle(context.getString(R.string.game_manager_ui_title) + " - " + replacement,
                    canGoBackToLast(), false);
            init();
        }
    }

    private void init() {
        // ★★★★★ 2026-10-16 **修崩溃**：
        //   「如果一个目录没有安装游戏，然后再点击游戏单独设置，启动器会直接反应不过来，然后崩溃」。
        //
        //   ★ 实测崩溃栈（用户提供）：
        //     <pre>
        //       NullPointerException: ... Version.getId() on a null object reference
        //         at ModManagerUI.refresh(ModManagerUI.java:153)
        //         at GameManagerUI.init(GameManagerUI.java:290)   ← 就是下面第一行
        //         at GameManagerUI.onStart(GameManagerUI.java:92)
        //     </pre>
        //   ★ 根因：这个目录下**一个版本都没有**时 `versionName` 是 null / 空，
        //     拼出的 json 路径取不到文件 ⇒ Gson 解析出 null Version ⇒ `getId()` NPE。
        //   ⇒ 在这里就拦住：没有版本时**不做任何刷新**（避免一串空指针），
        //     并明确告诉用户"先去装/选一个版本"，而不是黑屏崩溃。
        if (this.versionName == null || this.versionName.isEmpty()) {
            try {
                android.widget.Toast.makeText(this.context,
                        "这个目录还没有任何游戏版本，请先安装或选择一个版本再打开游戏设置。",
                        android.widget.Toast.LENGTH_LONG).show();
            } catch (Throwable ignored) {
            }
            return;
        }
        String newVersionPath = this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName;
        this.gameManagerUIManager.modManagerUI.refresh(this.versionName);
        this.gameManagerUIManager.worldManagerUI.refresh(this.versionName);
        if (!newVersionPath.equals(this.versionPath)) {
            this.gameManagerUIManager.versionSettingUI.refresh(this.versionName);
            this.gameManagerUIManager.autoInstallUI.refresh(this.versionName);
            this.versionPath = newVersionPath;
            Log.e((String)"gameManager", (String)"refresh!");
        }
    }
}

