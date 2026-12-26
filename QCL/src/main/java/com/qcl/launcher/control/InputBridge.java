package com.qcl.launcher.control;

import org.lwjgl.glfw.CallbackBridge;

/* loaded from: classes2.dex */
public class InputBridge {
    public static final int MOUSE_LEFT = 0;
    public static final int MOUSE_MIDDLE = 2;
    public static final int MOUSE_RIGHT = 1;
    public static final int MOUSE_SCROLL_DOWN = 4;
    public static final int MOUSE_SCROLL_UP = 3;

    public static int getKeyCode(int i, int i2) {
        return i2;
    }

    public static int getMouseEvent(int i, int i2) {
        if (i2 == 0) {
            return 0;
        }
        if (i2 == 1) {
            return 1;
        }
        if (i2 == 2) {
            return 2;
        }
        if (i2 != 3) {
            return i2 != 4 ? -1 : 11;
        }
        return 10;
    }

    public static void sendEvent(int i, int i2, boolean z) {
        if (i2 == 0 || i2 == 1 || i2 == 2 || i2 == 3 || i2 == 4) {
            sendMouseEvent(i, i2, z);
        } else {
            sendKeycode(i, getKeyCode(i, i2), z);
        }
    }

    public static void sendKeycode(int i, int i2, boolean z) {
        CallbackBridge.sendKeyPress(i2, CallbackBridge.getCurrentMods(), z);
    }

    public static void sendMouseEvent(int i, int i2, boolean z) {
        int mouseEvent = getMouseEvent(i, i2);
        if (mouseEvent == 10) {
            if (z) {
                CallbackBridge.sendScroll(0.0d, 1.0d);
            }
        } else if (mouseEvent != 11) {
            CallbackBridge.sendMouseButton(mouseEvent, z);
        } else if (z) {
            CallbackBridge.sendScroll(0.0d, -1.0d);
        }
    }

    /** Project an absolute menu position exactly once. Retain physical coordinates
     * for the Android overlay; relative look motion never passes through this path. */
    public static void setMenuPointer(MenuHelper menu, float x, float y) {
        if (menu.gameCursorMode != 0 || !Float.isFinite(x) || !Float.isFinite(y)) return;
        int width = menu.baseLayout.getWidth();
        int height = menu.baseLayout.getHeight();
        if (width <= 0 || height <= 0) return;
        menu.cursorX = Math.max(0, Math.min(x, width - 1));
        menu.cursorY = Math.max(0, Math.min(y, height - 1));
        int gameWidth = CallbackBridge.windowWidth, gameHeight = CallbackBridge.windowHeight;
        if (gameWidth > 0 && gameHeight > 0) {
            CallbackBridge.sendCursorPos(menu.cursorX * gameWidth / width,
                    menu.cursorY * gameHeight / height);
        }
    }

    public static void moveCamera(MenuHelper menu, float dx, float dy) {
        if (menu.gameCursorMode != 1) return;
        float speed = menu.gameMenuSetting.mouseSpeed;
        CallbackBridge.sendCursorDelta(dx * speed, dy * speed);
    }

    /** One per MenuHelper; accessed only on the UI thread. An Android split
     * stream can deliver MOVE to the digging button and pad in the same frame.
     * Once a pad takes over, a held control cannot regain look until a new DOWN. */
    public static final class TouchSession {
        private boolean padActive;
        private Object dragOwner;
        private int actions;
        private long actionEpoch;
        private final int[] mouseOwners = new int[3];

        public void setPadActive(boolean active) {
            padActive = active;
            if (active) dragOwner = null;
        }

        public void startDrag(Object button) {
            if (!padActive && dragOwner == null) dragOwner = button;
        }

        public boolean ownsDrag(Object button) { return dragOwner == button; }

        public void endDrag(Object button) {
            if (dragOwner == button) dragOwner = null;
        }

        public void beginAction() {
            ++actions;
            ++actionEpoch;
        }

        public void endAction() {
            if (actions > 0) --actions;
        }

        // A simultaneous aim finger must not become another tap or delayed hold,
        // even when the mining button is released before the aim finger.
        public long actionStamp() { return actions == 0 ? actionEpoch : -1; }
        public boolean allowPadAction(long stamp) { return stamp == actionEpoch && actions == 0; }

        // Reference-count only on-screen sources. Physical mouse events bypass this.
        public void send(int launcher, int code, boolean down) {
            if (code >= 0 && code < mouseOwners.length) {
                if (down) {
                    if (++mouseOwners[code] != 1) return;
                } else if (mouseOwners[code] == 0 || --mouseOwners[code] != 0) {
                    return;
                }
            }
            sendEvent(launcher, code, down);
        }
    }

    public static void sendKeyChar(int i, char c) {
        CallbackBridge.sendChar(c, CallbackBridge.getCurrentMods());
    }
}
