/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  android.annotation.SuppressLint
 *  android.content.Context
 *  android.graphics.Canvas
 *  android.graphics.Color
 *  android.graphics.Paint
 *  android.graphics.Paint$Style
 *  android.graphics.Path
 *  android.graphics.drawable.Drawable
 *  android.graphics.drawable.GradientDrawable
 *  android.os.Handler
 *  android.os.Vibrator
 *  android.view.MotionEvent
 *  android.view.View
 *  android.view.ViewGroup$LayoutParams
 *  android.widget.Toast
 *  androidx.appcompat.app.AlertDialog
 *  androidx.appcompat.app.AlertDialog$Builder
 *  androidx.appcompat.widget.AppCompatButton
 */
package com.qcl.launcher.control.view;

import com.qcl.launcher.utils.QclColors;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Vibrator;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.AppCompatButton;
import com.qcl.launcher.control.InputBridge;
import com.qcl.launcher.control.MenuHelper;
import com.qcl.launcher.control.bean.BaseButtonInfo;
import com.qcl.launcher.launcher.dialogs.control.EditButtonDialog;
import com.qcl.launcher.launcher.dialogs.control.InputDialog;
import com.qcl.launcher.launcher.list.local.controller.ChildLayout;
import com.qcl.launcher.launcher.setting.SettingUtils;
import com.qcl.launcher.utils.convert.ConvertUtils;
import java.util.ArrayList;

import com.qcl.launcher.R;
@SuppressLint(value={"ViewConstructor"})
public class BaseButton
extends AppCompatButton {
    public int screenWidth;
    public int screenHeight;
    public BaseButtonInfo info;
    public MenuHelper menuHelper;
    public GradientDrawable drawableNormal;
    public GradientDrawable drawablePress;
    private float initialX;
    private float initialY;
    private int buttonPointer = -1;
    private long dragEpoch = -1L;
    private int dragPointer = -1;
    private float lastDragX, lastDragY;
    private float initialPositionX;
    private float initialPositionY;
    private int clickCount;
    private long firstClickTime;
    private final Paint outlinePaint;
    private boolean isKeeping = false;
    private boolean isShowing = true;
    private final Handler deleteHandler = new Handler();
    private final Runnable deleteRunnable = () -> {
        editLongPress = true;
        Vibrator vibrator = (Vibrator) getContext().getSystemService("vibrator");
        if (vibrator != null) vibrator.vibrate(100L);
        AlertDialog.Builder builder = new AlertDialog.Builder(this.getContext());
        builder.setTitle((CharSequence)this.getContext().getString(R.string.dialog_delete_button_title));
        builder.setMessage((CharSequence)this.getContext().getString(R.string.dialog_delete_button_content));
        builder.setPositiveButton((CharSequence)this.getContext().getString(R.string.dialog_delete_button_positive), (dialogInterface, i) -> this.deleteButton());
        builder.setNegativeButton((CharSequence)this.getContext().getString(R.string.dialog_delete_button_negative), (dialogInterface, i) -> {});
        AlertDialog dialog = builder.create();
        dialog.show();
    };
    private final Handler clickHandler = new Handler();
    private final Handler textHandler = new Handler();
    private final ArrayList<Integer> activeCodes = new ArrayList<>();
    private boolean keysDown, repeating, editMoved, editLongPress;
    private long repeatEpoch;
    private static final long CLICK_HALF_PERIOD_MS = 50L;

    // One balanced click every 100 ms while held. A zero-delay repost on the
    // UI thread used to flood the queue with DOWN only, even after detaching.
    private final Runnable clickRunnable = new Runnable() {
        @Override
        public void run() {
            menuHelper.syncCursorMode();
            if (!repeating || repeatEpoch != menuHelper.gestureEpoch || menuHelper.editMode
                    || !hasWindowFocus() || !isShown()) {
                cancelGesture();
                return;
            }
            setKeysDown(!keysDown);
            if (repeating) clickHandler.postDelayed(this, CLICK_HALF_PERIOD_MS);
        }
    };

    private void setKeysDown(boolean down) {
        if (down == keysDown) return;
        keysDown = down;
        for (int i = 0, n = activeCodes.size(); i < n; ++i) {
            menuHelper.touches.send(menuHelper.launcher, activeCodes.get(down ? i : n - 1 - i), down);
        }
    }

    private boolean hasMouseAction() {
        return activeCodes.contains(0) || activeCodes.contains(1) || activeCodes.contains(2);
    }

    private void releaseKeys() {
        repeating = false;
        clickHandler.removeCallbacks(clickRunnable);
        setKeysDown(false);
        if (hasMouseAction()) menuHelper.touches.endAction();
        activeCodes.clear();
        isKeeping = false;
    }

    private void activateKeys(boolean tap) {
        boolean toggleOff = info.autoKeep && isKeeping;
        releaseKeys();
        if (toggleOff) {
            setNormalDrawable();
            return;
        }
        if (info.autoKeep) {
            isKeeping = true;
            setPressDrawable();
        }
        if (info.outputKeycode == null) return;
        for (Integer code : info.outputKeycode) {
            if (code != null && !activeCodes.contains(code)) activeCodes.add(code);
        }
        if (activeCodes.isEmpty()) return;
        if (hasMouseAction()) menuHelper.touches.beginAction();
        setKeysDown(true);
        if (tap && !isKeeping) {
            releaseKeys();
        } else if (info.autoClick) {
            repeatEpoch = menuHelper.gestureEpoch;
            repeating = true;
            clickHandler.postDelayed(clickRunnable, CLICK_HALF_PERIOD_MS);
        }
    }

    public void cancelGesture() {
        boolean wasPressed = keysDown || repeating || isKeeping;
        releaseKeys();
        buttonPointer = -1;
        endLookDrag();
        clickCount = 0;
        deleteHandler.removeCallbacks(deleteRunnable);
        if (wasPressed) setNormalDrawable();
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused) {
            cancelGesture();
            textHandler.removeCallbacksAndMessages(null);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelGesture();
        textHandler.removeCallbacksAndMessages(null);
        super.onDetachedFromWindow();
    }

    private void toggleChildren() {
        if (info.visibilityControl == null) return;
        // All child views are already in memory. Do not read/parse every
        // controller JSON on the Android UI thread for every key press.
        for (String child : info.visibilityControl) {
            if (child != null) menuHelper.viewManager.setChildVisibility(child);
        }
    }

    public BaseButton(Context context, int screenWidth, int screenHeight, BaseButtonInfo info, MenuHelper menuHelper) {
        super(context);
        // ★★★ 幻影分身修复：禁用 AppCompatButton 默认的 elevation 状态动画，
        // 否则按住按键时系统会改 translationZ 产生阴影重影（FCL ControlButton 同款处理）。
        this.setStateListAnimator(null);
        this.screenWidth = screenWidth;
        this.screenHeight = screenHeight;
        this.menuHelper = menuHelper;
        this.outlinePaint = new Paint();
        this.outlinePaint.setAntiAlias(true);
        this.outlinePaint.setColor(this.getContext().getColor(R.color.colorRed));
        this.outlinePaint.setStyle(Paint.Style.STROKE);
        this.outlinePaint.setStrokeWidth(3.0f);
        this.refreshStyle(info);
    }

    @SuppressLint(value={"DrawAllocation"})
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (this.menuHelper.showOutline) {
            Path outlinePath = new Path();
            outlinePath.moveTo(0.0f, 0.0f);
            outlinePath.lineTo((float)this.getWidth(), 0.0f);
            outlinePath.lineTo((float)this.getWidth(), (float)this.getHeight());
            outlinePath.lineTo(0.0f, (float)this.getHeight());
            outlinePath.lineTo(0.0f, 0.0f);
            canvas.drawPath(outlinePath, this.outlinePaint);
        }
    }

    public boolean onTouchEvent(MotionEvent event) {
        if (this.menuHelper.editMode) {
            switch (event.getActionMasked()) {
                case 0: {
                    // ★★★ 2026-09-19 修复编辑模式拖动：
                    //   原实现用 event.getX()/getY()（**相对本 View 的坐标**）做基准。
                    //   但拖动时 View 本身跟着手指移动 → 手指在 View 内的相对坐标几乎不变
                    //   → ① MOVE 里 "getX() + (event.getX() - initialX)" 的增量被 View 自身位移抵消，
                    //      控件跟手严重滞后；
                    //   → ② UP 里用相对坐标差判断"是否拖动" → 差值恒 ≈0 → 被误判为「点击」
                    //      → 于是回弹原位 + 弹出「编辑控件」对话框（用户报的两个现象）。
                    //   改用 getRawX()/getRawY()（屏幕绝对坐标）+ 以「初始位置 + 累计位移」算目标位置。
                    this.initialX = event.getRawX();
                    this.initialY = event.getRawY();
                    this.initialPositionX = this.getX();
                    this.initialPositionY = this.getY();
                    editMoved = editLongPress = false;
                    this.deleteHandler.postDelayed(this.deleteRunnable, 600L);
                    this.setPressDrawable();
                    this.menuHelper.viewManager.layoutPanel.showReference(this.info.positionType, this.getX(), this.getY(), this.getWidth(), this.getHeight());
                    break;
                }
                case 2: {
                    float dx = event.getRawX() - this.initialX;
                    float dy = event.getRawY() - this.initialY;
                    float rawX = this.initialPositionX + dx;
                    float rawY = this.initialPositionY + dy;
                    float maxX = (float) Math.max(0, this.screenWidth - this.getWidth());
                    float maxY = (float) Math.max(0, this.screenHeight - this.getHeight());
                    float targetX = rawX < 0.0f ? 0.0f : (rawX > maxX ? maxX : rawX);
                    float targetY = rawY < 0.0f ? 0.0f : (rawY > maxY ? maxY : rawY);
                    this.setX(targetX);
                    this.setY(targetY);
                    this.info.xPosition.absolutePosition = ConvertUtils.px2dip(this.getContext(), targetX);
                    this.info.yPosition.absolutePosition = ConvertUtils.px2dip(this.getContext(), targetY);
                    this.info.xPosition.percentPosition = maxX > 0f ? targetX / maxX : 0f;
                    this.info.yPosition.percentPosition = maxY > 0f ? targetY / maxY : 0f;
                    editMoved = true;
                    this.menuHelper.viewManager.layoutPanel.showReference(this.info.positionType, this.getX(), this.getY(), this.getWidth(), this.getHeight());
                    if (Math.abs(dx) > 3.0f || Math.abs(dy) > 3.0f) {
                        // 真拖动过 → 取消"长按删除"定时器
                        this.deleteHandler.removeCallbacks(this.deleteRunnable);
                    }
                    break;
                }
                case 1:
                case 3: {
                    this.deleteHandler.removeCallbacks(this.deleteRunnable);
                    float totalDx = Math.abs(event.getRawX() - this.initialX);
                    float totalDy = Math.abs(event.getRawY() - this.initialY);
                    if (editMoved) saveButtonInfo();
                    editMoved = false;
                    if (event.getActionMasked() == MotionEvent.ACTION_UP && !editLongPress
                            && totalDx <= 10.0f && totalDy <= 10.0f) {
                        // 确实是"点击"（没拖动）→ 位置保持不动，弹出编辑对话框。
                        // ★ 不再回弹到 initialPosition（那是拖动手感异常的元凶）。
                        EditButtonDialog dialog = new EditButtonDialog(this.getContext(), this.menuHelper.viewManager, this.info.pattern, this.info.child, this.screenWidth, this.screenHeight, this, this.menuHelper.fullscreen);
                        dialog.show();
                    }
                    // Persisted once at the end of the drag, not once per MOVE.
                    this.setNormalDrawable();
                    this.menuHelper.viewManager.layoutPanel.hideReference();
                }
            }
        } else {
            menuHelper.syncCursorMode();
            if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                cancelGesture();
                setNormalDrawable();
                return true;
            }
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                buttonPointer = event.getPointerId(event.getActionIndex());
            } else {
                if (buttonPointer == -1) return true;
                int owner = event.findPointerIndex(buttonPointer);
                if (owner < 0) {
                    cancelGesture();
                    setNormalDrawable();
                    return true;
                }
                if (action == MotionEvent.ACTION_POINTER_DOWN) return true;
                if (action == MotionEvent.ACTION_POINTER_UP) {
                    if (owner != event.getActionIndex()) return true;
                    action = MotionEvent.ACTION_UP;
                }
            }
            if (info.viewMove) updateLookDrag(event);
            if (action == MotionEvent.ACTION_UP) {
                buttonPointer = -1;
                endLookDrag();
            }
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN && menuHelper.gameCursorMode == 0
                    && info.outputKeycode != null) {
                for (Integer code : info.outputKeycode) {
                    if (code != null && code >= 0 && code <= 2) {
                        InputBridge.setMenuPointer(menuHelper, menuHelper.cursorX, menuHelper.cursorY);
                        break;
                    }
                }
            }
            if (this.info.functionType == 0) {
                switch (action) {
                    case 0: {
                        if (!this.info.autoKeep) {
                            this.setPressDrawable();
                        }
                        this.initialX = event.getRawX();
                        this.initialY = event.getRawY();
                        this.initialPositionX = this.getX();
                        this.initialPositionY = this.getY();
                        if (this.info.openMenu) {
                            this.menuHelper.toggleGameMenu();
                        }
                        if (this.info.switchTouchMode) {
                            if (this.menuHelper.gameMenuSetting.touchMode == 0) {
                                this.menuHelper.spinnerTouchMode.setSelection(1);
                                Toast.makeText((Context)this.getContext(), (CharSequence)this.getContext().getString(R.string.drawer_game_menu_control_touch_mode_attack_alert), (int)0).show();
                            } else {
                                this.menuHelper.spinnerTouchMode.setSelection(0);
                                Toast.makeText((Context)this.getContext(), (CharSequence)this.getContext().getString(R.string.drawer_game_menu_control_touch_mode_create_alert), (int)0).show();
                            }
                        }
                        if (this.info.switchSensor) {
                            if (this.menuHelper.switchSensor.isChecked()) {
                                Toast.makeText((Context)this.getContext(), (CharSequence)this.getContext().getString(R.string.drawer_game_menu_control_sensor_close_alert), (int)0).show();
                            } else {
                                Toast.makeText((Context)this.getContext(), (CharSequence)this.getContext().getString(R.string.drawer_game_menu_control_sensor_open_alert), (int)0).show();
                            }
                            this.menuHelper.switchSensor.setChecked(!this.menuHelper.switchSensor.isChecked());
                        }
                        if (this.info.switchLeftPad) {
                            if (this.menuHelper.switchHalfScreen.isChecked()) {
                                Toast.makeText((Context)this.getContext(), (CharSequence)this.getContext().getString(R.string.drawer_game_menu_control_half_screen_disable), (int)0).show();
                            } else {
                                Toast.makeText((Context)this.getContext(), (CharSequence)this.getContext().getString(R.string.drawer_game_menu_control_half_screen_enable), (int)0).show();
                            }
                            this.menuHelper.switchHalfScreen.setChecked(!this.menuHelper.switchHalfScreen.isChecked());
                        }
                        activateKeys(false);
                        toggleChildren();
                        if (this.info.outputText != null && !this.info.outputText.equals("")) {
                            if (this.menuHelper.gameCursorMode == 0) {
                                for (int i = 0; i < this.info.outputText.length(); ++i) {
                                    InputBridge.sendKeyChar(this.menuHelper.launcher, this.info.outputText.charAt(i));
                                }
                            } else {
                                InputBridge.sendEvent(this.menuHelper.launcher, 84, true);
                                InputBridge.sendEvent(this.menuHelper.launcher, 84, false);
                                textHandler.postDelayed(() -> {
                                    for (int i = 0; i < this.info.outputText.length(); ++i) {
                                        InputBridge.sendKeyChar(this.menuHelper.launcher, this.info.outputText.charAt(i));
                                    }
                                    InputBridge.sendEvent(this.menuHelper.launcher, 257, true);
                                    InputBridge.sendEvent(this.menuHelper.launcher, 257, false);
                                }, 50L);
                            }
                        }
                        if (!this.info.showInputDialog) break;
                        if (!this.menuHelper.gameMenuSetting.advanceInput) {
                            this.menuHelper.touchCharInput.switchKeyboardState();
                            break;
                        }
                        InputDialog dialog = new InputDialog(this.getContext(), this.menuHelper);
                        dialog.show();
                        break;
                    }
                    case 2: {
                        if (!this.info.movable) break;
                        int owner = event.findPointerIndex(buttonPointer);
                        if (owner < 0) break;
                        float targetX = Math.max(0, Math.min(screenWidth - getWidth(),
                                initialPositionX + ownerX(event, owner) - initialX));
                        float targetY = Math.max(0, Math.min(screenHeight - getHeight(),
                                initialPositionY + ownerY(event, owner) - initialY));
                        this.setX(targetX);
                        this.setY(targetY);
                        break;
                    }
                    case 1: 
                    case 3: {
                        if (!info.autoKeep) releaseKeys();
                        if (this.info.autoKeep) break;
                        this.setNormalDrawable();
                    }
                }
            }
            if (this.info.functionType == 1) {
                switch (action) {
                    case 0: {
                        if (!this.info.autoKeep) {
                            this.setPressDrawable();
                        }
                        this.initialX = event.getRawX();
                        this.initialY = event.getRawY();
                        this.initialPositionX = this.getX();
                        this.initialPositionY = this.getY();
                        ++this.clickCount;
                        if (this.clickCount == 1) {
                            this.firstClickTime = System.currentTimeMillis();
                        }
                        if (this.clickCount != 2) break;
                        if (System.currentTimeMillis() - this.firstClickTime <= 500L) {
                            this.handleDoubleClick();
                            this.clickCount = 0;
                            break;
                        }
                        this.firstClickTime = System.currentTimeMillis();
                        this.clickCount = 1;
                        break;
                    }
                    case 2: {
                        if (!this.info.movable) break;
                        int owner = event.findPointerIndex(buttonPointer);
                        if (owner < 0) break;
                        float targetX = Math.max(0, Math.min(screenWidth - getWidth(),
                                initialPositionX + ownerX(event, owner) - initialX));
                        float targetY = Math.max(0, Math.min(screenHeight - getHeight(),
                                initialPositionY + ownerY(event, owner) - initialY));
                        this.setX(targetX);
                        this.setY(targetY);
                        break;
                    }
                    case 1: 
                    case 3: {
                        if (this.info.autoKeep) break;
                        this.setNormalDrawable();
                    }
                }
            }
        }
        return true;
    }

    private static float ownerX(MotionEvent event, int index) {
        return event.getRawX() + (event.getX(index) - event.getX(0));
    }

    private static float ownerY(MotionEvent event, int index) {
        return event.getRawY() + (event.getY(index) - event.getY(0));
    }

    private void endLookDrag() {
        dragEpoch = -1L;
        dragPointer = -1;
        menuHelper.touches.endDrag(this);
    }

    private void updateLookDrag(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            endLookDrag();
            if (menuHelper.gameCursorMode != 1) return;
            menuHelper.touches.startDrag(this);
            if (!menuHelper.touches.ownsDrag(this)) return;
            dragEpoch = menuHelper.gestureEpoch;
            dragPointer = event.getPointerId(event.getActionIndex());
            lastDragX = event.getRawX();
            lastDragY = event.getRawY();
            return;
        }
        int index = event.findPointerIndex(dragPointer);
        if (action == MotionEvent.ACTION_CANCEL || index < 0 || dragEpoch != menuHelper.gestureEpoch
                || !menuHelper.touches.ownsDrag(this)) {
            endLookDrag();
            return;
        }
        boolean up = action == MotionEvent.ACTION_UP
                || (action == MotionEvent.ACTION_POINTER_UP && event.getActionIndex() == index);
        if (action != MotionEvent.ACTION_MOVE && !up) return;
        // getRawX(index) requires API 29; account for the owner's index on older devices.
        float x = ownerX(event, index), y = ownerY(event, index);
        InputBridge.moveCamera(menuHelper, x - lastDragX, y - lastDragY);
        lastDragX = x;
        lastDragY = y;
        if (up) endLookDrag();
    }

    private void handleDoubleClick() {
        if (this.info.openMenu) {
            this.menuHelper.toggleGameMenu();
        }
        if (this.info.switchTouchMode) {
            if (this.menuHelper.gameMenuSetting.touchMode == 0) {
                this.menuHelper.spinnerTouchMode.setSelection(1);
                Toast.makeText((Context)this.getContext(), (CharSequence)this.getContext().getString(R.string.drawer_game_menu_control_touch_mode_attack_alert), (int)0).show();
            } else {
                this.menuHelper.spinnerTouchMode.setSelection(0);
                Toast.makeText((Context)this.getContext(), (CharSequence)this.getContext().getString(R.string.drawer_game_menu_control_touch_mode_create_alert), (int)0).show();
            }
        }
        if (this.info.switchSensor) {
            if (this.menuHelper.switchSensor.isChecked()) {
                Toast.makeText((Context)this.getContext(), (CharSequence)this.getContext().getString(R.string.drawer_game_menu_control_sensor_close_alert), (int)0).show();
            } else {
                Toast.makeText((Context)this.getContext(), (CharSequence)this.getContext().getString(R.string.drawer_game_menu_control_sensor_open_alert), (int)0).show();
            }
            this.menuHelper.switchSensor.setChecked(!this.menuHelper.switchSensor.isChecked());
        }
        if (this.info.switchLeftPad) {
            if (this.menuHelper.switchHalfScreen.isChecked()) {
                Toast.makeText((Context)this.getContext(), (CharSequence)this.getContext().getString(R.string.drawer_game_menu_control_half_screen_disable), (int)0).show();
            } else {
                Toast.makeText((Context)this.getContext(), (CharSequence)this.getContext().getString(R.string.drawer_game_menu_control_half_screen_enable), (int)0).show();
            }
            this.menuHelper.switchHalfScreen.setChecked(!this.menuHelper.switchHalfScreen.isChecked());
        }
        activateKeys(true);
        toggleChildren();
        if (this.info.outputText != null && !this.info.outputText.equals("")) {
            if (this.menuHelper.gameCursorMode == 0) {
                for (int i = 0; i < this.info.outputText.length(); ++i) {
                    InputBridge.sendKeyChar(this.menuHelper.launcher, this.info.outputText.charAt(i));
                }
            } else {
                InputBridge.sendEvent(this.menuHelper.launcher, 84, true);
                InputBridge.sendEvent(this.menuHelper.launcher, 84, false);
                textHandler.postDelayed(new Runnable(){

                    @Override
                    public void run() {
                        for (int i = 0; i < BaseButton.this.info.outputText.length(); ++i) {
                            InputBridge.sendKeyChar(BaseButton.this.menuHelper.launcher, BaseButton.this.info.outputText.charAt(i));
                        }
                        InputBridge.sendEvent(BaseButton.this.menuHelper.launcher, 257, true);
                        InputBridge.sendEvent(BaseButton.this.menuHelper.launcher, 257, false);
                    }
                }, 50L);
            }
        }
        if (this.info.showInputDialog) {
            if (!this.menuHelper.gameMenuSetting.advanceInput) {
                this.menuHelper.touchCharInput.switchKeyboardState();
            } else {
                InputDialog dialog = new InputDialog(this.getContext(), this.menuHelper);
                dialog.show();
            }
        }
    }

    public void setIsShowing(boolean show) {
        this.isShowing = show;
        this.refreshVisibility();
    }

    public boolean getIsShowing() {
        return this.isShowing;
    }

    public void refreshVisibility() {
        int mode = this.menuHelper.viewManager == null ? 0 : this.menuHelper.gameCursorMode;
        // ★★★ 编辑模式：只显示「当前选中子布局(currentChild)」的按键，
        // 游戏布局 / 键盘布局二选一（玩家在子布局下拉框切换），其余布局一律隐藏，
        // 避免键盘布局等其它布局的按键冒出来干扰编辑。
        if (this.menuHelper.editMode) {
            String c = this.info.child;
            boolean matches = c != null && c.equals(this.menuHelper.currentChild);
            this.setVisibility(matches ? 0 : 4);
            return;
        }
        if (this.isShowing && (this.info.showType == 0 || mode == 1 && this.info.showType == 1 || mode == 0 && this.info.showType == 2)) {
            this.setVisibility(0);
        } else {
            cancelGesture();
            this.setVisibility(4);
        }
    }

    public void refresh() {
        this.invalidate();
    }

    public void refreshStyle(BaseButtonInfo info) {
        this.info = info;
        this.drawableNormal = new GradientDrawable();
        this.drawablePress = new GradientDrawable();
        this.drawableNormal.setCornerRadius((float)ConvertUtils.dip2px(this.getContext(), info.buttonStyle.cornerRadius));
        this.drawableNormal.setStroke(ConvertUtils.dip2px(this.getContext(), info.buttonStyle.strokeWidth), QclColors.parseSafe(info.buttonStyle.strokeColor, 0x33555555));
        this.drawableNormal.setColor(QclColors.parseSafe(info.buttonStyle.fillColor, 0x666E6E6E));
        this.drawablePress.setCornerRadius((float)ConvertUtils.dip2px(this.getContext(), info.buttonStyle.cornerRadiusPress));
        this.drawablePress.setStroke(ConvertUtils.dip2px(this.getContext(), info.buttonStyle.strokeWidthPress), QclColors.parseSafe(info.buttonStyle.strokeColorPress, 0x55555555));
        this.drawablePress.setColor(QclColors.parseSafe(info.buttonStyle.fillColorPress, 0x995E5E5E));
        this.setText(info.text);
        this.setGravity(17);
        this.setPadding(0, 0, 0, 0);
        this.setAllCaps(false);
        this.setNormalDrawable();
    }

    public void setNormalDrawable() {
        this.setTextSize(this.info.buttonStyle.textSize);
        this.setTextColor(QclColors.parseSafe(this.info.buttonStyle.textColor, 0xFFFFFFFF));
        this.setBackground((Drawable)this.drawableNormal);
    }

    public void setPressDrawable() {
        this.setTextSize(this.info.buttonStyle.textSizePress);
        this.setTextColor(QclColors.parseSafe(this.info.buttonStyle.textColorPress, 0xFFFFFFFF));
        this.setBackground((Drawable)this.drawablePress);
    }

    public void updateSizeAndPosition(BaseButtonInfo info) {
        int height;
        int width;
        this.info = info;
        if (info.sizeType == 0) {
            width = info.width.object == 0 ? (int)((float)this.screenWidth * info.width.percentSize) : (int)((float)this.screenHeight * info.width.percentSize);
            height = info.height.object == 0 ? (int)((float)this.screenWidth * info.height.percentSize) : (int)((float)this.screenHeight * info.height.percentSize);
        } else {
            width = ConvertUtils.dip2px(this.getContext(), info.width.absoluteSize);
            height = ConvertUtils.dip2px(this.getContext(), info.height.absoluteSize);
        }
        ViewGroup.LayoutParams layoutParams = this.getLayoutParams();
        layoutParams.width = width;
        layoutParams.height = height;
        this.setLayoutParams(layoutParams);
        if (info.positionType == 0) {
            this.setX((float)(this.screenWidth - width) * info.xPosition.percentPosition);
            this.setY((float)(this.screenHeight - height) * info.yPosition.percentPosition);
        } else {
            this.setX(ConvertUtils.dip2px(this.getContext(), info.xPosition.absolutePosition));
            this.setY(ConvertUtils.dip2px(this.getContext(), info.yPosition.absolutePosition));
        }
    }

    public void saveButtonInfo() {
        if (this.menuHelper.editMode) {
            ChildLayout childLayout = null;
            for (ChildLayout child : SettingUtils.getChildList(this.info.pattern)) {
                if (!child.name.equals(this.menuHelper.currentChild)) continue;
                childLayout = child;
            }
            if (childLayout == null || childLayout.baseButtonList == null) return;
            boolean exist = false;
            for (int i = 0; i < childLayout.baseButtonList.size(); ++i) {
                if (!childLayout.baseButtonList.get((int)i).uuid.equals(this.info.uuid)) continue;
                childLayout.baseButtonList.get(i).refresh(this.info);
                exist = true;
            }
            if (!exist) {
                childLayout.baseButtonList.add(this.info);
            }
            ChildLayout.saveChildLayout(this.info.pattern, childLayout);
        }
    }

    public void deleteButton() {
        if (this.menuHelper.editMode) {
            ChildLayout childLayout = null;
            for (ChildLayout child : SettingUtils.getChildList(this.info.pattern)) {
                if (!child.name.equals(this.menuHelper.currentChild)) continue;
                childLayout = child;
            }
            if (childLayout == null || childLayout.baseButtonList == null) return;
            for (int i = 0; i < childLayout.baseButtonList.size(); ++i) {
                if (!childLayout.baseButtonList.get((int)i).uuid.equals(this.info.uuid)) continue;
                childLayout.baseButtonList.remove(i);
                break;
            }
            ChildLayout.saveChildLayout(this.info.pattern, childLayout);
            this.menuHelper.viewManager.layoutPanel.removeView((View)this);
        }
    }
}

