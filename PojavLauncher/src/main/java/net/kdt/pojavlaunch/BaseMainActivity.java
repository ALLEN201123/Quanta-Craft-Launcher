package net.kdt.pojavlaunch;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.TextureView;
import androidx.appcompat.app.AppCompatActivity;
import java.util.Vector;
import net.kdt.pojavlaunch.function.PojavCallback;
import net.kdt.pojavlaunch.utils.JREUtils;
import net.kdt.pojavlaunch.utils.Tools;
import org.lwjgl.glfw.CallbackBridge;

/* loaded from: classes2.dex */
public class BaseMainActivity extends AppCompatActivity implements TextureView.SurfaceTextureListener {
    public static boolean isInputStackCall;
    public TextureView minecraftGLView;
    public PojavCallback pojavCallback;
    public float scaleFactor = 1.0f;
    private boolean picOutputNotified = false;
    private final Handler mouseModeHandler = new Handler(Looper.getMainLooper());
    private boolean trackingGrab;
    private CallbackBridge.GrabState appliedGrab;
    private final Runnable refreshGrab = this::refreshGrabOnUi;
    private final CallbackBridge.GrabStateListener grabListener =
            ignored -> mouseModeHandler.post(refreshGrab);

    private void refreshGrabOnUi() {
        mouseModeHandler.removeCallbacks(refreshGrab);
        if (!trackingGrab) return;
        CallbackBridge.GrabState now = CallbackBridge.getGrabState();
        if (now != appliedGrab && pojavCallback != null) {
            appliedGrab = now;
            // PojavCallback mode 0 means grab; MenuHelper uses the opposite convention.
            pojavCallback.onCursorModeChange(now.grabbed ? 0 : 1);
        }
        if (!CallbackBridge.hasGrabPush()) {
            mouseModeHandler.postDelayed(refreshGrab, 16L);
        }
    }

    @Override // android.view.TextureView.SurfaceTextureListener
    public boolean onSurfaceTextureDestroyed(SurfaceTexture surfaceTexture) {
        return false;
    }

    /* JADX INFO: Access modifiers changed from: protected */
    public void init(String str, boolean z) {
        isInputStackCall = z;
        CallbackBridge.nativeSetUseInputStackQueue(z);
        TextureView textureView = (TextureView) findViewById(R.id.main_game_render_view);
        this.minecraftGLView = textureView;
        textureView.setOpaque(true);
        this.minecraftGLView.setSurfaceTextureListener(this);
    }

    @Override // android.view.TextureView.SurfaceTextureListener
    public void onSurfaceTextureAvailable(SurfaceTexture surfaceTexture, int i, int i2) {
        startMouseThread();
        this.pojavCallback.onSurfaceTextureAvailable(surfaceTexture, i, i2);
    }

    @Override // android.view.TextureView.SurfaceTextureListener
    public void onSurfaceTextureSizeChanged(SurfaceTexture surfaceTexture, int i, int i2) {
        this.pojavCallback.onSurfaceTextureSizeChanged(surfaceTexture, i, i2);
    }

    @Override // android.view.TextureView.SurfaceTextureListener
    public void onSurfaceTextureUpdated(SurfaceTexture surfaceTexture) {
        if (this.picOutputNotified) {
            return;
        }
        this.picOutputNotified = true;
        Log.i("jrelog", "[画面切换] 游戏首帧到达（onSurfaceTextureUpdated）");
        this.pojavCallback.onPicOutput();
    }

    public void resetPicOutputFlag() {
        this.picOutputNotified = false;
    }

    public static void onExit(Context context, int i) {
        ((BaseMainActivity) context).pojavCallback.onExit(i);
    }

    public void startGame(final String str, final String str2, boolean z, final Vector<String> vector, final String str3, final String str4, final String str5) {
        this.picOutputNotified = false;
        Thread thread = new Thread(new Runnable() { // from class: net.kdt.pojavlaunch.BaseMainActivity$$ExternalSyntheticLambda3
            @Override // java.lang.Runnable
            public final void run() {
                BaseMainActivity.this.m2268lambda$startGame$2$netkdtpojavlaunchBaseMainActivity(str, str2, str3, vector, str4, str5);
            }
        }, "JVM Main thread");
        thread.setPriority(10);
        thread.start();
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    /* renamed from: lambda$startGame$2$net-kdt-pojavlaunch-BaseMainActivity, reason: not valid java name */
    public /* synthetic */ void m2268lambda$startGame$2$netkdtpojavlaunchBaseMainActivity(String str, String str2, String str3, Vector vector, String str4, String str5) {
        runOnUiThread(new Runnable() { // from class: net.kdt.pojavlaunch.BaseMainActivity$$ExternalSyntheticLambda1
            @Override // java.lang.Runnable
            public final void run() {
                BaseMainActivity.this.m2266lambda$startGame$0$netkdtpojavlaunchBaseMainActivity();
            }
        });
        try {
            JREUtils.redirectAndPrintJRELog(this);
        } catch (Throwable th) {
            Log.w("jrelog-logcat", "redirectAndPrintJRELog failed, continue launching anyway", th);
        }
        try {
            Tools.launchMinecraft(this, str, str2, str3, vector, str4, str5);
        } catch (Throwable th2) {
            th2.printStackTrace();
            runOnUiThread(new Runnable() { // from class: net.kdt.pojavlaunch.BaseMainActivity$$ExternalSyntheticLambda4
                @Override // java.lang.Runnable
                public final void run() {
                    BaseMainActivity.this.m2267lambda$startGame$1$netkdtpojavlaunchBaseMainActivity(th2);
                }
            });
        }
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    /* renamed from: lambda$startGame$0$net-kdt-pojavlaunch-BaseMainActivity, reason: not valid java name */
    public /* synthetic */ void m2266lambda$startGame$0$netkdtpojavlaunchBaseMainActivity() {
        this.pojavCallback.onStart();
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    /* renamed from: lambda$startGame$1$net-kdt-pojavlaunch-BaseMainActivity, reason: not valid java name */
    public /* synthetic */ void m2267lambda$startGame$1$netkdtpojavlaunchBaseMainActivity(Throwable th) {
        this.pojavCallback.onError(new Exception(th));
    }

    public void startMouseThread() {
        // Surface recreation must not start another immortal polling thread.
        if (trackingGrab) return;
        trackingGrab = true;
        CallbackBridge.setGrabStateListener(grabListener);
        refreshGrabOnUi();
    }

    @Override
    protected void onDestroy() {
        if (trackingGrab) {
            trackingGrab = false;
            CallbackBridge.removeGrabStateListener(grabListener);
            mouseModeHandler.removeCallbacks(refreshGrab);
        }
        super.onDestroy();
    }

    /* JADX INFO: Access modifiers changed from: protected */
    @Override // androidx.appcompat.app.AppCompatActivity, androidx.fragment.app.FragmentActivity, android.app.Activity
    public void onStart() {
        super.onStart();
        CallbackBridge.nativeSetWindowAttrib(131076, 1);
    }

    /* JADX INFO: Access modifiers changed from: protected */
    @Override // androidx.appcompat.app.AppCompatActivity, androidx.fragment.app.FragmentActivity, android.app.Activity
    public void onStop() {
        CallbackBridge.nativeSetWindowAttrib(131076, 0);
        super.onStop();
    }

    @Override // android.app.Activity, android.view.Window.Callback
    public void onWindowFocusChanged(boolean z) {
        super.onWindowFocusChanged(z);
        if (z) {
            getWindow().getDecorView().setSystemUiVisibility(5894);
        }
    }

    /* JADX INFO: Access modifiers changed from: protected */
    @Override // androidx.appcompat.app.AppCompatActivity, androidx.fragment.app.FragmentActivity, android.app.Activity
    public void onPostResume() {
        super.onPostResume();
        TextureView textureView = this.minecraftGLView;
        if (textureView == null || textureView.getSurfaceTexture() == null) {
            return;
        }
        this.minecraftGLView.post(new Runnable() { // from class: net.kdt.pojavlaunch.BaseMainActivity$$ExternalSyntheticLambda0
            @Override // java.lang.Runnable
            public final void run() {
                BaseMainActivity.this.m2265lambda$onPostResume$4$netkdtpojavlaunchBaseMainActivity();
            }
        });
    }

    /* JADX INFO: Access modifiers changed from: package-private */
    /* renamed from: lambda$onPostResume$4$net-kdt-pojavlaunch-BaseMainActivity, reason: not valid java name */
    public /* synthetic */ void m2265lambda$onPostResume$4$netkdtpojavlaunchBaseMainActivity() {
        this.pojavCallback.onSurfaceTextureSizeChanged(this.minecraftGLView.getSurfaceTexture(), this.minecraftGLView.getWidth(), this.minecraftGLView.getHeight());
    }
}
