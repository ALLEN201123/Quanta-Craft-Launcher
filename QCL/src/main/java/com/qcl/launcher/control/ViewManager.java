package com.qcl.launcher.control;

import android.app.Activity;
import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.View;
import com.qcl.launcher.control.bean.BaseButtonInfo;
import com.qcl.launcher.control.bean.BaseRockerViewInfo;
import com.qcl.launcher.control.view.BaseButton;
import com.qcl.launcher.control.view.BaseRockerView;
import com.qcl.launcher.control.view.LayoutPanel;
import com.qcl.launcher.control.view.MenuFloat;
import com.qcl.launcher.control.view.MenuView;
import com.qcl.launcher.control.view.TouchPad;
import com.qcl.launcher.launcher.list.local.controller.ChildLayout;
import com.qcl.launcher.launcher.setting.SettingUtils;
import com.qcl.launcher.launcher.setting.game.GameMenuSetting;
import java.util.ArrayList;
import java.util.Iterator;
import org.lwjgl.glfw.CallbackBridge;

/* loaded from: classes2.dex */
public class ViewManager implements SensorEventListener {
    public static final float NS2S = 1.0E-9f;
    public Activity activity;
    public Context context;
    public int launcher;
    public LayoutPanel layoutPanel;
    public MenuFloat menuFloat;
    public MenuHelper menuHelper;
    public MenuView menuView;
    public int screenHeight;
    public int screenWidth;
    public Sensor sensor;
    public SensorManager sensorManager;
    private long lastSensorNanos;
    public TouchPad touchPad;

    @Override // android.hardware.SensorEventListener
    public void onAccuracyChanged(Sensor sensor, int i) {
    }

    public ViewManager(Context context, Activity activity, MenuHelper menuHelper, LayoutPanel layoutPanel, int i) {
        this.context = context;
        this.activity = activity;
        this.menuHelper = menuHelper;
        this.layoutPanel = layoutPanel;
        // Let the pad, rocker and custom buttons receive their own DOWN/UP.
        layoutPanel.setMotionEventSplittingEnabled(true);
        this.launcher = i;
        this.screenWidth = layoutPanel.getWidth();
        this.screenHeight = layoutPanel.getHeight();
        init();
    }

    private void init() {
        SensorManager sensorManager = (SensorManager) this.context.getSystemService("sensor");
        this.sensorManager = sensorManager;
        this.sensor = sensorManager != null ? sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) : null;
        setSensorEnable(this.menuHelper.gameMenuSetting.enableSensor);
        TouchPad touchPad = new TouchPad(this.context, this.launcher, this.layoutPanel.getWidth(), this.layoutPanel.getHeight(), this.menuHelper);
        this.touchPad = touchPad;
        this.layoutPanel.addView(touchPad);
        MenuFloat menuFloat = new MenuFloat(this.context, this.menuHelper, this.layoutPanel.getWidth(), this.layoutPanel.getHeight(), this.menuHelper.gameMenuSetting.menuFloatSetting.positionX, this.menuHelper.gameMenuSetting.menuFloatSetting.positionY);
        this.menuFloat = menuFloat;
        menuFloat.addCallback(new MenuFloat.MenuFloatCallback() { // from class: com.qcl.launcher.control.ViewManager.1
            @Override // com.qcl.launcher.control.view.MenuFloat.MenuFloatCallback
            public void onClick() {
                ViewManager.this.menuHelper.toggleGameMenu();
            }

            @Override // com.qcl.launcher.control.view.MenuFloat.MenuFloatCallback
            public void onMove(float f, float f2) {
                ViewManager.this.menuHelper.gameMenuSetting.menuFloatSetting.positionX = f;
                ViewManager.this.menuHelper.gameMenuSetting.menuFloatSetting.positionY = f2;
                GameMenuSetting.saveGameMenuSetting(ViewManager.this.menuHelper.gameMenuSetting);
            }
        });
        MenuView menuView = new MenuView(this.context, this.menuHelper, this.layoutPanel.getWidth(), this.layoutPanel.getHeight(), this.menuHelper.gameMenuSetting.menuViewSetting.mode, this.menuHelper.gameMenuSetting.menuViewSetting.yPercent);
        this.menuView = menuView;
        menuView.addCallback(new MenuView.MenuCallback() { // from class: com.qcl.launcher.control.ViewManager.2
            @Override // com.qcl.launcher.control.view.MenuView.MenuCallback
            public void onMoveModeStart() {
            }

            @Override // com.qcl.launcher.control.view.MenuView.MenuCallback
            public void onMoveModeStop() {
            }

            @Override // com.qcl.launcher.control.view.MenuView.MenuCallback
            public void onRelease() {
                ViewManager.this.menuHelper.toggleGameMenu();
            }

            @Override // com.qcl.launcher.control.view.MenuView.MenuCallback
            public void onMove(int i, float f) {
                ViewManager.this.menuHelper.gameMenuSetting.menuViewSetting.mode = i;
                ViewManager.this.menuHelper.gameMenuSetting.menuViewSetting.yPercent = f;
                GameMenuSetting.saveGameMenuSetting(ViewManager.this.menuHelper.gameMenuSetting);
            }
        });
        if (this.menuHelper.gameMenuSetting.menuFloatSetting.enable) {
            this.layoutPanel.addView(this.menuFloat);
        }
        // ★★★ 1.1.4：移除 QCL 自绘的圆形「侧边栏」按钮（menuView）。
        //   用户要的是手机系统自带的「游戏助手」（玩王者/和平左边那个系统悬浮条），
        //   不是启动器自己画的侧边栏。系统游戏助手的触发靠「持续性能模式」
        //   （getWindow().setSustainedPerformanceMode），不在 QCL 里画按钮。
        refreshLayout(this.menuHelper.currentPattern.name, this.menuHelper.currentChild, this.menuHelper.editMode);
    }

    public void addButton(BaseButtonInfo baseButtonInfo, int i) {
        BaseButton baseButton = new BaseButton(this.context, this.screenWidth, this.screenHeight, baseButtonInfo, this.menuHelper);
        baseButton.setIsShowing(i == 0);
        this.layoutPanel.addView(baseButton);
        baseButton.updateSizeAndPosition(baseButtonInfo);
        if (this.menuHelper.editMode) {
            baseButton.saveButtonInfo();
        }
    }

    public void loadButton(BaseButtonInfo baseButtonInfo, int i) {
        BaseButton baseButton = new BaseButton(this.context, this.screenWidth, this.screenHeight, baseButtonInfo, this.menuHelper);
        baseButton.setIsShowing(i == 0);
        this.layoutPanel.addView(baseButton);
        baseButton.updateSizeAndPosition(baseButtonInfo);
    }

    public void addRocker(BaseRockerViewInfo baseRockerViewInfo, int i) {
        BaseRockerView baseRockerView = new BaseRockerView(this.context, this.screenWidth, this.screenHeight, baseRockerViewInfo, this.menuHelper);
        baseRockerView.setIsShowing(i == 0);
        this.layoutPanel.addView(baseRockerView);
        baseRockerView.updateSizeAndPosition(baseRockerViewInfo);
        if (this.menuHelper.editMode) {
            baseRockerView.saveRockerInfo();
        }
    }

    public void loadRocker(BaseRockerViewInfo baseRockerViewInfo, int i) {
        BaseRockerView baseRockerView = new BaseRockerView(this.context, this.screenWidth, this.screenHeight, baseRockerViewInfo, this.menuHelper);
        baseRockerView.setIsShowing(i == 0);
        this.layoutPanel.addView(baseRockerView);
        baseRockerView.updateSizeAndPosition(baseRockerViewInfo);
    }

    public void refreshViews() {
        for (int i = 0; i < this.layoutPanel.getChildCount(); i++) {
            if (this.layoutPanel.getChildAt(i) instanceof BaseButton) {
                ((BaseButton) this.layoutPanel.getChildAt(i)).refresh();
            }
        }
    }

    public void refreshLayout(String str, String str2, boolean z) {
        ArrayList arrayList = new ArrayList();
        for (int i = 0; i < this.layoutPanel.getChildCount(); i++) {
            if ((this.layoutPanel.getChildAt(i) instanceof BaseButton) || (this.layoutPanel.getChildAt(i) instanceof BaseRockerView)) {
                arrayList.add(this.layoutPanel.getChildAt(i));
            }
        }
        Iterator it = arrayList.iterator();
        while (it.hasNext()) {
            this.layoutPanel.removeView((View) it.next());
        }
        if (SettingUtils.getChildList(str).size() > 0) {
            Iterator<ChildLayout> it2 = SettingUtils.getChildList(str).iterator();
            while (it2.hasNext()) {
                ChildLayout next = it2.next();
                if (next != null) {
                    boolean z2 = z && next.name != null && next.name.equals(str2);
                    if (next.baseButtonList != null) {
                        Iterator<BaseButtonInfo> it3 = next.baseButtonList.iterator();
                        while (it3.hasNext()) {
                            BaseButtonInfo next2 = it3.next();
                            if (next2 != null) {
                                loadButton(next2, z2 ? 0 : next.visibility);
                            }
                        }
                    }
                    if (next.baseRockerViewList != null) {
                        Iterator<BaseRockerViewInfo> it4 = next.baseRockerViewList.iterator();
                        while (it4.hasNext()) {
                            BaseRockerViewInfo next3 = it4.next();
                            if (next3 != null) {
                                loadRocker(next3, z2 ? 0 : next.visibility);
                            }
                        }
                    }
                }
            }
        }
        hideUI(this.menuHelper.gameMenuSetting.hideUI);
    }

    public void setChildVisibility(String str) {
        if (str == null) return;
        for (int i = 0; i < layoutPanel.getChildCount(); ++i) {
            View child = layoutPanel.getChildAt(i);
            if (child instanceof BaseButton) {
                BaseButton button = (BaseButton) child;
                if (str.equals(button.info.child)) button.setIsShowing(!button.getIsShowing());
            } else if (child instanceof BaseRockerView) {
                BaseRockerView rocker = (BaseRockerView) child;
                if (str.equals(rocker.info.child)) rocker.setIsShowing(!rocker.getIsShowing());
            }
        }
    }

    public void hideUI(boolean z) {
        for (int i = 0; i < this.layoutPanel.getChildCount(); i++) {
            if (!(this.layoutPanel.getChildAt(i) instanceof TouchPad)) {
                this.layoutPanel.getChildAt(i).setAlpha(z ? 0.0f : 1.0f);
            }
        }
    }

    public void enableCursor() {
        if (this.touchPad != null) {
            // Show the UI cursor without generating a mouse event during ungrab.
            touchPad.invalidate();
        }
        for (int i = 0; i < this.layoutPanel.getChildCount(); i++) {
            if (this.layoutPanel.getChildAt(i) instanceof BaseButton) {
                ((BaseButton) this.layoutPanel.getChildAt(i)).refreshVisibility();
            }
            if (this.layoutPanel.getChildAt(i) instanceof BaseRockerView) {
                ((BaseRockerView) this.layoutPanel.getChildAt(i)).refreshVisibility();
            }
        }
    }

    public void disableCursor() {
        if (touchPad != null) touchPad.invalidate();
        for (int i = 0; i < this.layoutPanel.getChildCount(); i++) {
            if (this.layoutPanel.getChildAt(i) instanceof BaseButton) {
                ((BaseButton) this.layoutPanel.getChildAt(i)).refreshVisibility();
            }
            if (this.layoutPanel.getChildAt(i) instanceof BaseRockerView) {
                ((BaseRockerView) this.layoutPanel.getChildAt(i)).refreshVisibility();
            }
        }
    }

    public void resetGestures() {
        lastSensorNanos = 0L;
        if (touchPad != null) touchPad.cancelGesture();
        cancelControls();
    }

    public void dispose() {
        resetGestures();
        setSensorEnable(false);
        if (touchPad != null) touchPad.dispose();
    }

    private void cancelControls() {
        if (layoutPanel == null) return;
        for (int i = 0; i < layoutPanel.getChildCount(); ++i) {
            View child = layoutPanel.getChildAt(i);
            if (child instanceof BaseButton) ((BaseButton) child).cancelGesture();
            if (child instanceof BaseRockerView) ((BaseRockerView) child).cancelGesture();
        }
    }

    public void setSensorEnable(boolean enabled) {
        lastSensorNanos = 0L;
        if (sensorManager == null || sensor == null) return;
        if (enabled) sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME);
        else sensorManager.unregisterListener(this);
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (!menuHelper.gameMenuSetting.enableSensor || !layoutPanel.hasWindowFocus()) {
            lastSensorNanos = 0L;
            return;
        }
        menuHelper.syncCursorMode();
        if (menuHelper.gameCursorMode != 1 || menuHelper.editMode) {
            lastSensorNanos = 0L;
            return;
        }
        long previous = lastSensorNanos;
        lastSensorNanos = event.timestamp;
        long elapsed = event.timestamp - previous;
        // Never integrate time spent in a menu, asleep or between sensor registrations.
        if (previous == 0L || elapsed <= 0L || elapsed > 250_000_000L) return;
        float gain = (float) Math.toDegrees(elapsed * 1e-9) * menuHelper.gameMenuSetting.sensitivity;
        CallbackBridge.sendCursorDelta(-event.values[0] * gain, event.values[1] * gain);
    }
}
