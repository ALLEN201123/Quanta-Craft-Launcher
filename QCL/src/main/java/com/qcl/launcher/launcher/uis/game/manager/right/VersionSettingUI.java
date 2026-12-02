/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  android.annotation.SuppressLint
 *  android.app.AlertDialog$Builder
 *  android.content.Context
 *  android.content.Intent
 *  android.net.Uri
 *  android.os.Environment
 *  android.text.Editable
 *  android.text.TextWatcher
 *  android.util.Log
 *  android.view.View
 *  android.view.View$OnClickListener
 *  android.view.ViewGroup
 *  android.widget.Button
 *  android.widget.CheckBox
 *  android.widget.CompoundButton
 *  android.widget.CompoundButton$OnCheckedChangeListener
 *  android.widget.EditText
 *  android.widget.ImageButton
 *  android.widget.ImageView
 *  android.widget.LinearLayout
 *  android.widget.ProgressBar
 *  android.widget.RadioButton
 *  android.widget.SeekBar
 *  android.widget.SeekBar$OnSeekBarChangeListener
 *  android.widget.TextView
 *  android.widget.Toast
 *  androidx.appcompat.widget.SwitchCompat
 *  com.tungsten.filepicker.Constants$SELECTION_MODES
 *  com.tungsten.filepicker.FileChooser
 *  com.tungsten.filepicker.FolderChooser
 */
package com.qcl.launcher.launcher.uis.game.manager.right;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Environment;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import com.qcl.launcher.launcher.download.modloader.ModLoaderDetector;
import com.qcl.launcher.launcher.mod.ModClassInjector;
import androidx.appcompat.widget.SwitchCompat;
import com.qcl.launcher.launcher.MainActivity;
import com.qcl.launcher.launcher.dialogs.control.ControllerManagerDialog;
import com.qcl.launcher.launcher.launch.RendererCompat;
import com.qcl.launcher.launcher.list.local.game.GameListBean;
import com.qcl.launcher.launcher.setting.game.PrivateGameSetting;
import com.qcl.launcher.launcher.uis.tools.BaseUI;
import com.qcl.launcher.manifest.AppManifest;
import com.qcl.launcher.utils.Architecture;
import com.qcl.launcher.utils.animation.CustomAnimationUtils;
import com.qcl.launcher.utils.animation.HiddenAnimationUtils;
import com.qcl.launcher.utils.file.DrawableUtils;
import com.qcl.launcher.utils.file.FileUtils;
import com.qcl.launcher.utils.file.UriUtils;
import com.qcl.launcher.utils.gson.GsonUtils;
import com.qcl.launcher.utils.platform.MemoryUtils;
import com.tungsten.filepicker.Constants;
import com.tungsten.filepicker.FileChooser;
import com.tungsten.filepicker.FolderChooser;
import java.io.File;
import java.util.ArrayList;

import com.qcl.launcher.R;
public class VersionSettingUI
extends BaseUI
implements View.OnClickListener,
CompoundButton.OnCheckedChangeListener,
SeekBar.OnSeekBarChangeListener {
    public LinearLayout versionSettingUI;
    public static final int PICK_GAME_DIR_REQUEST_ISOLATED = 7300;
    public static final int SELECT_ICON_REQUEST = 8600;
    public String versionName;
    private ImageView icon;
    private ImageButton editVersionIcon;
    private ImageButton deleteVersionIcon;
    private CheckBox checkIsolateSetting;
    private Button switchToGlobalSetting;
    private LinearLayout isolateSettingLayout;
    private PrivateGameSetting privateGameSetting;
    private LinearLayout showJavaSetting;
    private TextView javaPathText;
    private ImageView showJava;
    private LinearLayout javaSetting;
    private int javaSettingHeight;
    private LinearLayout showGameDirSetting;
    private TextView gameDirText;
    private ImageView showGameDir;
    private LinearLayout gameDirSetting;
    private int gameDirSettingHeight;
    private LinearLayout showGameLauncherSetting;
    private TextView currentLauncher;
    private ImageView showGameLauncher;
    private LinearLayout gameLauncherSetting;
    private int gameLauncherSettingHeight;
    private LinearLayout showPojavRendererSetting;
    private TextView currentPojavRenderer;
    private RadioButton checkJavaAuto;
    private RadioButton checkJava8;
    private RadioButton checkJava17;
    private RadioButton checkJava21;
    private RadioButton checkJava25;
    private TextView java8Path;
    private TextView java17Path;
    private TextView java21Path;
    private TextView java25Path;
    private RadioButton checkGameDirDefault;
    private RadioButton checkGameDirIsolate;
    private RadioButton checkGameDirCustom;
    private EditText editGameDir;
    private ImageButton selectGameDir;
    private RadioButton launchByPojav;
    private CheckBox checkAutoRam;
    private SeekBar ramSeekBar;
    private EditText editRam;
    private ProgressBar ramProgressBar;
    private TextView usedRamText;
    private TextView actualRamText;
    private SeekBar scaleFactorSeekBar;
    private EditText editScaleFactor;
    private SwitchCompat checkLog;
    private SwitchCompat notCheckGameFile;
    private SwitchCompat notCheckForge;
    private SwitchCompat notCheckJVM;
    private EditText editServer;
    private EditText editJVMArgs;
    private Button manageController;
    private TextView currentControlPattern;
    private ControllerManagerDialog controllerManagerDialog;
    private SwitchCompat checkTouchInjector;
    /** ★ 2026-10-11：使用系统（手机自带）Vulkan 驱动。照 FCL 的 vulkanDriverSystem。 */
    private SwitchCompat switchVulkanDriverSystem;
    /** ★ 2026-10-11：上面那一行的整块容器（点整行也能切换，手感和别的设置项一致）。 */
    private android.view.View vulkanDriverSystemRow;

    public VersionSettingUI(Context context, MainActivity activity) {
        super(context, activity);
    }

    @Override
    @SuppressLint(value={"SetTextI18n"})
    public void onCreate() {
        super.onCreate();
        this.versionSettingUI = (LinearLayout)this.activity.findViewById(R.id.ui_version_setting);
        this.icon = (ImageView)this.activity.findViewById(R.id.version_icon_view);
        this.editVersionIcon = (ImageButton)this.activity.findViewById(R.id.edit_version_icon);
        this.deleteVersionIcon = (ImageButton)this.activity.findViewById(R.id.reset_version_icon);
        this.checkIsolateSetting = (CheckBox)this.activity.findViewById(R.id.check_isolated_setting);
        this.switchToGlobalSetting = (Button)this.activity.findViewById(R.id.start_global_game_setting_from_private);
        this.isolateSettingLayout = (LinearLayout)this.activity.findViewById(R.id.isolate_game_setting);
        this.showJavaSetting = (LinearLayout)this.activity.findViewById(R.id.show_java_selector_isolate);
        this.javaPathText = (TextView)this.activity.findViewById(R.id.java_path_text_isolate);
        this.showJava = (ImageView)this.activity.findViewById(R.id.show_java_isolate);
        this.javaSetting = (LinearLayout)this.activity.findViewById(R.id.java_setting_isolate);
        this.showGameDirSetting = (LinearLayout)this.activity.findViewById(R.id.show_game_directory_selector_isolate);
        this.gameDirText = (TextView)this.activity.findViewById(R.id.game_directory_text_isolate);
        this.showGameDir = (ImageView)this.activity.findViewById(R.id.show_game_dir_isolate);
        this.gameDirSetting = (LinearLayout)this.activity.findViewById(R.id.game_dir_setting_isolate);
        this.showGameLauncherSetting = (LinearLayout)this.activity.findViewById(R.id.show_game_launcher_selector_isolate);
        this.currentLauncher = (TextView)this.activity.findViewById(R.id.current_launcher_isolate);
        this.showGameLauncher = (ImageView)this.activity.findViewById(R.id.show_game_launcher_isolate);
        this.gameLauncherSetting = (LinearLayout)this.activity.findViewById(R.id.game_launcher_selector_isolate);
        this.showPojavRendererSetting = (LinearLayout)this.activity.findViewById(R.id.show_pojav_render_selector_isolate);
        this.currentPojavRenderer = (TextView)this.activity.findViewById(R.id.current_pojav_renderer_isolate);
        this.checkJavaAuto = (RadioButton)this.activity.findViewById(R.id.check_java_path_auto_isolate);
        this.checkJava8 = (RadioButton)this.activity.findViewById(R.id.check_java_path_8_isolate);
        this.checkJava17 = (RadioButton)this.activity.findViewById(R.id.check_java_path_17_isolate);
        this.checkJava21 = (RadioButton)this.activity.findViewById(R.id.check_java_path_21_isolate);
        this.checkJava25 = (RadioButton)this.activity.findViewById(R.id.check_java_path_25_isolate);
        this.java8Path = (TextView)this.activity.findViewById(R.id.java_8_path_isolate);
        this.java17Path = (TextView)this.activity.findViewById(R.id.java_17_path_isolate);
        this.java21Path = (TextView)this.activity.findViewById(R.id.java_21_path_isolate);
        this.java25Path = (TextView)this.activity.findViewById(R.id.java_25_path_isolate);
        this.java8Path.setText((CharSequence)(AppManifest.JAVA_DIR + "/default"));
        this.java17Path.setText((CharSequence)(AppManifest.JAVA_DIR + "/JRE17"));
        this.java21Path.setText((CharSequence)(AppManifest.JAVA_DIR + "/JRE21"));
        this.java25Path.setText((CharSequence)(AppManifest.JAVA_DIR + "/JRE25"));
        this.checkJava25.setEnabled(Architecture.getDeviceArchitecture() != Architecture.ARCH_X86);
        this.checkGameDirDefault = (RadioButton)this.activity.findViewById(R.id.check_default_game_dir_isolate);
        this.checkGameDirIsolate = (RadioButton)this.activity.findViewById(R.id.check_isolate_game_dir_isolate);
        this.checkGameDirCustom = (RadioButton)this.activity.findViewById(R.id.check_custom_game_dir_isolate);
        this.editGameDir = (EditText)this.activity.findViewById(R.id.edit_game_dir_path_isolate);

        // ★ 1.2.3：Class 查看器 —— 看这个版本被哪些模组注入了哪些 class，可按模组删除
        android.widget.LinearLayout classViewerRow =
                (android.widget.LinearLayout) this.activity.findViewById(R.id.class_viewer_row);
        if (classViewerRow != null) {
            classViewerRow.setOnClickListener(v13 -> showClassViewer());
        }
        this.selectGameDir = (ImageButton)this.activity.findViewById(R.id.select_game_dir_path_isolate);
        this.launchByPojav = (RadioButton)this.activity.findViewById(R.id.launch_by_pojav_isolate);
        this.checkAutoRam = (CheckBox)this.activity.findViewById(R.id.check_auto_ram_isolate);
        this.ramSeekBar = (SeekBar)this.activity.findViewById(R.id.ram_seek_bar_isolate);
        this.editRam = (EditText)this.activity.findViewById(R.id.edit_ram_isolate);
        this.usedRamText = (TextView)this.activity.findViewById(R.id.used_ram_text_isolate);
        this.actualRamText = (TextView)this.activity.findViewById(R.id.actual_ram_text_isolate);
        this.ramSeekBar.setMax(MemoryUtils.getMaxAllowedRam(this.context));
        this.ramProgressBar = (ProgressBar)this.activity.findViewById(R.id.ram_progress_bar_isolate);
        this.ramProgressBar.setMax(MemoryUtils.getTotalDeviceMemory(this.context));
        this.scaleFactorSeekBar = (SeekBar)this.activity.findViewById(R.id.edit_scale_factor_isolate);
        this.editScaleFactor = (EditText)this.activity.findViewById(R.id.edit_scale_factor_text_isolate);
        this.scaleFactorSeekBar.setMax(750);
        this.checkLog = (SwitchCompat)this.activity.findViewById(R.id.switch_log_isolate);
        this.notCheckGameFile = (SwitchCompat)this.activity.findViewById(R.id.switch_check_mc_isolate);
        this.notCheckForge = (SwitchCompat)this.activity.findViewById(R.id.switch_check_forge_isolate);
        this.notCheckJVM = (SwitchCompat)this.activity.findViewById(R.id.switch_check_runtime_isolate);
        this.manageController = (Button)this.activity.findViewById(R.id.manage_control_layout_isolate);
        this.manageController.setOnClickListener((View.OnClickListener)this);
        this.currentControlPattern = (TextView)this.activity.findViewById(R.id.control_layout_isolate);
        this.checkTouchInjector = (SwitchCompat)this.activity.findViewById(R.id.switch_touch_injector_isolate);
        // ★★★★★ 2026-10-11 新增（用户要求「在版本设置里加一个使用原生手机的 VK 驱动」）：
        //   照 FCL 的 VersionSettingAdapter —— 「使用系统 Vulkan 驱动」开关，
        //   打开后启动时给原生层设 VULKAN_DRIVER_SYSTEM=1（FCL 的 FCLauncher 同款）。
        this.switchVulkanDriverSystem = (SwitchCompat)this.activity.findViewById(R.id.switch_vulkan_driver_system_isolate);
        this.vulkanDriverSystemRow = this.activity.findViewById(R.id.vulkan_driver_system_row_isolate);
        this.editServer = (EditText)this.activity.findViewById(R.id.edit_mc_server_isolate);
        this.editServer.addTextChangedListener(new TextWatcher(){

            public void beforeTextChanged(CharSequence charSequence, int i, int i1, int i2) {
            }

            public void onTextChanged(CharSequence charSequence, int i, int i1, int i2) {
            }

            public void afterTextChanged(Editable editable) {
                if (VersionSettingUI.this.privateGameSetting != null) {
                    ((VersionSettingUI)VersionSettingUI.this).privateGameSetting.server = VersionSettingUI.this.editServer.getText().toString();
                    GsonUtils.savePrivateGameSetting(VersionSettingUI.this.privateGameSetting, VersionSettingUI.this.activity.launcherSetting.gameFileDirectory + "/versions/" + VersionSettingUI.this.versionName + "/qcl.cfg");
                }
            }
        });
        this.editJVMArgs = (EditText)this.activity.findViewById(R.id.edit_jvm_arg_isolate);
        this.editJVMArgs.addTextChangedListener(new TextWatcher(){

            public void beforeTextChanged(CharSequence charSequence, int i, int i1, int i2) {
            }

            public void onTextChanged(CharSequence charSequence, int i, int i1, int i2) {
            }

            public void afterTextChanged(Editable editable) {
                if (VersionSettingUI.this.privateGameSetting != null) {
                    ((VersionSettingUI)VersionSettingUI.this).privateGameSetting.extraJavaFlags = VersionSettingUI.this.editJVMArgs.getText().toString();
                    GsonUtils.savePrivateGameSetting(VersionSettingUI.this.privateGameSetting, VersionSettingUI.this.activity.launcherSetting.gameFileDirectory + "/versions/" + VersionSettingUI.this.versionName + "/qcl.cfg");
                }
            }
        });
        this.editVersionIcon.setOnClickListener((View.OnClickListener)this);
        this.deleteVersionIcon.setOnClickListener((View.OnClickListener)this);
        this.checkIsolateSetting.setOnCheckedChangeListener((CompoundButton.OnCheckedChangeListener)this);
        this.switchToGlobalSetting.setOnClickListener((View.OnClickListener)this);
        this.checkLog.setOnCheckedChangeListener((CompoundButton.OnCheckedChangeListener)this);
        this.notCheckGameFile.setOnCheckedChangeListener((CompoundButton.OnCheckedChangeListener)this);
        this.notCheckForge.setOnCheckedChangeListener((CompoundButton.OnCheckedChangeListener)this);
        this.notCheckJVM.setOnCheckedChangeListener((CompoundButton.OnCheckedChangeListener)this);
        this.showJavaSetting.setOnClickListener((View.OnClickListener)this);
        this.showJava.setOnClickListener((View.OnClickListener)this);
        this.showGameDirSetting.setOnClickListener((View.OnClickListener)this);
        this.showGameDir.setOnClickListener((View.OnClickListener)this);
        this.showGameLauncherSetting.setOnClickListener((View.OnClickListener)this);
        this.showGameLauncher.setOnClickListener((View.OnClickListener)this);
        this.showPojavRendererSetting.setOnClickListener((View.OnClickListener)this);
        this.checkJavaAuto.setOnClickListener((View.OnClickListener)this);
        this.checkJava8.setOnClickListener((View.OnClickListener)this);
        this.checkJava17.setOnClickListener((View.OnClickListener)this);
        this.checkJava21.setOnClickListener((View.OnClickListener)this);
        this.checkJava25.setOnClickListener((View.OnClickListener)this);
        this.checkTouchInjector.setOnCheckedChangeListener((CompoundButton.OnCheckedChangeListener)this);
        // ★ 2026-10-11：Vulkan 驱动开关（开关本身 + 整行点击都能切换）
        if (this.switchVulkanDriverSystem != null) {
            this.switchVulkanDriverSystem.setOnCheckedChangeListener((CompoundButton.OnCheckedChangeListener)this);
        }
        if (this.vulkanDriverSystemRow != null && this.switchVulkanDriverSystem != null) {
            this.vulkanDriverSystemRow.setOnClickListener(v ->
                    this.switchVulkanDriverSystem.setChecked(!this.switchVulkanDriverSystem.isChecked()));
        }
        this.checkGameDirDefault.setOnClickListener((View.OnClickListener)this);
        this.checkGameDirIsolate.setOnClickListener((View.OnClickListener)this);
        this.checkGameDirCustom.setOnClickListener((View.OnClickListener)this);
        this.selectGameDir.setOnClickListener((View.OnClickListener)this);
        this.editGameDir.addTextChangedListener(new TextWatcher(){

            public void beforeTextChanged(CharSequence charSequence, int i, int i1, int i2) {
            }

            public void onTextChanged(CharSequence charSequence, int i, int i1, int i2) {
            }

            public void afterTextChanged(Editable editable) {
                if (VersionSettingUI.this.privateGameSetting != null) {
                    ((VersionSettingUI)VersionSettingUI.this).privateGameSetting.gameDirSetting.path = VersionSettingUI.this.editGameDir.getText().toString();
                    GsonUtils.savePrivateGameSetting(VersionSettingUI.this.privateGameSetting, VersionSettingUI.this.activity.launcherSetting.gameFileDirectory + "/versions/" + VersionSettingUI.this.versionName + "/qcl.cfg");
                }
            }
        });
        this.launchByPojav.setOnClickListener((View.OnClickListener)this);
        this.checkAutoRam.setOnCheckedChangeListener((CompoundButton.OnCheckedChangeListener)this);
        this.ramSeekBar.setOnSeekBarChangeListener((SeekBar.OnSeekBarChangeListener)this);
        this.editRam.addTextChangedListener(new TextWatcher(){

            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            public void afterTextChanged(Editable s) {
                if (VersionSettingUI.this.privateGameSetting != null) {
                    if (!VersionSettingUI.this.editRam.getText().toString().equals("")) {
                        ((VersionSettingUI)VersionSettingUI.this).privateGameSetting.ramSetting.minRam = Integer.parseInt(VersionSettingUI.this.editRam.getText().toString());
                        ((VersionSettingUI)VersionSettingUI.this).privateGameSetting.ramSetting.maxRam = Integer.parseInt(VersionSettingUI.this.editRam.getText().toString());
                        VersionSettingUI.this.ramSeekBar.setProgress(Integer.parseInt(VersionSettingUI.this.editRam.getText().toString()));
                    } else {
                        ((VersionSettingUI)VersionSettingUI.this).privateGameSetting.ramSetting.minRam = 0;
                        ((VersionSettingUI)VersionSettingUI.this).privateGameSetting.ramSetting.maxRam = 0;
                        VersionSettingUI.this.ramSeekBar.setProgress(0);
                    }
                    GsonUtils.savePrivateGameSetting(VersionSettingUI.this.privateGameSetting, VersionSettingUI.this.activity.launcherSetting.gameFileDirectory + "/versions/" + VersionSettingUI.this.versionName + "/qcl.cfg");
                }
            }
        });
        this.scaleFactorSeekBar.setOnSeekBarChangeListener((SeekBar.OnSeekBarChangeListener)this);
        this.editScaleFactor.addTextChangedListener(new TextWatcher(){

            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            public void afterTextChanged(Editable s) {
                if (VersionSettingUI.this.privateGameSetting != null) {
                    if (!VersionSettingUI.this.editScaleFactor.getText().toString().equals("")) {
                        ((VersionSettingUI)VersionSettingUI.this).privateGameSetting.scaleFactor = (float)Integer.parseInt(VersionSettingUI.this.editScaleFactor.getText().toString()) / 100.0f;
                        VersionSettingUI.this.scaleFactorSeekBar.setProgress(Integer.parseInt(VersionSettingUI.this.editScaleFactor.getText().toString()) * 10 - 250);
                    } else {
                        ((VersionSettingUI)VersionSettingUI.this).privateGameSetting.scaleFactor = 0.25f;
                        VersionSettingUI.this.scaleFactorSeekBar.setProgress(0);
                    }
                    GsonUtils.savePrivateGameSetting(VersionSettingUI.this.privateGameSetting, VersionSettingUI.this.activity.launcherSetting.gameFileDirectory + "/versions/" + VersionSettingUI.this.versionName + "/qcl.cfg");
                }
            }
        });
        this.javaSetting.post(() -> {
            this.javaSettingHeight = this.javaSetting.getHeight();
            this.javaSetting.setVisibility(8);
        });
        this.gameDirSetting.post(() -> {
            this.gameDirSettingHeight = this.gameDirSetting.getHeight();
            this.gameDirSetting.setVisibility(8);
        });
        this.gameLauncherSetting.post(() -> {
            this.gameLauncherSettingHeight = this.gameLauncherSetting.getHeight();
            this.gameLauncherSetting.setVisibility(8);
        });
    }

    @Override
    @SuppressLint(value={"UseCompatLoadingForDrawables"})
    public void onStart() {
        super.onStart();
        CustomAnimationUtils.showViewFromLeft((View)this.versionSettingUI, this.activity, this.context, false);
        if (this.activity.isLoaded) {
            this.activity.uiManager.gameManagerUI.startGameSetting.setBackground(this.context.getResources().getDrawable(R.drawable.launcher_button_white));
        }
    }

    @Override
    @SuppressLint(value={"UseCompatLoadingForDrawables"})
    public void onStop() {
        super.onStop();
        CustomAnimationUtils.hideViewToLeft((View)this.versionSettingUI, this.activity, this.context, false);
        if (this.activity.isLoaded) {
            this.activity.uiManager.gameManagerUI.startGameSetting.setBackground(this.context.getResources().getDrawable(R.drawable.launcher_button_parent));
        }
    }

    @Override
    @SuppressLint(value={"UseCompatLoadingForDrawables"})
    public void onLoaded() {
        this.activity.uiManager.gameManagerUI.startGameSetting.setBackground(this.context.getResources().getDrawable(R.drawable.launcher_button_white));
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        Uri uri;
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 7300 && data != null && resultCode == -1 && this.privateGameSetting != null) {
            uri = data.getData();
            this.gameDirText.setText((CharSequence)UriUtils.getRealPathFromUri_AboveApi19(this.context, uri));
            this.editGameDir.setText((CharSequence)UriUtils.getRealPathFromUri_AboveApi19(this.context, uri));
            this.privateGameSetting.gameDirSetting.path = UriUtils.getRealPathFromUri_AboveApi19(this.context, uri);
            GsonUtils.savePrivateGameSetting(this.privateGameSetting, this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName + "/qcl.cfg");
        }
        if (requestCode == 7700 && this.controllerManagerDialog != null && data != null) {
            uri = data.getData();
            String pattern = uri.toString();
            this.currentControlPattern.setText((CharSequence)pattern);
            this.privateGameSetting.controlLayout = pattern;
            GsonUtils.savePrivateGameSetting(this.privateGameSetting, this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName + "/qcl.cfg");
            this.controllerManagerDialog.currentPattern = pattern;
            this.controllerManagerDialog.loadList();
        }
        if (requestCode == 3900 && this.controllerManagerDialog != null && data != null) {
            this.controllerManagerDialog.onResult(requestCode, resultCode, data);
        }
        if (requestCode == 8600 && data != null && resultCode == -1) {
            uri = data.getData();
            String path = UriUtils.getRealPathFromUri_AboveApi19(this.context, uri);
            new Thread(() -> {
                FileUtils.copyFile(path, this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName + "/icon.png");
                this.activity.runOnUiThread(() -> this.icon.setBackground(DrawableUtils.getDrawableFromFile(this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName + "/icon.png")));
            }).start();
        }
    }

    /** ★ 1.2.3：是否远古版本（inf-* / a* / b* / c0.* / rd-*），与 PojavLauncher 的注入条件一致 */
    private static boolean isAncientVersion(String id) {
        if (id == null) return false;
        String s = id.toLowerCase();
        // ★ 1.4.0：补上 indev（in-*）与 pre-classic（pc-*）——与 PojavLauncher.getMcArgs 的注入判定保持一致
        // ★★★ 1.6.6 修正：判定改成**精确匹配**，不再用 startsWith("a") / startsWith("b")。
        //
        //   旧写法的问题：`s.startsWith("a")` 会把任何 a 开头的名字都判成远古版
        //   （"abc"、"alpha-test"、甚至玩家自己起的 "abc123"），
        //   startsWith("b") 同理。虽然对官方版本号没造成误判，
        //   但这是靠「命名恰好不会撞」在兜，属于运气而非正确。
        //
        //   口径说明（**远古版 = 1.0 及之前**）：
        //     快照/预发布体系是 1.0 之后才出现的，1.0 的 rc / pre 属于当时正式流程的一部分，
        //     社区归类里一直算远古版 —— 所以 1.0-rc1 / 1.0.0-rc2 标「远古版」是正确的，
        //     b1.9-pre6 同理（Beta 时代的 pre 就是 Beta 的分支）。
        //
        //   ✅ Alpha : a + 数字         （a1.0.10 / a1.2.6）
        //   ✅ Beta  : b + 数字         （b1.7.3 / b1.9-pre6）
        //   ✅ Classic: c + 数字         （c0.30_01c / c0.0.11a）
        //   ✅ Indev : in- 前缀
        //   ✅ Infdev: inf- / inf 前缀
        //   ✅ Pre-classic: rd- / pc- 前缀
        //   ✅ 1.0 及其 rc/pre       （1.0 / 1.0-rc1 / 1.0.0-rc2-2）
        //   ❌ 1.0.1 及以后            （1.0.1 / 1.1 / 1.21.11 / 26.x 都是现代版）
        if (java.util.regex.Pattern.compile("^(a\\d|b\\d|c\\d|in-|inf-|inf|rd-|rd|pc-)").matcher(s).find()) {
            return true;
        }
        // 1.0 及之前的 Release 编号（含 rc / pre）
        //   "1.0" / "1.0-rc1" / "1.0.0-rc2-2" / "1.0样" 都算；"1.0.1" 不算
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("^(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?").matcher(s);
        if (m.find()) {
            try {
                int major = Integer.parseInt(m.group(1));
                int minor = m.group(2) != null ? Integer.parseInt(m.group(2)) : 0;
                int patch = m.group(3) != null ? Integer.parseInt(m.group(3)) : 0;
                // 主版本 0.x 或 1.0.x（patch 必须为 0）→ 远古版
                if (major == 0) {
                    return true;
                }
                if (major == 1 && minor == 0 && patch == 0) {
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }
        // 兜底：名字里明确写了 infdev
        return s.contains("infdev");
    }

    /** ★ 1.2.3：Class 查看器 —— 按模组列出注入的 class，点击可整组删除 */
    private void showClassViewer() {
        try {
            File versionDir = new File(this.activity.launcherSetting.gameFileDirectory
                    + "/versions/" + this.versionName);
            java.util.Map<String, String> registry = ModClassInjector.loadRegistry(versionDir);
            if (registry.isEmpty()) {
                new AlertDialog.Builder(this.context)
                        .setTitle("Class 查看器")
                        .setMessage("这个版本还没有模组往本体 jar 里注入过 class。")
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
                return;
            }
            java.util.Map<String, java.util.List<String>> byMod = new java.util.LinkedHashMap<>();
            for (java.util.Map.Entry<String, String> e : registry.entrySet()) {
                java.util.List<String> list = byMod.get(e.getValue());
                if (list == null) {
                    list = new java.util.ArrayList<>();
                    byMod.put(e.getValue(), list);
                }
                list.add(e.getKey());
            }
            final java.util.List<String> mods = new java.util.ArrayList<>(byMod.keySet());
            final File dir = versionDir;
            String[] items = new String[mods.size()];
            for (int i = 0; i < mods.size(); i++) {
                java.util.List<String> cls = byMod.get(mods.get(i));
                StringBuilder preview = new StringBuilder();
                for (int k = 0; k < Math.min(3, cls.size()); k++) {
                    if (k > 0) {
                        preview.append('\n');
                    }
                    preview.append(cls.get(k));
                }
                if (cls.size() > 3) {
                    preview.append("\n… 共 ").append(cls.size()).append(" 个");
                }
                items[i] = mods.get(i) + "（" + cls.size() + " 个 class）\n" + preview;
            }
            new AlertDialog.Builder(this.context)
                    .setTitle("Class 查看器")
                    .setMessage("这些模组往本体 jar 注入了 class。点某个模组可删除它注入的全部 class：")
                    .setItems(items, (dlg, which) -> {
                        String mod = mods.get(which);
                        new AlertDialog.Builder(this.context)
                                .setTitle("删除确认")
                                .setMessage("把「" + mod + "」注入的所有 class 从本体 jar 里删掉？")
                                .setPositiveButton("删除", (d2, w2) -> {
                                    try {
                                        int n = ModClassInjector.removeClassesOf(dir, mod);
                                        Toast.makeText(this.context,
                                                "已删除 " + n + " 个 class", Toast.LENGTH_LONG).show();
                                    } catch (Exception ex) {
                                        Toast.makeText(this.context,
                                                "删除失败：" + ex.getMessage(), Toast.LENGTH_LONG).show();
                                    }
                                })
                                .setNegativeButton(android.R.string.cancel, null)
                                .show();
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        } catch (Throwable ignored) {
        }
    }

    /** ★ 1.2.3：FCL 同款 —— 版本装了哪个加载器就返回哪个的图标；没装返回 null（回退草方块）
     *  ★ 1.2.5：统一走 ModLoaderDetector.iconRes 单一来源，保证与列表/主界面一致 */
    private Integer loaderIconFor(File versionDir) {
        int li = ModLoaderDetector.iconRes(versionDir);
        return li == 0 ? null : li;
    }

    /** ★ 1.2.3：把内置图标资源写成版本的 icon.png（列表/主界面同步显示） */
    private void saveDrawableAsIcon(int resId) {
        try {
            android.graphics.Bitmap bmp = android.graphics.BitmapFactory
                    .decodeResource(this.activity.getResources(), resId);
            File out = new File(this.activity.launcherSetting.gameFileDirectory
                    + "/versions/" + this.versionName + "/icon.png");
            out.getParentFile().mkdirs();
            java.io.FileOutputStream fos = new java.io.FileOutputStream(out);
            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fos);
            fos.close();
            this.icon.setBackground(DrawableUtils.getDrawableFromFile(out.getAbsolutePath()));
        } catch (Throwable ignored) {
        }
    }

    public void refresh(String versionName) {
        this.versionName = versionName;
        String settingPath = this.activity.launcherSetting.gameFileDirectory + "/versions/" + versionName + "/qcl.cfg";
        if (new File(settingPath).exists() && GsonUtils.getPrivateGameSettingFromFile(settingPath) != null && (GsonUtils.getPrivateGameSettingFromFile((String)settingPath).forceEnable || GsonUtils.getPrivateGameSettingFromFile((String)settingPath).enable)) {
            this.checkIsolateSetting.setChecked(true);
            this.enableSettingLayout();
            this.privateGameSetting = GsonUtils.getPrivateGameSettingFromFile(settingPath);
        } else {
            this.checkIsolateSetting.setChecked(false);
            this.disableSettingLayout();
            this.privateGameSetting = null;
        }
        this.onRefresh();
    }

    private void enableSettingLayout() {
        for (View view : this.getAllChild((ViewGroup)this.isolateSettingLayout)) {
            view.setAlpha(1.0f);
            view.setEnabled(true);
        }
        this.switchToGlobalSetting.setEnabled(false);
        Log.e((String)"enable", (String)"true");
    }

    private void disableSettingLayout() {
        for (View view : this.getAllChild((ViewGroup)this.isolateSettingLayout)) {
            if (!(view instanceof ViewGroup)) {
                view.setAlpha(0.4f);
            }
            view.setEnabled(false);
        }
        this.switchToGlobalSetting.setEnabled(true);
        Log.e((String)"disable", (String)"true");
    }

    @SuppressLint(value={"SetTextI18n", "UseCompatLoadingForDrawables"})
    private void onRefresh() {
        if (new File(this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName + "/icon.png").exists()) {
            this.icon.setBackground(DrawableUtils.getDrawableFromFile(this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName + "/icon.png"));
        } else {
            String v = null;
            for (GameListBean bean : this.activity.uiManager.versionListUI.gameList) {
                if (!bean.name.equals(this.versionName)) continue;
                v = bean.version;
                break;
            }
            Integer li = loaderIconFor(new File(this.activity.launcherSetting.gameFileDirectory
                    + "/versions/" + this.versionName));
            // ★★★ 1.5.0：**远古版本 / 归档版本统一用原石立方体图标**（用户指定）。
            //   判定复用本类已有的 isAncientVersion（与 ModLoaderDetector.isLegacyVersion 同口径）。
            int fallbackIcon = isAncientVersion(this.versionName)
                    ? R.drawable.ic_cobble : R.drawable.ic_grass;
            this.icon.setBackground(this.context.getDrawable(li != null ? li : fallbackIcon));
        }
        PrivateGameSetting setting = this.privateGameSetting == null ? this.activity.privateGameSetting : this.privateGameSetting;
        // ★ 1.2.3：远古版本自动预填 JVM 参数到「版本设置 → Java/虚拟机」框里（玩家可随意改）。
        //   只在这个版本自己的配置（qcl.cfg）里改，不动全局。
        try {
            if (isAncientVersion(versionName) && this.privateGameSetting != null
                    && !this.privateGameSetting.legacyJvmArgsFilled
                    && (this.privateGameSetting.extraJavaFlags == null
                        || this.privateGameSetting.extraJavaFlags.isEmpty())) {
                this.privateGameSetting.extraJavaFlags = "-Dhttp.proxyHost=betacraft.uk -Djava.util.Arrays.useLegacyMergeSort=true";
                // ★ 只填一次：标记写进 qcl.cfg，之后玩家手动删掉也不会再自动补回来
                this.privateGameSetting.legacyJvmArgsFilled = true;
                GsonUtils.savePrivateGameSetting(this.privateGameSetting,
                        this.activity.launcherSetting.gameFileDirectory + "/versions/"
                                + this.versionName + "/qcl.cfg");
            }
        } catch (Throwable ignored) {
        }
        this.checkAutoRam.setChecked(setting.ramSetting.autoRam);
        this.ramProgressBar.setProgress(MemoryUtils.getTotalDeviceMemory(this.context) - MemoryUtils.getFreeDeviceMemory(this.context));
        this.ramSeekBar.setProgress(setting.ramSetting.minRam);
        this.editRam.setText((CharSequence)(setting.ramSetting.minRam + ""));
        this.usedRamText.setText((CharSequence)(this.context.getString(R.string.game_setting_ui_used_ram).replace("%s", Float.toString((float)Math.round((float)(MemoryUtils.getTotalDeviceMemory(this.context) - MemoryUtils.getFreeDeviceMemory(this.context)) / 1024.0f * 10.0f) / 10.0f)) + " / " + (float)Math.round((float)MemoryUtils.getTotalDeviceMemory(this.context) / 1024.0f * 10.0f) / 10.0f + " GB"));
        this.actualRamText.setText((CharSequence)(this.context.getString(R.string.game_setting_ui_min_distribution).replace("%s", Float.toString((float)Math.round((float)setting.ramSetting.minRam / 1024.0f * 10.0f) / 10.0f)) + " / " + this.context.getString(R.string.game_setting_ui_actual_distribution).replace("%s", Float.toString((float)Math.round((float)setting.ramSetting.minRam / 1024.0f * 10.0f) / 10.0f))));
        this.scaleFactorSeekBar.setProgress((int)(setting.scaleFactor * 1000.0f) - 250);
        this.editScaleFactor.setText((CharSequence)((int)(setting.scaleFactor * 100.0f) + ""));
        this.checkLog.setChecked(setting.log);
        this.notCheckGameFile.setChecked(setting.notCheckMinecraft);
        this.notCheckForge.setChecked(setting.notCheckForge);
        this.notCheckJVM.setChecked(setting.notCheckJvm);
        this.checkTouchInjector.setChecked(setting.touchInjector);
        // ★ 2026-10-11：回填「使用系统 Vulkan 驱动」的当前状态
        if (this.switchVulkanDriverSystem != null) {
            boolean vkSys = false;
            try {
                if (setting.pojavLauncherSetting != null) {
                    vkSys = setting.pojavLauncherSetting.vulkanDriverSystem;
                }
            } catch (Throwable ignored) {
            }
            this.switchVulkanDriverSystem.setChecked(vkSys);
        }
        this.editGameDir.setText((CharSequence)setting.gameDirSetting.path);
        this.editServer.setText((CharSequence)setting.server);
        this.editJVMArgs.setText((CharSequence)setting.extraJavaFlags);
        // ★ 1.4.0：远古版本的兼容 JVM 参数由启动器在启动时自动注入（PojavLauncher.getMcArgs），
        //   玩家没自定义参数时在此给出提示，避免「参数框是空的 = 没注入」的误解。
        try {
            this.editJVMArgs.setHint(R.string.game_setting_ui_jvm_setting_arg_hint);
            if (isAncientVersion(this.versionName)
                    && (setting.extraJavaFlags == null || setting.extraJavaFlags.trim().isEmpty())) {
                this.editJVMArgs.setHint("已自动注入远古版本兼容参数：-Dhttp.proxyHost=betacraft.uk -Djava.util.Arrays.useLegacyMergeSort=true");
            }
        } catch (Throwable ignored) {
        }
        this.currentControlPattern.setText((CharSequence)setting.controlLayout);
        if (setting.javaSetting.autoSelect) {
            this.javaPathText.setText((CharSequence)this.context.getString(R.string.game_setting_ui_java_path_auto));
            this.checkJavaAuto.setChecked(true);
            this.checkJava8.setChecked(false);
            this.checkJava17.setChecked(false);
            this.checkJava21.setChecked(false);
            this.checkJava25.setChecked(false);
        } else {
            if (setting.javaSetting.name.equals("default")) {
                this.javaPathText.setText((CharSequence)(AppManifest.JAVA_DIR + "/default"));
                this.checkJavaAuto.setChecked(false);
                this.checkJava8.setChecked(true);
                this.checkJava17.setChecked(false);
                this.checkJava21.setChecked(false);
                this.checkJava25.setChecked(false);
            }
            if (setting.javaSetting.name.equals("JRE17")) {
                this.javaPathText.setText((CharSequence)(AppManifest.JAVA_DIR + "/JRE17"));
                this.checkJavaAuto.setChecked(false);
                this.checkJava8.setChecked(false);
                this.checkJava17.setChecked(true);
                this.checkJava21.setChecked(false);
                this.checkJava25.setChecked(false);
            }
            if (setting.javaSetting.name.equals("JRE21")) {
                this.javaPathText.setText((CharSequence)(AppManifest.JAVA_DIR + "/JRE21"));
                this.checkJavaAuto.setChecked(false);
                this.checkJava8.setChecked(false);
                this.checkJava17.setChecked(false);
                this.checkJava21.setChecked(true);
                this.checkJava25.setChecked(false);
            }
            if (setting.javaSetting.name.equals("JRE25")) {
                this.javaPathText.setText((CharSequence)(AppManifest.JAVA_DIR + "/JRE25"));
                this.checkJavaAuto.setChecked(false);
                this.checkJava8.setChecked(false);
                this.checkJava17.setChecked(false);
                this.checkJava21.setChecked(false);
                this.checkJava25.setChecked(true);
            }
        }
        if (setting.gameDirSetting.type == 0) {
            this.editGameDir.setEnabled(false);
            this.selectGameDir.setEnabled(false);
            this.gameDirText.setText((CharSequence)this.activity.launcherSetting.gameFileDirectory);
            this.checkGameDirDefault.setChecked(true);
            this.checkGameDirIsolate.setChecked(false);
            this.checkGameDirCustom.setChecked(false);
        } else if (setting.gameDirSetting.type == 1) {
            this.editGameDir.setEnabled(false);
            this.selectGameDir.setEnabled(false);
            this.gameDirText.setText((CharSequence)(this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName));
            this.checkGameDirDefault.setChecked(false);
            this.checkGameDirIsolate.setChecked(true);
            this.checkGameDirCustom.setChecked(false);
        } else {
            this.editGameDir.setEnabled(true);
            this.selectGameDir.setEnabled(true);
            this.gameDirText.setText((CharSequence)setting.gameDirSetting.path);
            this.checkGameDirDefault.setChecked(false);
            this.checkGameDirIsolate.setChecked(false);
            this.checkGameDirCustom.setChecked(true);
        }
        // ★★★ 1.1.1：Boat 后端已删除，只有 Pojav 一种后端
        this.launchByPojav.setChecked(true);
        this.currentLauncher.setText(this.context.getText(R.string.game_setting_ui_game_launcher_pojav));
        // ★ 1.4.9：渲染器显示统一交给 refreshRendererText() —— 它按「本页版本 qcl.cfg 优先、
        //   否则回落全局」的规则取值，和实际启动时的取值路径完全一致。
        //   原来这里直接读 setting.pojavLauncherSetting.renderer：
        //     · 未开独立设置时 setting 来自全局，读的其实是全局值（看不出"这版本没配过"）；
        //     · 独立设置开着时 setting 是本页 qcl.cfg，但对不上 RendererPicker 切换后的新值
        //       （因为切换时写的是另一个 versionPath）。
        if (this.currentPojavRenderer != null) {
            if (setting != null && setting.pojavLauncherSetting != null) {
                this.currentPojavRenderer.setText((CharSequence)
                        com.qcl.launcher.launcher.launch.RendererPicker
                                .displayNameOf(setting.pojavLauncherSetting.renderer));
            } else {
                refreshRendererText();
            }
        }
    }

    private ArrayList<View> getAllChild(ViewGroup viewGroup) {
        ArrayList<View> list = new ArrayList<View>();
        for (int i = 0; i < viewGroup.getChildCount(); ++i) {
            if (viewGroup.getChildAt(i) instanceof ViewGroup) {
                list.addAll(this.getAllChild((ViewGroup)viewGroup.getChildAt(i)));
            }
            list.add(viewGroup.getChildAt(i));
        }
        return list;
    }

    @SuppressLint(value={"SetTextI18n", "UseCompatLoadingForDrawables"})
    public void onClick(View v) {
        Intent intent;
        if (v == this.editVersionIcon) {
            // ★ 1.2.3：图标选择器 —— 内置一批 + 自定义图片，两种方式并存
            new com.qcl.launcher.launcher.dialogs.IconPickerDialog(this.context,
                    new com.qcl.launcher.launcher.dialogs.IconPickerDialog.Listener() {
                        @Override
                        public void onBuiltinPicked(int res) {
                            saveDrawableAsIcon(res);
                        }

                        @Override
                        public void onCustomRequested() {
                            Intent it = new Intent(VersionSettingUI.this.context, FileChooser.class);
                            it.putExtra("SELECTION_MODE", Constants.SELECTION_MODES.SINGLE_SELECTION.ordinal());
                            it.putExtra("ALLOWED_FILE_EXTENSIONS", "png;jpg");
                            it.putExtra("INITIAL_DIRECTORY", Environment.getExternalStorageDirectory().getAbsolutePath());
                            VersionSettingUI.this.activity.startActivityForResult(it, 8600);
                        }
                    }).show();
        }
        if (v == this.deleteVersionIcon) {
            if (new File(this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName + "/icon.png").exists()) {
                new File(this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName + "/icon.png").delete();
            }
            String ve = null;
            for (GameListBean bean : this.activity.uiManager.versionListUI.gameList) {
                if (!bean.name.equals(this.versionName)) continue;
                ve = bean.version;
                break;
            }
            Integer li = loaderIconFor(new File(this.activity.launcherSetting.gameFileDirectory
                    + "/versions/" + this.versionName));
            // ★★★ 1.5.0：**远古版本 / 归档版本统一用原石立方体图标**（用户指定）。
            //   判定复用本类已有的 isAncientVersion（与 ModLoaderDetector.isLegacyVersion 同口径）。
            int fallbackIcon = isAncientVersion(this.versionName)
                    ? R.drawable.ic_cobble : R.drawable.ic_grass;
            this.icon.setBackground(this.context.getDrawable(li != null ? li : fallbackIcon));
        }
        if (v == this.switchToGlobalSetting) {
            this.activity.uiManager.switchMainUI(this.activity.uiManager.settingUI);
            this.activity.uiManager.settingUI.settingUIManager.switchSettingUIs(this.activity.uiManager.settingUI.settingUIManager.universalGameSettingUI);
        }
        if (v == this.showJavaSetting || v == this.showJava) {
            HiddenAnimationUtils.newInstance(this.context, (View)this.javaSetting, (View)this.showJava, this.javaSettingHeight).toggle();
        }
        if (v == this.showGameDirSetting || v == this.showGameDir) {
            HiddenAnimationUtils.newInstance(this.context, (View)this.gameDirSetting, (View)this.showGameDir, this.gameDirSettingHeight).toggle();
        }
        if (v == this.showGameLauncherSetting || v == this.showGameLauncher) {
            HiddenAnimationUtils.newInstance(this.context, (View)this.gameLauncherSetting, (View)this.showGameLauncher, this.gameLauncherSettingHeight).toggle();
        }
        if (v == this.showPojavRendererSetting && this.showPojavRendererSetting != null) {
            this.showFullRendererDialog();
        }
        if (v == this.checkJavaAuto && this.privateGameSetting != null) {
            this.javaPathText.setText((CharSequence)this.context.getString(R.string.game_setting_ui_java_path_auto));
            this.checkJava8.setChecked(false);
            this.checkJava17.setChecked(false);
            this.checkJava21.setChecked(false);
            this.checkJava25.setChecked(false);
            this.privateGameSetting.javaSetting.autoSelect = true;
            GsonUtils.savePrivateGameSetting(this.privateGameSetting, this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName + "/qcl.cfg");
        }
        if (v == this.checkJava8 && this.privateGameSetting != null) {
            this.javaPathText.setText((CharSequence)(AppManifest.JAVA_DIR + "/default"));
            this.checkJavaAuto.setChecked(false);
            this.checkJava17.setChecked(false);
            this.checkJava21.setChecked(false);
            this.checkJava25.setChecked(false);
            this.privateGameSetting.javaSetting.autoSelect = false;
            this.privateGameSetting.javaSetting.name = "default";
            GsonUtils.savePrivateGameSetting(this.privateGameSetting, this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName + "/qcl.cfg");
        }
        if (v == this.checkJava17 && this.privateGameSetting != null) {
            this.javaPathText.setText((CharSequence)(AppManifest.JAVA_DIR + "/JRE17"));
            this.checkJavaAuto.setChecked(false);
            this.checkJava8.setChecked(false);
            this.checkJava21.setChecked(false);
            this.checkJava25.setChecked(false);
            this.privateGameSetting.javaSetting.autoSelect = false;
            this.privateGameSetting.javaSetting.name = "JRE17";
            GsonUtils.savePrivateGameSetting(this.privateGameSetting, this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName + "/qcl.cfg");
        }
        if (v == this.checkJava21 && this.privateGameSetting != null) {
            this.javaPathText.setText((CharSequence)(AppManifest.JAVA_DIR + "/JRE21"));
            this.checkJavaAuto.setChecked(false);
            this.checkJava8.setChecked(false);
            this.checkJava17.setChecked(false);
            this.checkJava25.setChecked(false);
            this.privateGameSetting.javaSetting.autoSelect = false;
            this.privateGameSetting.javaSetting.name = "JRE21";
            GsonUtils.savePrivateGameSetting(this.privateGameSetting, this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName + "/qcl.cfg");
        }
        if (v == this.checkJava25 && this.privateGameSetting != null) {
            this.javaPathText.setText((CharSequence)(AppManifest.JAVA_DIR + "/JRE25"));
            this.checkJavaAuto.setChecked(false);
            this.checkJava8.setChecked(false);
            this.checkJava17.setChecked(false);
            this.checkJava21.setChecked(false);
            this.privateGameSetting.javaSetting.autoSelect = false;
            this.privateGameSetting.javaSetting.name = "JRE25";
            GsonUtils.savePrivateGameSetting(this.privateGameSetting, this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName + "/qcl.cfg");
        }
        if (v == this.checkGameDirDefault && this.privateGameSetting != null) {
            this.editGameDir.setEnabled(false);
            this.selectGameDir.setEnabled(false);
            this.gameDirText.setText((CharSequence)this.activity.launcherSetting.gameFileDirectory);
            this.checkGameDirIsolate.setChecked(false);
            this.checkGameDirCustom.setChecked(false);
            this.privateGameSetting.gameDirSetting.type = 0;
            GsonUtils.savePrivateGameSetting(this.privateGameSetting, this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName + "/qcl.cfg");
        }
        if (v == this.checkGameDirIsolate && this.privateGameSetting != null) {
            this.editGameDir.setEnabled(false);
            this.selectGameDir.setEnabled(false);
            this.gameDirText.setText((CharSequence)(this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName));
            this.checkGameDirDefault.setChecked(false);
            this.checkGameDirCustom.setChecked(false);
            this.privateGameSetting.gameDirSetting.type = 1;
            GsonUtils.savePrivateGameSetting(this.privateGameSetting, this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName + "/qcl.cfg");
        }
        if (v == this.checkGameDirCustom && this.privateGameSetting != null) {
            this.editGameDir.setEnabled(true);
            this.selectGameDir.setEnabled(true);
            this.gameDirText.setText((CharSequence)this.privateGameSetting.gameDirSetting.path);
            this.checkGameDirDefault.setChecked(false);
            this.checkGameDirIsolate.setChecked(false);
            this.privateGameSetting.gameDirSetting.type = 2;
            GsonUtils.savePrivateGameSetting(this.privateGameSetting, this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName + "/qcl.cfg");
        }
        if (v == this.selectGameDir && this.privateGameSetting != null) {
            intent = new Intent(this.context, FolderChooser.class);
            intent.putExtra("SELECTION_MODE", Constants.SELECTION_MODES.SINGLE_SELECTION.ordinal());
            intent.putExtra("INITIAL_DIRECTORY", new File(AppManifest.DEFAULT_GAME_DIR).getAbsolutePath());
            this.activity.startActivityForResult(intent, 7300);
        }
        if (v == this.launchByPojav && this.privateGameSetting != null) {
            this.privateGameSetting.pojavLauncherSetting.enable = true;
            GsonUtils.savePrivateGameSetting(this.privateGameSetting, this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName + "/qcl.cfg");
            this.currentLauncher.setText(this.context.getText(R.string.game_setting_ui_game_launcher_pojav));
        }
        if (v == this.manageController && this.privateGameSetting != null) {
            this.controllerManagerDialog = new ControllerManagerDialog(this.context, this.activity, this.activity.launcherSetting.fullscreen, this.privateGameSetting.controlLayout, new ControllerManagerDialog.OnPatternChangeListener(){

                @Override
                public void onPatternChange(String pattern) {
                    VersionSettingUI.this.currentControlPattern.setText((CharSequence)pattern);
                    ((VersionSettingUI)VersionSettingUI.this).privateGameSetting.controlLayout = pattern;
                    GsonUtils.savePrivateGameSetting(VersionSettingUI.this.privateGameSetting, VersionSettingUI.this.activity.launcherSetting.gameFileDirectory + "/versions/" + VersionSettingUI.this.versionName + "/qcl.cfg");
                }
            }, true);
            this.controllerManagerDialog.show();
        }
    }

    public void onCheckedChanged(CompoundButton compoundButton, boolean b) {
        if (compoundButton == this.checkIsolateSetting) {
            String settingPath = this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName + "/qcl.cfg";
            Log.e((String)"privateSettingPath", (String)settingPath);
            if (b) {
                this.enableSettingLayout();
                if (!new File(settingPath).exists() || GsonUtils.getPrivateGameSettingFromFile(settingPath) == null) {
                    try {
                        this.privateGameSetting = (PrivateGameSetting)this.activity.privateGameSetting.clone();
                    }
                    catch (CloneNotSupportedException e) {
                        e.printStackTrace();
                    }
                } else {
                    Log.e((String)"setting", (String)"exist");
                    this.privateGameSetting = GsonUtils.getPrivateGameSettingFromFile(settingPath);
                }
                this.privateGameSetting.enable = true;
                GsonUtils.savePrivateGameSetting(this.privateGameSetting, settingPath);
            } else {
                this.disableSettingLayout();
                if (new File(settingPath).exists() && GsonUtils.getPrivateGameSettingFromFile(settingPath) != null) {
                    this.privateGameSetting.enable = false;
                    try {
                        GsonUtils.savePrivateGameSetting((PrivateGameSetting)this.privateGameSetting.clone(), settingPath);
                    }
                    catch (CloneNotSupportedException e) {
                        e.printStackTrace();
                    }
                }
                this.privateGameSetting = null;
            }
            this.onRefresh();
        } else {
            if (compoundButton == this.checkAutoRam && this.privateGameSetting != null) {
                this.privateGameSetting.ramSetting.autoRam = b;
            }
            if (compoundButton == this.checkLog && this.privateGameSetting != null) {
                this.privateGameSetting.log = b;
            }
            if (compoundButton == this.notCheckGameFile && this.privateGameSetting != null) {
                this.privateGameSetting.notCheckMinecraft = b;
            }
            if (compoundButton == this.notCheckForge && this.privateGameSetting != null) {
                this.privateGameSetting.notCheckForge = b;
            }
            if (compoundButton == this.notCheckJVM && this.privateGameSetting != null) {
                this.privateGameSetting.notCheckJvm = b;
            }
            if (compoundButton == this.checkTouchInjector && this.privateGameSetting != null) {
                this.privateGameSetting.touchInjector = b;
            }
            // ★ 2026-10-11：使用系统 Vulkan 驱动（存进本版本的 qcl.cfg）
            if (compoundButton == this.switchVulkanDriverSystem && this.privateGameSetting != null) {
                try {
                    if (this.privateGameSetting.pojavLauncherSetting == null) {
                        this.privateGameSetting.pojavLauncherSetting =
                                new com.qcl.launcher.launcher.setting.game.child.PojavLauncherSetting(
                                        true,
                                        com.qcl.launcher.launcher.launch.RendererCompat.defaultRendererId(),
                                        "default");
                    }
                    this.privateGameSetting.pojavLauncherSetting.vulkanDriverSystem = b;
                } catch (Throwable ignored) {
                }
            }
            GsonUtils.savePrivateGameSetting(this.privateGameSetting, this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName + "/qcl.cfg");
        }
    }

    @SuppressLint(value={"SetTextI18n"})
    public void onProgressChanged(SeekBar seekBar, int i, boolean b) {
        if (seekBar == this.ramSeekBar && b && this.privateGameSetting != null) {
            this.privateGameSetting.ramSetting.minRam = i;
            this.privateGameSetting.ramSetting.maxRam = i;
            this.editRam.setText((CharSequence)(i + ""));
        }
        if (seekBar == this.scaleFactorSeekBar && b && this.privateGameSetting != null) {
            this.privateGameSetting.scaleFactor = ((float)i + 250.0f) / 1000.0f;
            this.editScaleFactor.setText((CharSequence)(i / 10 + 25 + ""));
        }
        GsonUtils.savePrivateGameSetting(this.privateGameSetting, this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName + "/qcl.cfg");
    }

    public void onStartTrackingTouch(SeekBar seekBar) {
    }

    public void onStopTrackingTouch(SeekBar seekBar) {
    }

    /** ★ 当前正在编辑的版本目录绝对路径（本页所有读写都以它为准，不是全局当前版本）。 */
    private String editingVersionPath() {
        if (this.versionName == null || this.versionName.isEmpty()) {
            return null;
        }
        return this.activity.launcherSetting.gameFileDirectory + "/versions/" + this.versionName;
    }

    private void showFullRendererDialog() {
        // ★★★ 1.1.3：统一走 RendererPicker —— 与「长按启动按钮」用的是同一个选择器。
        //   原先这里是**自己另拼一份 label**，只有「支持 ≤ x.x」与「⚠不支持当前版本」，
        //   缺少 RendererPicker 才有的「★推荐」「⚠缺少库文件（需自行导入）」以及 mg（MobileGlues）
        //   的安装/放置指引 → 玩家在设置页看到的列表"不齐"。
        //   现在三处入口（主界面长按启动按钮 / 版本设置 / 通用游戏设置）共用同一套列表与提示。
        //
        // ★★★ 1.4.9 修复「渲染器没有按版本独立」——本页是**版本独立设置页**，却传了
        //   全局当前版本（publicGameSetting.currentVersion）当 versionPath。两个后果：
        //     ① 列表标题/「⚠不支持当前版本」是按**别的版本**判断的，与本页编辑的版本无关；
        //     ② 更严重：RendererPicker.apply() 依据 versionPath 决定写 qcl.cfg 还是写全局 json。
        //        传错版本 → 切换被写到**全局**，本页版本实际用的还是旧渲染器，
        //        玩家看到「切了但进游戏没变」，也就是"渲染器没隔开"。
        //   现在一律用「本页正在编辑的版本目录」，与本页其它设置（JVM 参数 / 内存 / 游戏目录）
        //   保存到同一个 qcl.cfg 的行为保持一致。
        //   刷新显示时也必须重新从 qcl.cfg 读，不能读全局对象，否则界面显示的仍是全局值。
        final String vPath = editingVersionPath();
        if (vPath == null) {
            android.widget.Toast.makeText((android.content.Context) this.activity,
                    (CharSequence) "未选中版本，无法切换渲染器",
                    (int) android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            com.qcl.launcher.launcher.launch.RendererPicker.show(this.activity,
                    this.activity.privateGameSetting,
                    vPath,
                    () -> refreshRendererText());
        }
        catch (Throwable e) {
            android.widget.Toast.makeText((android.content.Context) this.activity,
                    (CharSequence) ("打开渲染器选择失败: " + e.getMessage()),
                    (int) android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    /** ★ 从「本页版本的 qcl.cfg（未开独立设置则回落全局）」读出实际生效的渲染器并显示。 */
    private void refreshRendererText() {
        if (this.currentPojavRenderer == null) {
            return;
        }
        String vPath = editingVersionPath();
        String id = com.qcl.launcher.launcher.launch.RendererPicker
                .currentRendererOf(this.activity.privateGameSetting, vPath);
        if (id == null || id.isEmpty()) {
            id = com.qcl.launcher.launcher.launch.RendererCompat.defaultRendererId();
        }
        this.currentPojavRenderer.setText((CharSequence)
                com.qcl.launcher.launcher.launch.RendererPicker.displayNameOf(id));
    }

    // ★★★ 1.4.9：删除旧的 applyRenderer(String)。
//   它无任何调用者（死代码），而且实现是**错的** —— 恒定写全局 private_game_setting.json，
//   正是"渲染器切了但这个版本没生效"的来源之一。现在统一由 RendererPicker.show() +
//   RendererPicker.apply() 处理（apply 会按 versionPath 决定写 qcl.cfg 还是写全局）。
}

