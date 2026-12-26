package com.qcl.launcher.control;

import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import org.lwjgl.glfw.CallbackBridge;

/* loaded from: classes2.dex */
public class MKManager implements View.OnKeyListener, View.OnCapturedPointerListener, View.OnGenericMotionListener {
    private final MenuHelper menuHelper;
    private final long[] downEpoch = new long[KeyEvent.getMaxKeyCode() + 1];

    // Invert the same mapping used for virtual keys. Keep the few Android
    // aliases (e.g. PLUS vs NUMPAD_ADD) supported by the original layouts.
    private static final int[] KEY_MAP = buildKeyMap();

    private static int[] buildKeyMap() {
        int[] map = new int[KeyEvent.getMaxKeyCode() + 1];
        for (int glfw = 32; glfw <= 348; glfw++) {
            int android = org.libsdl.app.SdlKeycodeConverter.toAndroidKeycode(glfw);
            if (android > 0 && android < map.length) map[android] = glfw;
        }
        map[KeyEvent.KEYCODE_HOME] = 268;
        map[KeyEvent.KEYCODE_PLUS] = 334;
        map[KeyEvent.KEYCODE_POUND] = 51;
        map[KeyEvent.KEYCODE_AT] = 50;
        map[KeyEvent.KEYCODE_NUMPAD_DOT] = 46;
        map[KeyEvent.KEYCODE_NUMPAD_COMMA] = 44;
        return map;
    }

    public void disableCursor() {
    }

    public void enableCursor() {
    }

    public MKManager(MenuHelper menuHelper) {
        this.menuHelper = menuHelper;
        menuHelper.baseLayout.setFocusable(true);
        menuHelper.baseLayout.setOnCapturedPointerListener(this);
        menuHelper.baseLayout.setOnGenericMotionListener(this);
        menuHelper.baseLayout.setOnKeyListener(this);
        menuHelper.baseLayout.requestFocus();
        menuHelper.baseLayout.requestPointerCapture();
        System.out.println("----------------------------------MKManager initialized!");
    }

    public boolean handleMouseEvent(MotionEvent motionEvent) {
        if (motionEvent.getActionMasked() == 11) {
            if (motionEvent.getActionButton() == 1) {
                InputBridge.sendMouseEvent(this.menuHelper.launcher, 0, true);
            } else if (motionEvent.getActionButton() == 2 || motionEvent.getActionButton() == 8) {
                InputBridge.sendMouseEvent(this.menuHelper.launcher, 1, true);
            } else if (motionEvent.getActionButton() == 4) {
                InputBridge.sendMouseEvent(this.menuHelper.launcher, 2, true);
            }
        } else if (motionEvent.getActionMasked() == 12) {
            if (motionEvent.getActionButton() == 1) {
                InputBridge.sendMouseEvent(this.menuHelper.launcher, 0, false);
            } else if (motionEvent.getActionButton() == 2 || motionEvent.getActionButton() == 8) {
                InputBridge.sendMouseEvent(this.menuHelper.launcher, 1, false);
            } else if (motionEvent.getActionButton() == 4) {
                InputBridge.sendMouseEvent(this.menuHelper.launcher, 2, false);
            }
        } else if (motionEvent.getActionMasked() == 8) {
            if (this.menuHelper.launcher == 2) {
                CallbackBridge.sendScroll(motionEvent.getAxisValue(10), motionEvent.getAxisValue(9));
            } else {
                if (motionEvent.getAxisValue(9) > 0.0f) {
                    for (int i = 0; i < Math.abs((int) motionEvent.getAxisValue(9)); i++) {
                        InputBridge.sendMouseEvent(this.menuHelper.launcher, 3, true);
                    }
                }
                if (motionEvent.getAxisValue(9) < 0.0f) {
                    for (int i2 = 0; i2 < Math.abs((int) motionEvent.getAxisValue(9)); i2++) {
                        InputBridge.sendMouseEvent(this.menuHelper.launcher, 4, true);
                    }
                }
            }
        }
        return true;
    }

    @Override // android.view.View.OnGenericMotionListener
    public boolean onGenericMotion(View view, MotionEvent motionEvent) {
        if (this.menuHelper.touchCharInput.isEnabled()) {
            return true;
        }
        this.menuHelper.baseLayout.requestFocus();
        this.menuHelper.baseLayout.requestPointerCapture();
        return true;
    }

    @Override // android.view.View.OnCapturedPointerListener
    public boolean onCapturedPointer(View view, MotionEvent motionEvent) {
        menuHelper.syncCursorMode();
        int action = motionEvent.getActionMasked();
        if (action == MotionEvent.ACTION_BUTTON_PRESS && menuHelper.gameCursorMode == 0) {
            InputBridge.setMenuPointer(menuHelper, menuHelper.cursorX, menuHelper.cursorY);
        }
        // Button and scroll events can carry stale X/Y. They are not mouse movement.
        if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_HOVER_MOVE) {
            float dx = motionEvent.getX(), dy = motionEvent.getY();
            if (menuHelper.gameCursorMode == 0) {
                float speed = menuHelper.gameMenuSetting.mouseSpeed;
                InputBridge.setMenuPointer(menuHelper, menuHelper.cursorX + dx * speed,
                        menuHelper.cursorY + dy * speed);
                if (menuHelper.viewManager != null) menuHelper.viewManager.touchPad.invalidate();
            } else {
                // Preserve the captured-mouse sensitivity used before the split.
                InputBridge.moveCamera(menuHelper, dx * menuHelper.scaleFactor, dy * menuHelper.scaleFactor);
            }
        }
        return handleMouseEvent(motionEvent);
    }

    @Override
    public boolean onKey(View view, int ignored, KeyEvent event) {
        menuHelper.syncCursorMode();
        int key = event.getKeyCode();
        if ((event.getFlags() & KeyEvent.FLAG_SOFT_KEYBOARD) != 0) {
            if (key != KeyEvent.KEYCODE_ENTER && menuHelper.touchCharInput != null) {
                menuHelper.touchCharInput.dispatchKeyEvent(event);
            }
            return true;
        }
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        if (!down && event.getAction() != KeyEvent.ACTION_UP) return false;
        if (key == KeyEvent.KEYCODE_ENTER) {
            if (!down) {
                if (!menuHelper.enterLock && menuHelper.touchCharInput != null
                        && !menuHelper.touchCharInput.isEnabled()) {
                    menuHelper.touchCharInput.switchKeyboardState();
                }
                menuHelper.enterLock = false;
            }
            return true;
        }

        if (key <= 0 || key >= KEY_MAP.length) return false;
        if (down) {
            if (event.getRepeatCount() == 0) downEpoch[key] = menuHelper.gestureEpoch;
            else if (downEpoch[key] != menuHelper.gestureEpoch || key == KeyEvent.KEYCODE_ESCAPE) {
                // Never replay a held inventory / pause key on the new screen.
                return true;
            }
        }
        int glfw = KEY_MAP[key];
        if (glfw != 0) InputBridge.sendEvent(menuHelper.launcher, glfw, down);
        if (down && menuHelper.gameCursorMode == 0 && !event.isCtrlPressed() && !event.isMetaPressed()) {
            // Let the device handle layout, Shift, Caps Lock and dead keys.
            int ch = event.getUnicodeChar();
            if (ch > 0 && ch <= Character.MAX_VALUE && !Character.isISOControl(ch)
                    && !Character.isSurrogate((char) ch)) {
                CallbackBridge.sendPhysicalChar((char) ch, CallbackBridge.getCurrentMods());
                return true;
            }
        }
        // Leave unbound Android keys (including Back) to the activity.
        return glfw != 0;
    }
}
