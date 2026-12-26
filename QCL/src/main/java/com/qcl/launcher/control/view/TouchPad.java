/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  android.annotation.SuppressLint
 *  android.content.Context
 *  android.content.res.Resources
 *  android.graphics.Bitmap
 *  android.graphics.BitmapFactory
 *  android.graphics.Canvas
 *  android.graphics.Paint
 *  android.graphics.Rect
 *  android.os.Handler
 *  android.util.Log
 *  android.view.MotionEvent
 *  android.view.View
 */
package com.qcl.launcher.control.view;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Handler;
import android.view.MotionEvent;
import android.view.View;
import com.qcl.launcher.control.InputBridge;
import com.qcl.launcher.control.MenuHelper;
import com.qcl.launcher.launcher.launch.MCOptionUtils;
import com.qcl.launcher.utils.convert.ConvertUtils;
import com.qcl.launcher.utils.io.SocketServer;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.qcl.launcher.R;
@SuppressLint(value={"ViewConstructor"})
public class TouchPad
extends View {
    private String rayTraceResultType;
    private static final String RAYTRACE_RESULT_TYPE_UNKNOWN = "UNKNOWN";
    private static final String RAYTRACE_RESULT_TYPE_MISS = "MISS";
    private static final String RAYTRACE_RESULT_TYPE_BLOCK = "BLOCK";
    private static final String RAYTRACE_RESULT_TYPE_ENTITY = "ENTITY";
    private final int launcher;
    private final int screenWidth;
    private final int screenHeight;
    private final MenuHelper menuHelper;
    private final Bitmap bitmap;
    private final Handler handler = new Handler();
    private final Rect source = new Rect(), target = new Rect();
    private final Paint cursorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private SocketServer rayServer;
    private ExecutorService rayRequests;

    // The primary finger owns taps, a held mouse button or a hotbar key.
    // A second, look-only pointer has an independent baseline and no timer.
    // Neither role migrates to an arbitrary remaining pointer on UP.
    private int aimID = -1;
    private float aimX, aimY;
    private boolean actionOnly, holdPending;
    private long actionStamp;
    private int pointerID = -1;
    private int heldButton = -1, heldSlot = -1;
    private float initialX, initialY, lastMoveX, lastMoveY;
    private long downTime;
    private boolean grabbed, directMenu, lookAllowed, moved;
    private final Runnable menuPress = this::beginMenuPress;
    private final Runnable hold = this::beginHold;
    private final Runnable drop = this::dropItem;

    public TouchPad(Context context, int launcher, int screenWidth, int screenHeight, MenuHelper menuHelper) {
        super(context);
        this.launcher = launcher;
        this.screenWidth = screenWidth;
        this.screenHeight = screenHeight;
        this.menuHelper = menuHelper;
        this.bitmap = BitmapFactory.decodeResource((Resources)this.getContext().getResources(), (int)R.drawable.ic_cursor);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (rayServer == null) {
            rayServer = new SocketServer("127.0.0.1", 2332, (server, msg) -> {
                if (server == rayServer) rayTraceResultType = msg;
            });
            rayServer.start();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        dispose();
        super.onDetachedFromWindow();
    }

    public void dispose() {
        cancelGesture();
        if (rayServer != null) {
            rayServer.stop();
            rayServer = null;
        }
        if (rayRequests != null) {
            rayRequests.shutdownNow();
            rayRequests = null;
        }
    }

    private void requestTarget() {
        rayTraceResultType = RAYTRACE_RESULT_TYPE_UNKNOWN;
        if (rayRequests == null) rayRequests = Executors.newSingleThreadExecutor();
        rayRequests.execute(() -> {
            try (DatagramSocket socket = new DatagramSocket()) {
                socket.connect(new InetSocketAddress("127.0.0.1", 2333));
                byte[] bytes = "refresh".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
                socket.send(new DatagramPacket(bytes, bytes.length));
            } catch (java.io.IOException ignored) {
                // Versions without the ray-trace helper use the configured touch mode.
            }
        });
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        this.setMeasuredDimension(this.screenWidth, this.screenHeight);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (menuHelper.gameCursorMode != 0 || bitmap == null) return;
        int x = (int) menuHelper.cursorX, y = (int) menuHelper.cursorY;
        int side = ConvertUtils.dip2px(getContext(), menuHelper.gameMenuSetting.mouseSize);
        source.set(0, 0, bitmap.getWidth(), bitmap.getHeight());
        target.set(x, y, x + side, y + side);
        canvas.drawBitmap(bitmap, source, target, cursorPaint);
    }

    private int holdButton() {
        if (RAYTRACE_RESULT_TYPE_BLOCK.equals(rayTraceResultType)) return 0;
        if (RAYTRACE_RESULT_TYPE_ENTITY.equals(rayTraceResultType)
                || RAYTRACE_RESULT_TYPE_MISS.equals(rayTraceResultType)) return 1;
        return menuHelper.gameMenuSetting.touchMode == 0 ? 0 : 1;
    }

    private void press(int button) {
        if (heldButton != -1) return;
        heldButton = button;
        menuHelper.touches.send(launcher, button, true);
    }

    private void beginMenuPress() {
        menuHelper.syncCursorMode();
        if (pointerID != -1 && !grabbed && directMenu) press(0);
    }

    private void beginHold() {
        menuHelper.syncCursorMode();
        if (!holdPending) return;
        holdPending = false;
        if (pointerID != -1 && lookAllowed && menuHelper.gameMenuSetting.enableTouch
                && menuHelper.touches.allowPadAction(actionStamp)) {
            press(holdButton());
        }
    }

    private void dropItem() {
        menuHelper.syncCursorMode();
        if (pointerID != -1 && heldSlot != -1) {
            InputBridge.sendEvent(launcher, 81, true);
            InputBridge.sendEvent(launcher, 81, false);
        }
    }

    /** Releases only input actually issued by this gesture. Safe on repeated CANCELs. */
    public void cancelGesture() {
        aimID = -1;
        releasePrimary();
    }

    private void releasePrimary() {
        holdPending = false;
        actionOnly = false;
        handler.removeCallbacks(menuPress);
        handler.removeCallbacks(hold);
        handler.removeCallbacks(drop);
        pointerID = -1;
        int button = heldButton, slot = heldSlot;
        heldButton = heldSlot = -1;
        menuHelper.touches.setPadActive(aimID != -1);
        if (button != -1) menuHelper.touches.send(launcher, button, false);
        if (slot != -1) InputBridge.sendEvent(launcher, slot, false);
    }

    // Hit-test once per DOWN, not on every MOVE. A bad guiScale in a modpack
    // must not crash the input thread or change the target half way through a drag.
    private int hotbarKey(float x, float y) {
        float scale = menuHelper.scaleFactor;
        if (menuHelper.gameDir == null || !Float.isFinite(scale) || scale <= 0) return -1;
        int max = Math.max(1, (int) Math.min(screenWidth * scale / 320, screenHeight * scale / 240));
        if (y < screenHeight - 22f * max / scale) return -1;
        MCOptionUtils.load(menuHelper.gameDir);
        String raw = MCOptionUtils.get("guiScale");
        int gui = 0;
        if (raw != null) {
            try { gui = Integer.parseInt(raw.trim()); }
            catch (NumberFormatException ignored) { /* auto */ }
        }
        if (gui < 1 || gui > max) gui = max;
        float unit = gui / scale;
        float left = screenWidth * .5f - 91 * unit;
        if (x < left || x > left + 182 * unit || y < screenHeight - 22 * unit) return -1;
        return 49 + Math.max(0, Math.min(8, (int) ((x - left - unit) / (20 * unit))));
    }

    private boolean canLook(float x) {
        return !menuHelper.gameMenuSetting.disableHalfScreen || x > screenWidth * .5f;
    }

    private void beginPrimary(MotionEvent event, int index, boolean actionOnly) {
        this.actionOnly = actionOnly;
        actionStamp = menuHelper.touches.actionStamp();
        pointerID = event.getPointerId(index);
        downTime = event.getEventTime();
        initialX = lastMoveX = event.getX(index);
        initialY = lastMoveY = event.getY(index);
        moved = false;
        grabbed = menuHelper.gameCursorMode == 1;
        directMenu = !grabbed && menuHelper.gameMenuSetting.mouseMode == 0;
        lookAllowed = grabbed && canLook(initialX);
        if (grabbed) {
            heldSlot = hotbarKey(initialX, initialY);
            if (heldSlot != -1) {
                InputBridge.sendEvent(launcher, heldSlot, true);
                handler.postDelayed(drop, 800L);
            } else if (lookAllowed) {
                menuHelper.touches.setPadActive(true);
                if (menuHelper.gameMenuSetting.enableTouch && menuHelper.touches.allowPadAction(actionStamp)) {
                    requestTarget();
                    holdPending = true;
                    handler.postDelayed(hold, 400L);
                }
            }
        } else if (directMenu) {
            InputBridge.setMenuPointer(menuHelper, initialX, initialY);
            invalidate();
            if (launcher == 2) handler.postDelayed(menuPress, 20L);
            else press(0);
        }
    }

    private void startAim(int id, float x, float y) {
        aimID = id;
        aimX = x;
        aimY = y;
        menuHelper.touches.setPadActive(true);
    }

    private void moveAim(MotionEvent e, int index) {
        float x = e.getX(index), y = e.getY(index);
        InputBridge.moveCamera(menuHelper, x - aimX, y - aimY);
        aimX = x;
        aimY = y;
    }

    private void addFinger(MotionEvent e) {
        if (!grabbed || (pointerID == -1 && aimID == -1)) return;
        int index = e.getActionIndex();
        float x = e.getX(index), y = e.getY(index);
        if (!canLook(x)) return;
        if (aimID != -1) {
            // The dig finger may be put back down while a swipe continues.
            if (pointerID == -1 && menuHelper.gameMenuSetting.enableTouch) {
                beginPrimary(e, index, true);
            }
            return;
        }
        if (heldSlot != -1 || !lookAllowed || heldButton != -1 || actionOnly ||
                (holdPending && menuHelper.touches.allowPadAction(actionStamp))) {
            // The action finger may wobble while the other finger aims.
            // It remains an action finger even if the aim finger lifts first.
            actionOnly = true;
            startAim(e.getPointerId(index), x, y);
        } else if (menuHelper.gameMenuSetting.enableTouch &&
                menuHelper.touches.allowPadAction(actionStamp)) {
            // Already swiping: preserve that pointer and its last position.
            // A new stationary contact can start mining but never clicks on UP.
            startAim(pointerID, lastMoveX, lastMoveY);
            releasePrimary();
            beginPrimary(e, index, true);
        }
    }

    private void move(float x, float y) {
        if (actionOnly && heldSlot == -1) return;
        float dx = x - lastMoveX, dy = y - lastMoveY;
        lastMoveX = x;
        lastMoveY = y;
        if (Math.abs(x - initialX) > 1 || Math.abs(y - initialY) > 1) {
            handler.removeCallbacks(drop);
        }
        if (Math.abs(x - initialX) > 6 || Math.abs(y - initialY) > 6) {
            holdPending = false;
            handler.removeCallbacks(hold);
        }
        if (Math.abs(x - initialX) > 10 || Math.abs(y - initialY) > 10) moved = true;
        if (heldSlot != -1) return;
        if (grabbed) {
            if (lookAllowed) InputBridge.moveCamera(menuHelper, dx, dy);
        } else {
            float speed = menuHelper.gameMenuSetting.mouseSpeed;
            InputBridge.setMenuPointer(menuHelper, directMenu ? x : menuHelper.cursorX + dx * speed,
                    directMenu ? y : menuHelper.cursorY + dy * speed);
            invalidate();
        }
    }

    private void finish(MotionEvent event, int index) {
        float x = event.getX(index), y = event.getY(index);
        boolean tap = !actionOnly && (!grabbed || menuHelper.touches.allowPadAction(actionStamp))
                && heldSlot == -1 && !moved && heldButton == -1
                && event.getEventTime() - downTime <= 200L
                && Math.abs(x - initialX) <= 10 && Math.abs(y - initialY) <= 10;
        // Some devices deliver the final displacement only in UP. Use only
        // the residual, never the whole distance since DOWN a second time.
        if ((directMenu || !tap) && (x != lastMoveX || y != lastMoveY)) move(x, y);
        if (directMenu) {
            // UP can arrive before the 20 ms task. Emit one balanced click,
            // never a release followed by a delayed press.
            if (heldButton == -1) beginMenuPress();
        } else if (tap && !grabbed) {
            InputBridge.setMenuPointer(menuHelper, menuHelper.cursorX, menuHelper.cursorY);
            press(0);
        } else if (tap && lookAllowed && menuHelper.gameMenuSetting.enableTouch
                && menuHelper.touches.allowPadAction(actionStamp)) {
            press(1 - holdButton());
        }
        releasePrimary();
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (menuHelper.editMode) {
            cancelGesture();
            return true;
        }
        menuHelper.syncCursorMode();
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_CANCEL) {
            cancelGesture();
        } else if (action == MotionEvent.ACTION_DOWN) {
            cancelGesture();
            beginPrimary(event, event.getActionIndex(), false);
        } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
            addFinger(event);
        } else if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP
                || action == MotionEvent.ACTION_POINTER_UP) {
            int lifted = action == MotionEvent.ACTION_MOVE ? -1 : event.getPointerId(event.getActionIndex());
            if (aimID != -1) {
                int i = event.findPointerIndex(aimID);
                if (i >= 0) moveAim(event, i);
                if (i < 0 || lifted == aimID) {
                    aimID = -1;
                    menuHelper.touches.setPadActive(false);
                }
            }
            if (pointerID != -1) {
                int i = event.findPointerIndex(pointerID);
                if (i < 0) releasePrimary();
                else if (lifted == pointerID) finish(event, i);
                else if (action == MotionEvent.ACTION_MOVE) move(event.getX(i), event.getY(i));
            }
            if (action == MotionEvent.ACTION_UP) cancelGesture();
        }
        return true;
    }
}
