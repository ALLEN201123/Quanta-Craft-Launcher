/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  android.annotation.SuppressLint
 *  android.app.Activity
 *  android.app.Dialog
 *  android.content.Context
 *  android.content.Intent
 *  android.os.Process
 *  android.view.View
 *  android.view.View$OnClickListener
 *  android.view.ViewGroup
 *  android.widget.AdapterView
 *  android.widget.AdapterView$OnItemSelectedListener
 *  android.widget.ArrayAdapter
 *  android.widget.Button
 *  android.widget.CompoundButton
 *  android.widget.CompoundButton$OnCheckedChangeListener
 *  android.widget.FrameLayout
 *  android.widget.SeekBar
 *  android.widget.SeekBar$OnSeekBarChangeListener
 *  android.widget.Spinner
 *  android.widget.SpinnerAdapter
 *  android.widget.TextView
 *  android.widget.Toast
 *  androidx.appcompat.app.AlertDialog
 *  androidx.appcompat.app.AlertDialog$Builder
 *  androidx.appcompat.app.AppCompatActivity
 *  androidx.appcompat.widget.SwitchCompat
 *  com.google.gson.Gson
 */
package com.qcl.launcher.control;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.os.Process;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.SpinnerAdapter;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import com.google.gson.Gson;
import com.qcl.launcher.control.LwjglCharSender;
import com.qcl.launcher.control.MKManager;
import com.qcl.launcher.control.ViewManager;
import com.qcl.launcher.control.bean.BaseButtonInfo;
import com.qcl.launcher.control.bean.BaseRockerViewInfo;
import com.qcl.launcher.control.bean.button.ButtonStyle;
import com.qcl.launcher.control.view.LayoutPanel;
import com.qcl.launcher.control.view.TouchCharInput;
import com.qcl.launcher.launcher.dialogs.control.AddViewDialog;
import com.qcl.launcher.launcher.dialogs.control.ChildManagerDialog;
import com.qcl.launcher.launcher.dialogs.control.CreateButtonStyleDialog;
import com.qcl.launcher.launcher.dialogs.control.CreateControlPatternDialog;
import com.qcl.launcher.launcher.dialogs.control.EditControlPatternDialog;
import com.qcl.launcher.launcher.launch.LaunchLogWindow;
import com.qcl.launcher.launcher.list.local.controller.ChildLayout;
import com.qcl.launcher.launcher.list.local.controller.ControlPattern;
import com.qcl.launcher.launcher.setting.InitializeSetting;
import com.qcl.launcher.launcher.setting.SettingUtils;
import com.qcl.launcher.launcher.setting.game.GameMenuSetting;
import com.qcl.launcher.launcher.terracotta.MultiplayerDialogHelper;
import com.qcl.launcher.manifest.AppManifest;
import com.qcl.launcher.utils.file.AssetsUtils;
import com.qcl.launcher.utils.file.FileStringUtils;
import com.qcl.launcher.utils.file.FileUtils;
import java.util.ArrayList;

import com.qcl.launcher.R;
public class MenuHelper
implements CompoundButton.OnCheckedChangeListener,
View.OnClickListener,
AdapterView.OnItemSelectedListener,
SeekBar.OnSeekBarChangeListener {
    public Context context;
    public AppCompatActivity activity;
    public boolean fullscreen;
    public String gameDir;
    public FrameLayout drawerLayout;
    public View gameMenuContainer;
    public LayoutPanel baseLayout;
    public int launcher;
    public float scaleFactor;
    public int screenWidth;
    public int screenHeight;
    public GameMenuSetting gameMenuSetting;
    public TouchCharInput touchCharInput;
    public SwitchCompat switchMenuFloat;
    public SwitchCompat switchMenuView;
    public SwitchCompat switchMenuSlide;
    public SwitchCompat switchFloatMovable;
    public SwitchCompat switchLaunchLog;
    public SwitchCompat switchAdvanceInput;
    public SwitchCompat switchTouch;
    public SwitchCompat switchMousePatch;
    public SwitchCompat switchSensor;
    public SwitchCompat switchHalfScreen;
    public Spinner spinnerTouchMode;
    public Spinner spinnerMouseMode;
    public TextView sensitivityText;
    public SeekBar sensitivitySeekbar;
    public TextView mouseSpeedText;
    public SeekBar mouseSpeedSeekbar;
    public TextView mouseSizeText;
    public SeekBar mouseSizeSeekbar;
    public SwitchCompat switchHideUI;
    public Button openHin2nMenu;
    public Button forceExit;
    public Spinner patternSpinner;
    public SwitchCompat editModeSwitch;
    public SwitchCompat showOutlineSwitch;

    // ★ 1.6.6：游戏内菜单外观控件（颜色预设 / 不透明度 / 圆角）。
    //   这几个 id 在 activity_control_pattern.xml 里是新增的，
    //   初始化时用 findViewById 逐个取并判空，缺了也不会让设置页崩。
    public View[] panelColorButtons;
    public SeekBar panelOpacitySeek;
    public SeekBar panelCornerSeek;
    public TextView panelOpacityValue;
    public TextView panelCornerValue;
    public TextView panelColorPreview;
    public Button editInfo;
    public Button manageChild;
    public Spinner childSpinner;
    public Button addView;
    public Button createPattern;
    public Button createButtonStyle;
    public ArrayList<ControlPattern> patternList;
    public ControlPattern currentPattern;
    public String initialPattern;
    public String currentChild;
    public boolean editMode;
    public boolean showOutline;
    public boolean enableNameEditor;
    public ArrayList<String> childLayoutList;
    public ArrayAdapter<String> childAdapter;
    public int gameCursorMode = 0;
    public ViewManager viewManager;
    public MKManager mkManager;
    public boolean enterLock;
    public float cursorX;
    public float cursorY;
    public float pointerX;
    public float pointerY;
    public float currentX;
    public float currentY;

    public MenuHelper(Context context, AppCompatActivity activity, boolean fullscreen, String gameDir, FrameLayout drawerLayout, final LayoutPanel baseLayout, final boolean editMode, final String currentPattern, int launcher, float scaleFactor) {
        this.context = context;
        this.activity = activity;
        this.fullscreen = fullscreen;
        this.gameDir = gameDir;
        this.drawerLayout = drawerLayout;
        this.baseLayout = baseLayout;
        this.editMode = editMode;
        this.showOutline = false;
        this.enableNameEditor = editMode;
        this.launcher = launcher;
        this.scaleFactor = scaleFactor;
        this.patternList = SettingUtils.getControlPatternList();
        if (this.patternList.size() == 0) {
            InitializeSetting.initializeControlPattern((Activity)activity, new AssetsUtils.FileOperateCallback(){

                @Override
                public void onSuccess() {
                    MenuHelper.this.patternList = SettingUtils.getControlPatternList();
                    MenuHelper.this.preInit(baseLayout, editMode, currentPattern);
                }

                @Override
                public void onFailed(String error) {
                }
            });
        } else {
            this.preInit(baseLayout, editMode, currentPattern);
        }
    }

    public void enableCursor() {
        this.gameCursorMode = 0;
        if (this.viewManager != null) {
            this.viewManager.enableCursor();
        }
        if (this.mkManager != null) {
            this.mkManager.enableCursor();
        }
    }

    public void disableCursor() {
        this.gameCursorMode = 1;
        // ★★★★★ 2026-10-15 修「打开背包 → 关闭背包 → 点左键/右键 → 视角大偏移」。
        //
        //   用户实测原话：「打开背包，随便点右键或者左键，还是会大偏移」
        //   「我现在随便点左键，它都会大偏移，根本就不用动的」
        //
        //   ★ 根因：**`pointerX/pointerY` 与游戏内光标位置不是同一个坐标系里的值**。
        //     <pre>
        //       转视角时： pointerX += 每帧位移     → 一路累加到很大（例如 5000），
        //                                          且**从来没有被重置过**
        //       关背包时： MC 把光标**归中**到窗口中心 (1340, 630)
        //       点击时：   sendMouseKeycode 把 pointerX 派生的 mouseX 作为
        //                 **绝对位置**送给游戏 ⇒ 游戏看到「光标从 630 瞬移到 5000」
        //                 ⇒ 相邻帧位置差巨大 ⇒ **视角大偏移**
        //     </pre>
        //     ⇒ 偏移**完全来自点击事件**（不用动手指也会偏），因为点击是"投绝对坐标"的时机。
        //
        //   ★ 为什么之前几次都没修好：
        //     · 我只改 `CallbackBridge.mouseX`（没改 `pointerX`）→ 移动路径与点击路径仍不一致；
        //     · 我改成 `relative=true` / `(0,0)` → 语义错，按钮点不中或偏移更大。
        //     ⇒ 正确做法是**把三个值一起对齐到"游戏内光标真正所在的位置"**：
        //       `pointerX/pointerY`（转视角基准）、`currentX/currentY`、`cursorX/cursorY`、
        //       以及 `CallbackBridge.mouseX/mouseY`（点击基准）—— 全部设成**窗口中心**，
        //       也就是 MC 归中后的真实光标位置。
        //
        //   ★ 与 1.4.3 那次修复的关系：
        //     1.4.3 反对的是「**把中心推给游戏**」（`InputBridge.setPointer(中心)`），
        //     因为那会制造一次「按钮位置 → 中心」的人为位移。
        //     ⇒ 这里**只改内部基准值，不调用 `InputBridge.setPointer`**，
        //       绝不主动把中心推给游戏；下一次滑动/点击时自然从中心出发，差值为 0。
        if (this.viewManager != null && this.viewManager.screenWidth > 0) {
            float cx = this.viewManager.screenWidth * 0.5f;
            float cy = this.viewManager.screenHeight * 0.5f;
            this.pointerX = cx;
            this.pointerY = cy;
            this.currentX = cx;
            this.currentY = cy;
            this.cursorX = cx;
            this.cursorY = cy;
            try {
                org.lwjgl.glfw.CallbackBridge.mouseX = cx;
                org.lwjgl.glfw.CallbackBridge.mouseY = cy;
            } catch (Throwable ignored) {
            }
        }
        if (this.viewManager != null) {
            this.viewManager.disableCursor();
        }
        if (this.mkManager != null) {
            this.mkManager.disableCursor();
        }
    }

    public void preInit(LayoutPanel baseLayout, boolean editMode, String currentPattern) {
        for (ControlPattern controlPattern : this.patternList) {
            if (!controlPattern.name.equals(currentPattern)) continue;
            this.currentPattern = controlPattern;
        }
        if (this.currentPattern == null && !this.patternList.isEmpty()) {
            this.currentPattern = this.patternList.get(0);
            currentPattern = this.currentPattern.name;
        }
        if (this.currentPattern == null) {
            this.currentPattern = new ControlPattern(currentPattern == null ? "Default" : currentPattern, "Rod123456 (bilibili UID 550905358)", "1.1", "QCL \u9ed8\u8ba4\u63a7\u952e\u5e03\u5c40 \u00b7 Quanta Craft Launcher", 1);
        }
        ArrayList<ChildLayout> childList = SettingUtils.getChildList(currentPattern);
        String defaultChild = null;
        if (childList.size() > 0) {
            defaultChild = childList.get(0).name;
            for (ChildLayout childLayout : childList) {
                if ("game_layout".equals(childLayout.name)) {
                    defaultChild = childLayout.name;
                    break;
                }
            }
        }
        String string2 = this.currentChild = defaultChild;
        if (this.launcher == 0) {
            baseLayout.showBackground();
        }
        this.gameMenuSetting = GameMenuSetting.getGameMenuSetting();
        this.init();
    }

    @SuppressLint(value={"SetTextI18n"})
    public void init() {
        this.touchCharInput = (TouchCharInput)this.activity.findViewById(R.id.input_scanner);
        this.touchCharInput.setCharacterSender(this, new LwjglCharSender());
        this.gameMenuContainer = this.activity.findViewById(R.id.game_menu_container);
        this.switchMenuFloat = (SwitchCompat)this.activity.findViewById(R.id.switch_float_button);
        this.switchMenuView = (SwitchCompat)this.activity.findViewById(R.id.switch_bar);
        this.switchMenuSlide = (SwitchCompat)this.activity.findViewById(R.id.switch_gesture);
        this.switchFloatMovable = (SwitchCompat)this.activity.findViewById(R.id.switch_float_movable);
        this.switchLaunchLog = (SwitchCompat)this.activity.findViewById(R.id.switch_launch_log);
        this.switchAdvanceInput = (SwitchCompat)this.activity.findViewById(R.id.switch_advance_input);
        this.switchTouch = (SwitchCompat)this.activity.findViewById(R.id.switch_touch);
        this.switchMousePatch = (SwitchCompat)this.activity.findViewById(R.id.switch_mouse_patch);
        this.switchSensor = (SwitchCompat)this.activity.findViewById(R.id.switch_control_sensor);
        this.switchHalfScreen = (SwitchCompat)this.activity.findViewById(R.id.switch_half_screen);
        this.spinnerTouchMode = (Spinner)this.activity.findViewById(R.id.spinner_touch_mode);
        this.spinnerMouseMode = (Spinner)this.activity.findViewById(R.id.spinner_mouse_mode);
        this.sensitivityText = (TextView)this.activity.findViewById(R.id.sensitivity_text);
        this.sensitivitySeekbar = (SeekBar)this.activity.findViewById(R.id.sensor_sensitivity);
        this.mouseSpeedText = (TextView)this.activity.findViewById(R.id.mouse_speed_text);
        this.mouseSpeedSeekbar = (SeekBar)this.activity.findViewById(R.id.mouse_speed);
        this.mouseSizeText = (TextView)this.activity.findViewById(R.id.mouse_size_text);
        this.mouseSizeSeekbar = (SeekBar)this.activity.findViewById(R.id.mouse_size);
        this.switchHideUI = (SwitchCompat)this.activity.findViewById(R.id.switch_hide_ui);
        this.openHin2nMenu = (Button)this.activity.findViewById(R.id.open_hin2n_menu);
        this.forceExit = (Button)this.activity.findViewById(R.id.force_exit);
        this.switchMenuFloat.setChecked(this.gameMenuSetting.menuFloatSetting.enable);
        this.switchMenuView.setChecked(false);
        this.switchMenuSlide.setChecked(this.gameMenuSetting.menuSlideSetting);
        this.switchFloatMovable.setChecked(this.gameMenuSetting.menuFloatSetting.movable);

        // ★★★ 1.1.4：持续性能模式开关（点一下开 / 点一下关，默认开 = 自动开启）。
        //   等价于 vivo/iQOO「游戏魔盒」的性能优化（照搬 FCL 的 PERFORMANCE_MODE：
        //   activity.getWindow().setSustainedPerformanceMode(...)）。
        //   用 SharedPreferences 单独存，避免动 GameMenuSetting 的构造参数。
        try {
            final android.content.SharedPreferences qclPerfSp = this.context.getSharedPreferences("qcl_perf", 0);
            final boolean qclPerfOn = qclPerfSp.getBoolean("performanceMode", true);
            final SwitchCompat qclPerfSwitch = (SwitchCompat) this.activity.findViewById(R.id.switch_performance);
            if (qclPerfSwitch != null) {
                qclPerfSwitch.setChecked(qclPerfOn);
                qclPerfSwitch.setOnCheckedChangeListener((cb, checked) -> {
                    qclPerfSp.edit().putBoolean("performanceMode", checked).apply();
                    try {
                        if (android.os.Build.VERSION.SDK_INT >= 24) {
                            this.activity.getWindow().setSustainedPerformanceMode(checked);
                        }
                    }
                    catch (Throwable ignored) {
                    }
                });
            }
        }
        catch (Throwable ignored) {
        }
        this.switchLaunchLog.setChecked(!this.gameMenuSetting.hideLaunchLog);
        this.switchLaunchLog.setOnCheckedChangeListener((CompoundButton.OnCheckedChangeListener)this);
        this.switchAdvanceInput.setChecked(this.gameMenuSetting.advanceInput);
        this.switchTouch.setChecked(this.gameMenuSetting.enableTouch);
        this.switchMousePatch.setChecked(this.gameMenuSetting.mousePatch);
        this.switchSensor.setChecked(this.gameMenuSetting.enableSensor);
        this.switchHalfScreen.setChecked(this.gameMenuSetting.disableHalfScreen);
        this.switchHideUI.setChecked(this.gameMenuSetting.hideUI);
        this.switchMenuFloat.setOnCheckedChangeListener((CompoundButton.OnCheckedChangeListener)this);
        this.switchMenuView.setOnCheckedChangeListener((CompoundButton.OnCheckedChangeListener)this);
        this.switchMenuSlide.setOnCheckedChangeListener((CompoundButton.OnCheckedChangeListener)this);
        this.switchFloatMovable.setOnCheckedChangeListener((CompoundButton.OnCheckedChangeListener)this);
        this.switchAdvanceInput.setOnCheckedChangeListener((CompoundButton.OnCheckedChangeListener)this);
        this.switchTouch.setOnCheckedChangeListener((CompoundButton.OnCheckedChangeListener)this);
        this.switchMousePatch.setOnCheckedChangeListener((CompoundButton.OnCheckedChangeListener)this);
        this.switchSensor.setOnCheckedChangeListener((CompoundButton.OnCheckedChangeListener)this);
        this.switchHalfScreen.setOnCheckedChangeListener((CompoundButton.OnCheckedChangeListener)this);
        this.switchHideUI.setOnCheckedChangeListener((CompoundButton.OnCheckedChangeListener)this);
        this.openHin2nMenu.setOnClickListener((View.OnClickListener)this);
        this.forceExit.setOnClickListener((View.OnClickListener)this);
        ArrayList<String> touchModes = new ArrayList<String>();
        touchModes.add(this.context.getString(R.string.drawer_game_menu_control_touch_mode_create));
        touchModes.add(this.context.getString(R.string.drawer_game_menu_control_touch_mode_attack));
        ArrayAdapter touchModeAdapter = new ArrayAdapter(this.context, R.layout.item_spinner_drop_down_small, touchModes);
        this.spinnerTouchMode.setAdapter((SpinnerAdapter)touchModeAdapter);
        this.spinnerTouchMode.setSelection(this.gameMenuSetting.touchMode);
        this.spinnerTouchMode.setOnItemSelectedListener((AdapterView.OnItemSelectedListener)this);
        ArrayList<String> mouseModes = new ArrayList<String>();
        mouseModes.add(this.context.getString(R.string.drawer_game_menu_control_mouse_mode_click));
        mouseModes.add(this.context.getString(R.string.drawer_game_menu_control_mouse_mode_slide));
        ArrayAdapter mouseModeAdapter = new ArrayAdapter(this.context, R.layout.item_spinner_drop_down_small, mouseModes);
        this.spinnerMouseMode.setAdapter((SpinnerAdapter)mouseModeAdapter);
        this.spinnerMouseMode.setSelection(this.gameMenuSetting.mouseMode);
        this.spinnerMouseMode.setOnItemSelectedListener((AdapterView.OnItemSelectedListener)this);
        this.patternSpinner = (Spinner)this.activity.findViewById(R.id.current_pattern_spinner);
        this.editModeSwitch = (SwitchCompat)this.activity.findViewById(R.id.switch_edit_mode);
        this.showOutlineSwitch = (SwitchCompat)this.activity.findViewById(R.id.switch_show_outline);
        this.editInfo = (Button)this.activity.findViewById(R.id.edit_pattern_info);
        this.manageChild = (Button)this.activity.findViewById(R.id.manage_child_layout);
        this.childSpinner = (Spinner)this.activity.findViewById(R.id.current_child_spinner);
        this.addView = (Button)this.activity.findViewById(R.id.add_view);
        this.createPattern = (Button)this.activity.findViewById(R.id.create_pattern);
        this.createButtonStyle = (Button)this.activity.findViewById(R.id.create_button_style);
        this.sensitivityText.setText((CharSequence)Integer.toString(this.gameMenuSetting.sensitivity));
        this.sensitivitySeekbar.setProgress(this.gameMenuSetting.sensitivity);
        this.sensitivitySeekbar.setOnSeekBarChangeListener((SeekBar.OnSeekBarChangeListener)this);
        this.mouseSpeedText.setText((CharSequence)Float.toString(this.gameMenuSetting.mouseSpeed * 100.0f));
        this.mouseSpeedSeekbar.setProgress((int)(this.gameMenuSetting.mouseSpeed * 100.0f));
        this.mouseSpeedSeekbar.setOnSeekBarChangeListener((SeekBar.OnSeekBarChangeListener)this);
        this.mouseSizeText.setText((CharSequence)Integer.toString(this.gameMenuSetting.mouseSize));
        this.mouseSizeSeekbar.setProgress(this.gameMenuSetting.mouseSize);
        this.mouseSizeSeekbar.setOnSeekBarChangeListener((SeekBar.OnSeekBarChangeListener)this);
        ArrayList<String> patterns = new ArrayList<String>();
        for (ControlPattern controlPattern : this.patternList) {
            patterns.add(controlPattern.name);
        }
        ArrayAdapter patternAdapter = new ArrayAdapter(this.context, R.layout.item_spinner_drop_down_small, patterns);
        this.patternSpinner.setAdapter((SpinnerAdapter)patternAdapter);
        this.patternSpinner.setSelection(patternAdapter.getPosition((Object)this.currentPattern.name));
        ArrayList<ChildLayout> list = SettingUtils.getChildList(this.currentPattern.name);
        this.childLayoutList = new ArrayList();
        for (ChildLayout childLayout : list) {
            this.childLayoutList.add(childLayout.name);
        }
        this.childAdapter = new ArrayAdapter<String>(this.context, R.layout.item_spinner_drop_down_small, this.childLayoutList);
        this.childSpinner.setAdapter(this.childAdapter);
        if (this.editMode) {
            this.editInfo.setEnabled(true);
            this.manageChild.setEnabled(true);
            this.childSpinner.setEnabled(true);
            this.addView.setEnabled(true);
            this.createPattern.setEnabled(true);
            this.createButtonStyle.setEnabled(true);
        } else {
            this.editInfo.setEnabled(false);
            this.manageChild.setEnabled(false);
            this.childSpinner.setEnabled(false);
            this.addView.setEnabled(false);
            this.createPattern.setEnabled(false);
            this.createButtonStyle.setEnabled(false);
        }
        this.editModeSwitch.setChecked(this.editMode);
        int childIndex = this.childAdapter.getPosition(this.currentChild);
        this.childSpinner.setSelection(childIndex >= 0 ? childIndex : 0);
        this.patternSpinner.setOnItemSelectedListener((AdapterView.OnItemSelectedListener)this);
        this.editModeSwitch.setOnCheckedChangeListener((CompoundButton.OnCheckedChangeListener)this);
        this.showOutlineSwitch.setOnCheckedChangeListener((CompoundButton.OnCheckedChangeListener)this);

        // ★ 1.6.6：菜单外观控件初始化。用 findViewById 逐个取并判空 ——
        //   万一布局被别的分支覆盖、缺这些 id，也不能让整个设置页崩掉。
        this.panelOpacitySeek = (SeekBar) this.activity.findViewById(R.id.seek_panel_opacity);
        this.panelCornerSeek = (SeekBar) this.activity.findViewById(R.id.seek_panel_corner);
        this.panelOpacityValue = (TextView) this.activity.findViewById(R.id.tv_panel_opacity_value);
        this.panelCornerValue = (TextView) this.activity.findViewById(R.id.tv_panel_corner_value);
        this.panelColorPreview = (TextView) this.activity.findViewById(R.id.tv_panel_color_preview);
        this.panelColorButtons = new android.view.View[]{
                this.activity.findViewById(R.id.btn_panel_color_1),
                this.activity.findViewById(R.id.btn_panel_color_2),
                this.activity.findViewById(R.id.btn_panel_color_3),
                this.activity.findViewById(R.id.btn_panel_color_4),
                this.activity.findViewById(R.id.btn_panel_color_5),
                this.activity.findViewById(R.id.btn_panel_color_6)
        };
        setUpMenuAppearanceControls();
        this.editInfo.setOnClickListener((View.OnClickListener)this);
        this.manageChild.setOnClickListener((View.OnClickListener)this);
        this.childSpinner.setOnItemSelectedListener((AdapterView.OnItemSelectedListener)this);
        this.addView.setOnClickListener((View.OnClickListener)this);
        this.createPattern.setOnClickListener((View.OnClickListener)this);
        this.createButtonStyle.setOnClickListener((View.OnClickListener)this);
        this.baseLayout.post(() -> {
            this.screenWidth = this.baseLayout.getWidth();
            this.screenHeight = this.baseLayout.getHeight();
            this.viewManager = new ViewManager(this.context, (Activity)this.activity, this, this.baseLayout, this.launcher);
            this.mkManager = new MKManager(this);
            this.checkOpenMenuSetting();
        });
    }

    // ★★★ 1.1.4：修复"点悬浮窗外面关掉后、悬浮球这次点击又把它打开"的问题。
    //   机制：点外面 → LayoutPanel 的 ACTION_DOWN 触发 onOutsideTouched→hideGameMenu（先关）；
    //   而 MenuFloat 的 ACTION_UP 判定为"点击"→ onClick→toggleGameMenu（又把菜单打开）。
    //   记录"被外部关闭"的时间戳，toggleGameMenu 在极短时间内不再重复打开。
    private long qclLastOutsideCloseTime = 0;

    public void toggleGameMenu() {
        if (this.gameMenuContainer == null) {
            return;
        }
        boolean show = this.gameMenuContainer.getVisibility() != 0;
        if (show && System.currentTimeMillis() - this.qclLastOutsideCloseTime < 300) {
            return; // 刚被"点外面"关掉，忽略悬浮球这次点击，避免"关掉又打开"
        }
        this.gameMenuContainer.setVisibility(show ? 0 : 8);
        this.setGameMenuOutsideCloseEnabled(show);
    }

    public void setGameMenuOutsideCloseEnabled(boolean enabled) {
        if (this.baseLayout == null) {
            return;
        }
        if (enabled) {
            this.baseLayout.setMenuPanel(this.gameMenuContainer);
            this.baseLayout.setOutsideCloseListener(this::hideGameMenuFromOutside);
            this.baseLayout.setMenuOutsideCloseEnabled(true);
        } else {
            this.baseLayout.setMenuOutsideCloseEnabled(false);
        }
    }

    public void hideGameMenu() {
        if (this.gameMenuContainer == null) {
            return;
        }
        if (this.gameMenuContainer.getVisibility() != 0) {
            return;
        }
        this.gameMenuContainer.setVisibility(8);
        this.setGameMenuOutsideCloseEnabled(false);
    }

    /** 被「点击外部」关闭：记录时间戳，供 toggleGameMenu 防抖（见 qclLastOutsideCloseTime 注释）。 */
    public void hideGameMenuFromOutside() {
        this.qclLastOutsideCloseTime = System.currentTimeMillis();
        this.hideGameMenu();
    }

    private void checkOpenMenuSetting() {
        if (!(this.gameMenuSetting.menuFloatSetting.enable || this.gameMenuSetting.menuViewSetting.enable || this.gameMenuSetting.menuSlideSetting)) {
            this.switchMenuFloat.setChecked(true);
        }
    }

    public void refreshChildSpinner() {
        ArrayList<ChildLayout> list = SettingUtils.getChildList(this.currentPattern.name);
        this.childLayoutList = new ArrayList();
        for (ChildLayout childLayout : list) {
            this.childLayoutList.add(childLayout.name);
        }
        this.childAdapter = new ArrayAdapter<String>(this.context, R.layout.item_spinner_drop_down_small, this.childLayoutList);
        this.childSpinner.setAdapter(this.childAdapter);
        if (this.childLayoutList.size() == 0) {
            this.currentChild = null;
        } else if (this.childLayoutList.contains(this.currentChild)) {
            this.childSpinner.setSelection(this.childAdapter.getPosition(this.currentChild));
        } else {
            this.childSpinner.setSelection(0);
            this.currentChild = this.childLayoutList.get(0);
        }
        this.viewManager.refreshLayout(this.currentPattern.name, this.currentChild, this.editMode);
    }

    public void onActivityResult(int requestCode, int resultCode, Intent data) {
    }

    public void onCheckedChanged(CompoundButton compoundButton, boolean b) {
        if (compoundButton == this.switchMenuFloat) {
            this.gameMenuSetting.menuFloatSetting.enable = b;
            if (b) {
                this.baseLayout.addView(this.viewManager.menuFloat);
            } else {
                this.baseLayout.removeView(this.viewManager.menuFloat);
            }
            this.checkOpenMenuSetting();
            GameMenuSetting.saveGameMenuSetting(this.gameMenuSetting);
        }
        if (compoundButton == this.switchMenuView) {
            // ★★★ 1.1.4：侧边栏已移除（用户指令）。强制关闭，不再启用侧边栏。
            this.gameMenuSetting.menuViewSetting.enable = false;
            this.switchMenuView.setChecked(false);
            if (this.viewManager.menuView != null && this.viewManager.menuView.getParent() != null) {
                this.baseLayout.removeView(this.viewManager.menuView);
            }
            this.checkOpenMenuSetting();
            GameMenuSetting.saveGameMenuSetting(this.gameMenuSetting);
        }
        if (compoundButton == this.switchMenuSlide) {
            this.gameMenuSetting.menuSlideSetting = b;
            this.checkOpenMenuSetting();
            GameMenuSetting.saveGameMenuSetting(this.gameMenuSetting);
        }
        if (compoundButton == this.switchLaunchLog) {
            this.gameMenuSetting.hideLaunchLog = !b;
            GameMenuSetting.saveGameMenuSetting(this.gameMenuSetting);
            if (b) {
                LaunchLogWindow.showFor((Activity)this.activity, (ViewGroup)this.drawerLayout);
            } else {
                LaunchLogWindow.closeCurrentIfAny();
            }
        }
        if (compoundButton == this.switchFloatMovable) {
            this.gameMenuSetting.menuFloatSetting.movable = b;
            GameMenuSetting.saveGameMenuSetting(this.gameMenuSetting);
        }
        if (compoundButton == this.switchAdvanceInput) {
            this.gameMenuSetting.advanceInput = b;
            GameMenuSetting.saveGameMenuSetting(this.gameMenuSetting);
        }
        if (compoundButton == this.switchTouch) {
            this.gameMenuSetting.enableTouch = b;
            GameMenuSetting.saveGameMenuSetting(this.gameMenuSetting);
        }
        if (compoundButton == this.switchMousePatch) {
            this.gameMenuSetting.mousePatch = b;
            GameMenuSetting.saveGameMenuSetting(this.gameMenuSetting);
        }
        if (compoundButton == this.switchSensor) {
            this.gameMenuSetting.enableSensor = b;
            GameMenuSetting.saveGameMenuSetting(this.gameMenuSetting);
            if (this.viewManager != null) {
                this.viewManager.setSensorEnable(b);
            }
        }
        if (compoundButton == this.switchHalfScreen) {
            this.gameMenuSetting.disableHalfScreen = b;
            GameMenuSetting.saveGameMenuSetting(this.gameMenuSetting);
        }
        if (compoundButton == this.switchHideUI) {
            this.gameMenuSetting.hideUI = b;
            GameMenuSetting.saveGameMenuSetting(this.gameMenuSetting);
            this.viewManager.hideUI(b);
        }
        if (compoundButton == this.editModeSwitch) {
            this.editMode = b;
            if (b) {
                this.editInfo.setEnabled(true);
                this.manageChild.setEnabled(true);
                this.childSpinner.setEnabled(true);
                this.addView.setEnabled(true);
                this.createPattern.setEnabled(true);
                this.createButtonStyle.setEnabled(true);
            } else {
                this.editInfo.setEnabled(false);
                this.manageChild.setEnabled(false);
                this.childSpinner.setEnabled(false);
                this.addView.setEnabled(false);
                this.createPattern.setEnabled(false);
                this.createButtonStyle.setEnabled(false);
            }
            this.viewManager.refreshLayout(this.currentPattern.name, this.currentChild, b);
        }
        if (compoundButton == this.showOutlineSwitch) {
            this.showOutline = b;
            if (this.viewManager != null) {
                this.viewManager.refreshViews();
            }
        }
    }

    private void showMultiplayerMenu() {
        MultiplayerDialogHelper.showInGame((Activity)this.activity, this.context);
    }

    // ==================== ★ 1.6.6：游戏内菜单外观 ====================

    /** 预设色板（ARGB）。与布局里的 6 个色块一一对应。 */
    private static final int[] MENU_COLOR_PRESETS = {
            0xB31E2126, 0xCC3A3F47, 0xB35B8DEF,
            0xB33ECF8E, 0xB3F0B429, 0xCCFFFFFF
    };


    // ==================== ★ 1.6.6：游戏内「菜单面板」外观 ====================
    //
    //   区分两块，别混：
    //     · 悬浮窗 MenuFloat —— 保持原样（透明底 + 深灰圆环），玩家熟悉的样子不动。
    //     · 菜单面板 game_menu_panel —— 点开悬浮窗后那块大面板。
    //       它原来固定用 @drawable/game_float_window（#CCE9E9E9 浅灰白、80% 不透明），
    //       跟 QCL 全站深色半透明风格完全不是一套，看着像塑料。
    //       这里改成按 MenuAppearanceSetting.panelColor 动态生成背景。

    /** 按当前设置刷新菜单面板的背景。 */
    private void applyMenuPanelAppearance() {
        if (this.activity == null || this.gameMenuSetting == null
                || this.gameMenuSetting.menuAppearance == null) {
            return;
        }
        final com.qcl.launcher.launcher.setting.game.child.MenuAppearanceSetting ap =
                this.gameMenuSetting.menuAppearance;

        final android.view.View panel = this.activity.findViewById(R.id.game_menu_panel);
        if (panel == null) {
            return;
        }

        final android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        bg.setColor(ap.effectivePanelColor());
        final float radius = com.qcl.launcher.utils.convert.ConvertUtils
                .dip2px(this.context, ap.panelCornerDp);
        bg.setCornerRadius(radius);
        if (ap.panelStrokeWidthDp > 0) {
            bg.setStroke(com.qcl.launcher.utils.convert.ConvertUtils
                    .dip2px(this.context, ap.panelStrokeWidthDp), ap.panelStrokeColor);
        }
        panel.setBackground(bg);
    }

    /**
     * ★ 1.6.6：把外观控件接上。
     *
     * <p>改动立刻写进 {@code GameMenuSetting.menuAppearance} 并落盘，
     * 同时通知已存在的 {@code MenuFloat} 重绘 —— 玩家在游戏里打开设置、
     * 调完颜色关掉面板，菜单就是新颜色，不用重启游戏。
     */
    private void setUpMenuAppearanceControls() {
        if (this.gameMenuSetting == null || this.gameMenuSetting.menuAppearance == null) {
            return;
        }
        final com.qcl.launcher.launcher.setting.game.child.MenuAppearanceSetting ap =
                this.gameMenuSetting.menuAppearance;

        // ★ 先把面板背景按当前设置刷一遍（悬浮窗保持原样，不动）
        applyMenuPanelAppearance();

        // ---- 颜色预设 ----
        if (this.panelColorButtons != null) {
            for (int i = 0; i < this.panelColorButtons.length; i++) {
                final int idx = i;
                final android.view.View b = this.panelColorButtons[i];
                if (b == null) {
                    continue;
                }
                b.setOnClickListener(new android.view.View.OnClickListener() {
                    @Override
                    public void onClick(android.view.View v) {
                        applyPanelColor(MENU_COLOR_PRESETS[idx]);
                    }
                });
            }
        }

        // ---- 不透明度 ----
        if (this.panelOpacitySeek != null) {
            final int alphaPct = Math.round(((ap.panelColor >>> 24) & 0xFF) * 100f / 255f);
            this.panelOpacitySeek.setProgress(alphaPct);
            if (this.panelOpacityValue != null) {
                this.panelOpacityValue.setText(alphaPct + "%");
            }
            this.panelOpacitySeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                    if (panelOpacityValue != null) {
                        panelOpacityValue.setText(progress + "%");
                    }
                    if (!fromUser) {
                        return;
                    }
                    final int a = Math.max(0x66, Math.round(progress * 255f / 100f));
                    final int cur = gameMenuSetting.menuAppearance.panelColor;
                    gameMenuSetting.menuAppearance.panelColor = (a << 24) | (cur & 0x00FFFFFF);
                    persistAndRefreshAppearance();
                }

                @Override
                public void onStartTrackingTouch(SeekBar sb) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar sb) {
                }
            });
        }

        // ---- 圆角 ----
        if (this.panelCornerSeek != null) {
            this.panelCornerSeek.setProgress(ap.panelCornerDp);
            if (this.panelCornerValue != null) {
                this.panelCornerValue.setText(ap.panelCornerDp + "dp");
            }
            this.panelCornerSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                    if (panelCornerValue != null) {
                        panelCornerValue.setText(progress + "dp");
                    }
                    if (!fromUser) {
                        return;
                    }
                    gameMenuSetting.menuAppearance.panelCornerDp = progress;
                    persistAndRefreshAppearance();
                }

                @Override
                public void onStartTrackingTouch(SeekBar sb) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar sb) {
                }
            });
        }

        updatePanelColorPreview();
    }

    /** 选一个预设色给**菜单面板**：保留当前不透明度，只换色相。 */
    private void applyPanelColor(int preset) {
        final com.qcl.launcher.launcher.setting.game.child.MenuAppearanceSetting ap =
                this.gameMenuSetting.menuAppearance;
        if (ap == null) {
            return;
        }
        int alpha = (ap.panelColor >>> 24) & 0xFF;
        if (alpha < 0x66) {
            alpha = 0xE6;      // 之前太透（或未设）就用一个能看清字的默认
        }
        ap.panelColor = (alpha << 24) | (preset & 0x00FFFFFF);
        persistAndRefreshAppearance();
    }

    /** 落盘 + 重绘已有的 MenuFloat / MenuView。 */
    private void persistAndRefreshAppearance() {
        try {
            com.qcl.launcher.launcher.setting.game.GameMenuSetting
                    .saveGameMenuSetting(this.gameMenuSetting);
        } catch (Throwable ignored) {
        }
        // ★ 注意：**悬浮窗（MenuFloat）保持原样** —— 透明底 + 深灰圆环，
        //   那是玩家熟悉的样子，这次不动它。这里只刷菜单面板。
        applyMenuPanelAppearance();
        updatePanelColorPreview();
    }

    /** 色块预览的色点跟着当前主色走。 */
    private void updatePanelColorPreview() {
        if (this.panelColorPreview == null || this.gameMenuSetting == null
                || this.gameMenuSetting.menuAppearance == null) {
            return;
        }
        this.panelColorPreview.setTextColor(this.gameMenuSetting.menuAppearance.menuColor);
    }


    public void onClick(View view) {
        Dialog dialog;
        if (view == this.openHin2nMenu) {
            this.showMultiplayerMenu();
        }
        if (view == this.forceExit) {
            AlertDialog.Builder builder = new AlertDialog.Builder(this.context);
            builder.setTitle((CharSequence)this.context.getString(R.string.dialog_force_exit_title));
            builder.setMessage((CharSequence)this.context.getString(R.string.dialog_force_exit_message));
            builder.setPositiveButton((CharSequence)this.context.getString(R.string.dialog_force_exit_positive), (dialogInterface, i) -> Process.killProcess((int)Process.myPid()));
            builder.setNegativeButton((CharSequence)this.context.getString(R.string.dialog_force_exit_negative), (dialogInterface, i) -> {});
            AlertDialog dialog2 = builder.create();
            dialog2.show();
        }
        if (view == this.editInfo) {
            dialog = new EditControlPatternDialog(this.context, (Activity)this.activity, this.enableNameEditor, new EditControlPatternDialog.OnPatternInfoChangeListener(){

                @Override
                public void OnInfoChange(ControlPattern controlPattern) {
                    if (MenuHelper.this.currentPattern.name.equals(MenuHelper.this.initialPattern)) {
                        MenuHelper.this.initialPattern = controlPattern.name;
                    }
                    FileUtils.rename(AppManifest.CONTROLLER_DIR + "/" + MenuHelper.this.currentPattern.name, controlPattern.name);
                    Gson gson = new Gson();
                    String string2 = gson.toJson((Object)controlPattern);
                    FileStringUtils.writeFile(AppManifest.CONTROLLER_DIR + "/" + controlPattern.name + "/info.json", string2);
                    for (ChildLayout childLayout : SettingUtils.getChildList(controlPattern.name)) {
                        for (BaseButtonInfo baseButtonInfo : childLayout.baseButtonList) {
                            baseButtonInfo.pattern = controlPattern.name;
                        }
                        for (BaseRockerViewInfo baseRockerViewInfo : childLayout.baseRockerViewList) {
                            baseRockerViewInfo.pattern = controlPattern.name;
                        }
                        ChildLayout.saveChildLayout(controlPattern.name, childLayout);
                    }
                    MenuHelper.this.patternList = SettingUtils.getControlPatternList();
                    MenuHelper.this.currentPattern = controlPattern;
                    ArrayList<String> patterns = new ArrayList<String>();
                    for (ControlPattern pattern : MenuHelper.this.patternList) {
                        patterns.add(pattern.name);
                    }
                    ArrayAdapter arrayAdapter = new ArrayAdapter(MenuHelper.this.context, R.layout.item_spinner_drop_down_small, patterns);
                    MenuHelper.this.patternSpinner.setAdapter((SpinnerAdapter)arrayAdapter);
                    MenuHelper.this.patternSpinner.setSelection(arrayAdapter.getPosition((Object)MenuHelper.this.currentPattern.name));
                }
            }, this.currentPattern);
            dialog.show();
        }
        if (view == this.manageChild) {
            dialog = new ChildManagerDialog(this.context, this, this.currentPattern);
            dialog.show();
        }
        if (view == this.createPattern) {
            dialog = new CreateControlPatternDialog(this.context, (Activity)this.activity, new CreateControlPatternDialog.OnPatternCreateListener(){

                @Override
                public void OnPatternCreate(ControlPattern controlPattern) {
                    FileUtils.createDirectory(AppManifest.CONTROLLER_DIR + "/" + controlPattern.name);
                    Gson gson = new Gson();
                    String string2 = gson.toJson((Object)controlPattern);
                    FileStringUtils.writeFile(AppManifest.CONTROLLER_DIR + "/" + controlPattern.name + "/info.json", string2);
                }
            });
            dialog.show();
        }
        if (view == this.createButtonStyle) {
            dialog = new CreateButtonStyleDialog(this.context, SettingUtils.getButtonStyleList(), new CreateButtonStyleDialog.OnButtonStyleCreateListener(){

                @Override
                public void onButtonStyleCreate(ButtonStyle buttonStyle) {
                    ArrayList<ButtonStyle> styles = SettingUtils.getButtonStyleList();
                    styles.add(buttonStyle);
                    SettingUtils.saveButtonStyle(styles);
                }
            });
            dialog.show();
        }
        if (view == this.addView) {
            if (this.currentChild == null) {
                Toast.makeText((Context)this.context, (CharSequence)this.context.getString(R.string.drawer_custom_menu_warn), (int)0).show();
            } else {
                dialog = new AddViewDialog(this.context, this.currentPattern.name, this.currentChild, this.screenWidth, this.screenHeight, new AddViewDialog.OnViewCreateListener(){

                    @Override
                    public void onButtonCreate(BaseButtonInfo baseButtonInfo) {
                        MenuHelper.this.viewManager.addButton(baseButtonInfo, 0);
                    }

                    @Override
                    public void onRockerCreate(BaseRockerViewInfo baseRockerViewInfo) {
                        MenuHelper.this.viewManager.addRocker(baseRockerViewInfo, 0);
                    }
                }, this.fullscreen);
                dialog.show();
            }
        }
    }

    public void onItemSelected(AdapterView<?> adapterView, View view, int i, long l) {
        if (adapterView == this.spinnerTouchMode) {
            this.gameMenuSetting.touchMode = i;
            GameMenuSetting.saveGameMenuSetting(this.gameMenuSetting);
        }
        if (adapterView == this.spinnerMouseMode) {
            this.gameMenuSetting.mouseMode = i;
            GameMenuSetting.saveGameMenuSetting(this.gameMenuSetting);
        }
        if (adapterView == this.patternSpinner) {
            String str = (String)this.patternSpinner.getItemAtPosition(i);
            for (ControlPattern controlPattern : this.patternList) {
                if (!controlPattern.name.equals(str)) continue;
                this.currentPattern = controlPattern;
                break;
            }
            this.refreshChildSpinner();
        }
        if (adapterView == this.childSpinner) {
            this.currentChild = (String)this.childSpinner.getItemAtPosition(i);
            if (this.editMode) {
                this.viewManager.refreshLayout(this.currentPattern.name, (String)this.childSpinner.getItemAtPosition(i), true);
            }
        }
    }

    public void onNothingSelected(AdapterView<?> adapterView) {
    }

    @SuppressLint(value={"SetTextI18n"})
    public void onProgressChanged(SeekBar seekBar, int i, boolean b) {
        if (seekBar == this.sensitivitySeekbar) {
            this.gameMenuSetting.sensitivity = i;
            this.sensitivityText.setText((CharSequence)Integer.toString(i));
        }
        if (seekBar == this.mouseSpeedSeekbar) {
            this.gameMenuSetting.mouseSpeed = (float)i / 100.0f;
            this.mouseSpeedText.setText((CharSequence)Integer.toString(i));
        }
        if (seekBar == this.mouseSizeSeekbar) {
            this.gameMenuSetting.mouseSize = i;
            this.mouseSizeText.setText((CharSequence)Integer.toString(i));
        }
        GameMenuSetting.saveGameMenuSetting(this.gameMenuSetting);
    }

    public void onStartTrackingTouch(SeekBar seekBar) {
    }

    public void onStopTrackingTouch(SeekBar seekBar) {
    }
}

