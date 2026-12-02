package com.qcl.launcher.skin.gltf

import android.annotation.SuppressLint
import android.util.Log
import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.os.Handler
import android.os.HandlerThread
import android.util.AttributeSet
import android.view.Choreographer
import android.view.MotionEvent
import android.view.TextureView
import android.view.ViewConfiguration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/**
 * 皮肤 3D 预览容器（TextureView + EGL14 + 独立渲染线程），
 * 替代旧 GLSurfaceView 实现：setOpaque(false) 参与视图层级透明合成，
 * Choreographer 驱动 vsync 步进的连续渲染（等价 RENDERMODE_CONTINUOUSLY）。
 *
 * 生命周期：onResume/onPause 控制帧循环（surface 未就绪时记忆状态）；
 * surface 销毁时在 UI 线程同步等待渲染线程释放 EGL，避免SurfaceTexture 过早释放。
 * 手势与旧版一致：单指拖动旋转、双指捏合缩放（0.7~2.0）。
 */
class SkinViewer @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : TextureView(context, attrs), TextureView.SurfaceTextureListener {

    private var renderer: SkinRenderer? = null
    private var density = 1f

    /** 双击模型回调（UI 线程，SAM 接口便于 Java 侧 lambda 调用） */
    fun interface OnDoubleClickListener {
        fun onDoubleClick()
    }

    var onDoubleClick: OnDoubleClickListener? = null

    // 触摸状态（仅 UI 线程访问）
    private var previousX = 0f
    private var previousY = 0f
    private var primaryPointerId = 0
    private var secondaryPointerId = 0
    private var pinchStartDistance = 0.0
    private var pinchStartScale = 1f

    // ★ 1.6.6：双指点击（照 FCL SkinViewer 的 onTwoFingerTap）——
    //   FCL 用「两指同时按一下」打开动画选择窗，这里保持一致。
    private var twoFingerGesture = false
    private var twoFingerMoved = false
    private var twoFingerDownTime = 0L


    /** 双指点击回调（打开动画选择弹窗用）。 */
    var onTwoFingerTap: (() -> Unit)? = null

    /** Java 侧入口：设置双指点击回调。 */
    fun setOnTwoFingerTap(listener: Runnable?) {
        onTwoFingerTap = if (listener == null) null else ({ listener.run() })
    }
    private var lastTapTime = 0L
    private var lastTapX = 0f
    private var lastTapY = 0f
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    // 渲染线程（renderHandler 仅在 renderThread 非 null 时有效）
    private var renderThread: HandlerThread? = null
    private var renderHandler: Handler? = null
    private var choreographer: Choreographer? = null
    private var frameCallback: Choreographer.FrameCallback? = null
    private var lastFrameNanos = 0L

    @Volatile
    private var frameLoopRunning = false

    @Volatile
    private var resumeRequested = false

    // EGL 资源（仅渲染线程访问）
    private var eglDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface = EGL14.EGL_NO_SURFACE

    init {
        isOpaque = false
        isClickable = true
        surfaceTextureListener = this
    }

    /** 绑定渲染器与手势密度（须在 surface 可用前调用） */
    fun setRenderer(renderer: SkinRenderer, density: Float) {
        this.renderer = renderer
        this.density = density
    }

    fun onResume() {
        resumeRequested = true
        renderHandler?.post { startFrameLoop() }
    }

    fun onPause() {
        resumeRequested = false
        renderHandler?.post { stopFrameLoop() }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        try {
            if (event.pointerCount == 1) {
                val x = event.x
                val y = event.y
                if (event.action == MotionEvent.ACTION_DOWN) {
                    // 双击检测：两次按下间隔短且位置接近
                    val now = System.currentTimeMillis()
                    val dx = x - lastTapX
                    val dy = y - lastTapY
                    if (now - lastTapTime < DOUBLE_TAP_INTERVAL && dx * dx + dy * dy < touchSlop * touchSlop) {
                        lastTapTime = 0L
                        onDoubleClick?.onDoubleClick()
                    } else {
                        lastTapTime = now
                        lastTapX = x
                        lastTapY = y
                    }
                }
                if (event.action == MotionEvent.ACTION_DOWN) {
                    // ★ 1.6.6：用 postDelayed 判定长按 ——
                    //   不能靠 ACTION_MOVE：手指按住不动时系统**不会**持续发 MOVE，
                    //   靠 MOVE 检查永远等不到超时。
                    longPressFired = false
                    longPressDownX = event.rawX
                    longPressDownY = event.rawY
                    postDelayed(longPressRunnable, LONG_PRESS_MS)
                    // ★ 1.6.6：按下去就先压一下（照 FCL 的 squashTap）——
                    //   玩家点人物时，模型像有弹性似的被按下去再弹回来。
                    //   ★ 不加「是否可能双击」的判断：FCL 也是按下即压，
                    //     双击时压两次反而更像「连续戳了两下」，手感更对。
                    renderer?.squashTap()
                }
                if (event.action == MotionEvent.ACTION_MOVE) {
                    // ★ 1.6.6：手指一旦移动超过阈值，取消长按（这变成拖拽旋转了）
                    val mdx = event.rawX - longPressDownX
                    val mdy = event.rawY - longPressDownY
                    if (mdx * mdx + mdy * mdy > touchSlop * touchSlop * 4) {
                        removeCallbacks(longPressRunnable)
                    }
                    renderer?.rotateStep((x - previousX) / density, (y - previousY) / density)
                }
                previousX = x
                previousY = y
            } else if (event.pointerCount == 2) {
                // ★ 1.6.6：双指点击检测（照 FCL）——
                //   两指几乎同时按下、且没有移动 → 判定为 tap，不当作缩放。
                if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                    twoFingerGesture = true
                    twoFingerMoved = false
                    twoFingerDownTime = event.eventTime
                }
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN ->
                        primaryPointerId = event.getPointerId(event.actionIndex)

                    MotionEvent.ACTION_POINTER_DOWN -> {
                        secondaryPointerId = event.getPointerId(event.actionIndex)
                        val deltaX = event.getX(event.findPointerIndex(primaryPointerId)) -
                                event.getX(event.findPointerIndex(secondaryPointerId))
                        val deltaY = event.getY(event.findPointerIndex(primaryPointerId)) -
                                event.getY(event.findPointerIndex(secondaryPointerId))
                        pinchStartDistance = sqrt((deltaX * deltaX + deltaY * deltaY).toDouble())
                        pinchStartScale = renderer?.getScale() ?: 1f
                    }

                    MotionEvent.ACTION_POINTER_UP,
                    MotionEvent.ACTION_UP -> {
                        // ★ 1.6.6：双指几乎同时按下、且没移动过 → 判定为「双指点击」
                        //   时间窗与位移判定照 FCL：300ms 内、位移未超 touchSlop。
                        if (twoFingerGesture && !twoFingerMoved &&
                            event.eventTime - twoFingerDownTime < TWO_FINGER_TAP_INTERVAL
                        ) {
                            onTwoFingerTap?.invoke()
                        }
                        twoFingerGesture = false
                    }

                    MotionEvent.ACTION_MOVE -> {
                        val deltaX = event.getX(event.findPointerIndex(primaryPointerId)) -
                                event.getX(event.findPointerIndex(secondaryPointerId))
                        val deltaY = event.getY(event.findPointerIndex(primaryPointerId)) -
                                event.getY(event.findPointerIndex(secondaryPointerId))
                        val distance = sqrt((deltaX * deltaX + deltaY * deltaY).toDouble())
                        val delta = (distance - pinchStartDistance).toFloat()
                        // 双指移动过 → 不再是 tap，按缩放处理
                        if (kotlin.math.abs(delta) > touchSlop) {
                            twoFingerMoved = true
                        }
                        val diagonal = sqrt((width * width + height * height).toDouble()).toFloat()
                        renderer?.setScale(pinchStartScale + delta / diagonal)
                    }
                }
            }
        } catch (_: Throwable) {
        }
        // 抬手后取消未触发的长按
        if (event.action == MotionEvent.ACTION_UP || event.action == MotionEvent.ACTION_CANCEL) {
            removeCallbacks(longPressRunnable)
        }
        return true
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        startRenderThread(surface, width, height)
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        renderHandler?.post { renderer?.onSurfaceChanged(width, height) }
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        stopRenderThread()
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
    }

    // ---- 渲染线程管理 ----

    private fun startRenderThread(surface: SurfaceTexture, width: Int, height: Int) {
        val thread = HandlerThread("SkinRenderThread")
        thread.start()
        renderThread = thread
        val handler = Handler(thread.looper)
        renderHandler = handler
        handler.post {
            if (!initEGL(surface)) {
                Log.w("QCLSkin", "SkinViewer: EGL init failed")
                releaseRenderThread()
                return@post
            }
            renderer?.onSurfaceCreated()
            renderer?.onSurfaceChanged(width, height)
            setupFrameLoop()
            if (resumeRequested) {
                startFrameLoop()
            }
        }
    }

    private fun stopRenderThread() {
        val thread = renderThread ?: return
        renderThread = null
        val handler = renderHandler
        renderHandler = null
        // 等渲染线程释放完 EGL 再让框架回收 SurfaceTexture
        val latch = CountDownLatch(1)
        handler?.post {
            stopFrameLoop()
            releaseEGL()
            latch.countDown()
            // 在渲染线程内先取消 vsync 调度再自行退出，
            // 避免 UI 线程 quitSafely 与渲染线程 vsync 投递竞争导致 Choreographer 死线程崩溃
            thread.quitSafely()
        }
        try {
            latch.await(1, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
        }
    }

    /** EGL 初始化失败时由渲染线程自行清理退出 */
    private fun releaseRenderThread() {
        stopFrameLoop()
        releaseEGL()
        renderThread?.quitSafely()
        renderThread = null
        renderHandler = null
    }

    private fun initEGL(surface: SurfaceTexture): Boolean {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) {
            return false
        }
        val version = IntArray(2)
        if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
            return false
        }
        val configAttribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, 16,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val counts = IntArray(1)
        if (!EGL14.eglChooseConfig(
                eglDisplay,
                configAttribs,
                0,
                configs,
                0,
                1,
                counts,
                0
            ) || counts[0] == 0
        ) {
            return false
        }
        val contextAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        eglContext =
            EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
        if (eglContext == EGL14.EGL_NO_CONTEXT) {
            return false
        }
        eglSurface = EGL14.eglCreateWindowSurface(
            eglDisplay,
            configs[0],
            surface,
            intArrayOf(EGL14.EGL_NONE),
            0
        )
        if (eglSurface == EGL14.EGL_NO_SURFACE) {
            return false
        }
        return EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
    }

    private fun releaseEGL() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(
                eglDisplay,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_CONTEXT
            )
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, eglSurface)
            }
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(eglDisplay, eglContext)
            }
        }
        eglSurface = EGL14.EGL_NO_SURFACE
        eglContext = EGL14.EGL_NO_CONTEXT
        EGL14.eglReleaseThread()
        eglDisplay = EGL14.EGL_NO_DISPLAY
    }

    // ---- 帧循环（渲染线程） ----

    private fun setupFrameLoop() {
        val choreographer = Choreographer.getInstance()
        this.choreographer = choreographer
        val callback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (frameLoopRunning) {
                    // 帧率上限 60：距上一渲染帧不足帧间隔时跳过本次 vsync（高刷新率屏幕下生效）
                    if (lastFrameNanos == 0L || frameTimeNanos - lastFrameNanos >= FRAME_INTERVAL_NANOS) {
                        val delta = if (lastFrameNanos == 0L) {
                            1f / 60f
                        } else {
                            (frameTimeNanos - lastFrameNanos) / 1_000_000_000f
                        }
                        lastFrameNanos = frameTimeNanos
                        try {
                            renderer?.onDrawFrame(delta)
                            if (!EGL14.eglSwapBuffers(eglDisplay, eglSurface)) {
                                // surface 已失效，停止出帧
                                stopFrameLoop()
                                return
                            }
                        } catch (e: Throwable) {
                            Log.w("QCLSkin", "SkinViewer: render frame failed: $e")
                        }
                    }
                    if (frameLoopRunning) {
                        choreographer.postFrameCallback(this)
                    }
                }
            }
        }
        frameCallback = callback
    }

    private fun startFrameLoop() {
        val callback = frameCallback ?: return
        if (frameLoopRunning) {
            return
        }
        frameLoopRunning = true
        lastFrameNanos = 0L
        choreographer?.postFrameCallback(callback)
    }

    private fun stopFrameLoop() {
        frameLoopRunning = false
        frameCallback?.let { choreographer?.removeFrameCallback(it) }
    }

    // ★ 1.6.6：长按检测（按住 500ms 不动 → 算长按）。
    //   FCL 用双指点击；但模拟器/单指操作时双指不好触发，
    //   所以额外支持长按 —— 两条路都能打开动作面板。
    private var longPressFired = false
    private var longPressDownX = 0f
    private var longPressDownY = 0f

    /** 长按触发的动作：与双指点击走同一个回调（打开动作面板）。 */
    private val longPressRunnable = Runnable {
        if (!longPressFired) {
            longPressFired = true
            onTwoFingerTap?.invoke()
        }
    }


    companion object {
    /** 双指点击的时间窗（毫秒），照 FCL 的 TAP_INTERVAL。 */
        private const val TWO_FINGER_TAP_INTERVAL = 300L

        /** 长按判定阈值（毫秒）。500ms 与系统长按一致。 */
        private const val LONG_PRESS_MS = 500L

        private const val DOUBLE_TAP_INTERVAL = 300L

        /** 帧率上限 60fps 的帧间隔（略低于 16.67ms，容忍 vsync 时间戳抖动） */
        private const val FRAME_INTERVAL_NANOS = 16_000_000L
    }
}
