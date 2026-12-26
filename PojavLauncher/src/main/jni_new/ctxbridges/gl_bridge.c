#include <EGL/egl.h>
#include <android/log.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <string.h>
#include <malloc.h>
#include <stdlib.h>
#include <dlfcn.h>
#include <stdbool.h>
#include <unistd.h>
#include "environ/environ.h"
#include "gl_bridge.h"
#include "egl_loader.h"
#include "log.h"

//
// Created by maks on 17.09.2022.
//

static const char *g_LogTag = "GLBridge";
static __thread gl_render_window_t *currentBundle;
static EGLDisplay g_EglDisplay;

// ★★★★★ 1.6.0：**SFPEW 兼容层转发**（照 FCL 1.3.4.4 ctxbridges/gl_bridge.c）。
//
//   为什么必须包一层：QCL 原来所有调用点都**直接**用 eglMakeCurrent_p / eglSwapBuffers_p，
//   于是 SFPEW 包装层即使被 dlopen 了也拿不到调用 —— 它必须**看到**每一次
//   makeCurrent 与 swap 才能：
//     · 记录线程本地上下文（SFPEW_RELAXED_CONTEXT 的严格/宽松模式据此判定）；
//     · 在 swap 前把积攒的立即模式批次（glBegin/glEnd）翻译并提交给后端 GLES。
//   这就是「给老版本补固定管线」的实际落地点，改 Java 或只注入 env 都不会生效。
//
//   未启用兼容层时 sfpew_* 恒为 NULL → 原样回落系统 EGL，行为与改动前完全一致。
static EGLBoolean bridge_eglMakeCurrent(EGLDisplay dpy, EGLSurface draw, EGLSurface read, EGLContext ctx) {
    if (sfpew_eglMakeCurrent_p != NULL) return sfpew_eglMakeCurrent_p(dpy, draw, read, ctx);
    return eglMakeCurrent_p(dpy, draw, read, ctx);
}

static EGLBoolean bridge_eglSwapBuffers(EGLDisplay dpy, EGLSurface draw) {
    if (sfpew_eglSwapBuffers_p != NULL) return sfpew_eglSwapBuffers_p(dpy, draw);
    return eglSwapBuffers_p(dpy, draw);
}

// 建/毁上下文同样经包装层：逐上下文自动开关以「包装层看到建上下文请求」为前提；
// 包装库缺入口（NULL）时回落底座，避免「包装层创建、底座销毁」的所有权错配。
static EGLContext bridge_eglCreateContext(EGLDisplay dpy, EGLConfig config, EGLContext share, const EGLint *attrib_list) {
    if (sfpew_eglCreateContext_p != NULL) return sfpew_eglCreateContext_p(dpy, config, share, attrib_list);
    return eglCreateContext_p(dpy, config, share, attrib_list);
}

static EGLBoolean bridge_eglDestroyContext(EGLDisplay dpy, EGLContext ctx) {
    if (sfpew_eglDestroyContext_p != NULL) return sfpew_eglDestroyContext_p(dpy, ctx);
    return eglDestroyContext_p(dpy, ctx);
}

bool gl_init() {
    g_EglDisplay = EGL_NO_DISPLAY;
    __android_log_print(ANDROID_LOG_ERROR, "QCL_DBG", "gl_init: enter, calling dlsym_EGL");
    if (!dlsym_EGL()) {
        __android_log_print(ANDROID_LOG_ERROR, "QCL_DBG", "gl_init: dlsym_EGL failed");
        return false;
    }
    __android_log_print(ANDROID_LOG_ERROR, "QCL_DBG", "gl_init: dlsym_EGL OK, calling eglGetDisplay_p=%p", eglGetDisplay_p);
    // ★ 1.1.0：调用前防崩检查
    if (!eglGetDisplay_p || !eglInitialize_p || !eglGetError_p || !eglChooseConfig_p ||
            !eglGetConfigAttrib_p || !eglBindAPI_p || !eglCreateWindowSurface_p ||
            !eglDestroySurface_p || (!eglMakeCurrent_p && !sfpew_eglMakeCurrent_p) ||
            (!eglCreateContext_p && !sfpew_eglCreateContext_p) ||
            (!eglSwapBuffers_p && !sfpew_eglSwapBuffers_p)) {
        __android_log_print(ANDROID_LOG_ERROR, g_LogTag, "GLBridge: required EGL entry missing");
        return false;
    }
    g_EglDisplay = eglGetDisplay_p(EGL_DEFAULT_DISPLAY);
    if (g_EglDisplay == EGL_NO_DISPLAY) {
        __android_log_print(ANDROID_LOG_ERROR, g_LogTag, "%s",
                            "eglGetDisplay_p(EGL_DEFAULT_DISPLAY) returned EGL_NO_DISPLAY");
        return false;
    }
    if (eglInitialize_p(g_EglDisplay, 0, 0) != EGL_TRUE) {
        __android_log_print(ANDROID_LOG_ERROR, g_LogTag, "eglInitialize_p() failed: %04x",
                            eglGetError_p());
        g_EglDisplay = EGL_NO_DISPLAY;
        return false;
    }
    return true;
}

gl_render_window_t *gl_get_current() {
    return currentBundle;
}

static void gl4esi_get_display_dimensions(int *width, int *height) {
    if (!currentBundle || !currentBundle->surface || !eglQuerySurface_p) goto zero;
    EGLSurface surface = currentBundle->surface;
    // Fetch dimensions from the EGL surface - the most reliable way
    EGLBoolean result_width = eglQuerySurface_p(g_EglDisplay, surface, EGL_WIDTH, width);
    EGLBoolean result_height = eglQuerySurface_p(g_EglDisplay, surface, EGL_HEIGHT, height);
    if (!result_width || !result_height) goto zero;
    return;

    zero:
    // No idea what to do, but feeding gl4es incorrect or non-initialized dimensions may be
    // a bad idea. Set to zero in case of errors.
    *width = 0;
    *height = 0;
}

gl_render_window_t *gl_init_context(gl_render_window_t *share) {
    if (g_EglDisplay == EGL_NO_DISPLAY) return NULL;
    gl_render_window_t *bundle = calloc(1, sizeof(*bundle));
    if (!bundle) return NULL;
    EGLint egl_attributes[] = {EGL_BLUE_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_RED_SIZE, 8, EGL_ALPHA_SIZE,
                               8, EGL_DEPTH_SIZE, 24, EGL_SURFACE_TYPE,
                               EGL_WINDOW_BIT | EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE,
                               EGL_OPENGL_ES2_BIT, EGL_NONE};
    EGLint num_configs = 0;

    if (eglChooseConfig_p(g_EglDisplay, egl_attributes, NULL, 0, &num_configs) != EGL_TRUE) {
        __android_log_print(ANDROID_LOG_ERROR, g_LogTag, "eglChooseConfig_p() failed: %04x",
                            eglGetError_p());
        free(bundle);
        return NULL;
    }
    if (num_configs == 0) {
        __android_log_print(ANDROID_LOG_ERROR, g_LogTag, "%s",
                            "eglChooseConfig_p() found no matching config");
        free(bundle);
        return NULL;
    }

    // Get the first matching config
    if (!eglChooseConfig_p(g_EglDisplay, egl_attributes, &bundle->config, 1, &num_configs) ||
            num_configs <= 0 || !bundle->config ||
            !eglGetConfigAttrib_p(g_EglDisplay, bundle->config, EGL_NATIVE_VISUAL_ID, &bundle->format)) {
        __android_log_print(ANDROID_LOG_ERROR, g_LogTag, "GLBridge: unusable EGL config");
        free(bundle);
        return NULL;
    }

    {
        EGLBoolean bindResult;
        // ★★★ 1.1.0 QCL：getenv 可能返回 NULL（ng_gl4es/zink 等路径下 LIBGL_* 未必设置），
        // 原版 strncmp(NULL,...) 会 SIGSEGV。加空值兜底。
        const char *glRenderer = getenv("POJAV_RENDERER");
        if (glRenderer != NULL && strncmp(glRenderer, "opengles3_desktopgl", 19) == 0) {
            printf("EGLBridge: Binding to desktop OpenGL\n");
            bindResult = eglBindAPI_p(EGL_OPENGL_API);
        } else {
            printf("EGLBridge: Binding to OpenGL ES\n");
            bindResult = eglBindAPI_p(EGL_OPENGL_ES_API);
        }
        if (!bindResult) {
            printf("EGLBridge: bind failed: %04x\n", eglGetError_p());
            free(bundle);
            return NULL;
        }
    }

    const char *libglEsEnv = getenv("LIBGL_ES");
    int libgl_es = libglEsEnv != NULL ? (int) strtol(libglEsEnv, NULL, 0) : 2; // ★ 1.1.0 QCL：NULL 兜底
    if (libgl_es < 1 || libgl_es > INT16_MAX) libgl_es = 2;
    const EGLint egl_context_attributes[] = {EGL_CONTEXT_CLIENT_VERSION, libgl_es, EGL_NONE};
    bundle->context = bridge_eglCreateContext(g_EglDisplay, bundle->config,
                                              share == NULL ? EGL_NO_CONTEXT : share->context,
                                              egl_context_attributes);

    if (bundle->context == EGL_NO_CONTEXT) {
        __android_log_print(ANDROID_LOG_ERROR, g_LogTag,
                            "eglCreateContext_p() finished with error: %04x",
                            eglGetError_p());
        free(bundle);
        return NULL;
    }
    return bundle;
}

void gl_swap_surface(gl_render_window_t *bundle) {
    /*
     * In some cases (see MinecraftGLSurface.start(), android kills the surface automatically for
     * us, if we try to release/destroy it, we SIGSEGV. Check if we are -19x-19 or some other
     * invalid value and skip the release because Android decided to handle releasing it for us.
     * This goes against every piece of documentation I have ever seen but who actually reads those?
     *
     * Some drivers take forever to properly destroy the surface, they do it part at a time or
     * some other garbage while SIGSEGVing us if we try releasing while they're in the middle of
     * turning the surface dead. This makes the width and height make it look valid when it actually
     * isn't so we wait for them and hope there is no race condition of both us and Android trying
     * to release the surface. This seems driver dependent as AVD and Waydroid do not need 0.75s
     * to set the bloody height and width to their proper values. They just do it, instantly.
     */
    if (!bundle) return;
    // The driver workaround is for a dying native surface, not the first
    // frame or a 1x1 pbuffer. There is nothing to wait for at startup.
    bool releaseSurface = true;
    if (bundle->nativeSurface) {
        usleep(750000);
        ANativeWindow *old = bundle->nativeSurface;
        releaseSurface = ANativeWindow_getWidth(old) > 0 && ANativeWindow_getHeight(old) > 0;
        if (releaseSurface) ANativeWindow_release(old);
        bundle->nativeSurface = NULL;
    }
    if (releaseSurface && bundle->surface) eglDestroySurface_p(g_EglDisplay, bundle->surface);
    bundle->surface = EGL_NO_SURFACE;
    if (bundle->newNativeSurface != NULL) {
        FCL_LOG("Switching to new native surface");
        bundle->nativeSurface = bundle->newNativeSurface;
        bundle->newNativeSurface = NULL;
        ANativeWindow_acquire(bundle->nativeSurface);
        if (ANativeWindow_setBuffersGeometry(bundle->nativeSurface, 0, 0, bundle->format) == 0) {
            bundle->surface = eglCreateWindowSurface_p(g_EglDisplay, bundle->config,
                                                       bundle->nativeSurface, NULL);
        }
        if (!bundle->surface) {
            ANativeWindow_release(bundle->nativeSurface);
            bundle->nativeSurface = NULL;
        }
    } else {
        __android_log_print(ANDROID_LOG_ERROR, g_LogTag,
                            "No new native surface, switching to 1x1 pbuffer");
        bundle->nativeSurface = NULL;
        const EGLint pbuffer_attrs[] = {EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE};
        if (eglCreatePbufferSurface_p)
            bundle->surface = eglCreatePbufferSurface_p(g_EglDisplay, bundle->config, pbuffer_attrs);
    }
    //eglMakeCurrent_p(g_EglDisplay, bundle->surface, bundle->surface, bundle->context);
}

void gl_make_current(gl_render_window_t *bundle) {
    if (bundle == NULL) {
        if (bridge_eglMakeCurrent(g_EglDisplay, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)) {
            currentBundle = NULL;
        }
        return;
    }
    bool hasSetMainWindow = false;
    if (pojav_environ->mainWindowBundle == NULL) {
        pojav_environ->mainWindowBundle = (basic_render_window_t *) bundle;
        __android_log_print(ANDROID_LOG_INFO, g_LogTag, "Main window bundle is now %p",
                            pojav_environ->mainWindowBundle);
        pojav_environ->mainWindowBundle->newNativeSurface = pojav_environ->pojavWindow;
        hasSetMainWindow = true;
    }
    __android_log_print(ANDROID_LOG_INFO, g_LogTag,
                        "Making current, surface=%p, nativeSurface=%p, newNativeSurface=%p",
                        bundle->surface, bundle->nativeSurface, bundle->newNativeSurface);
    if (bundle->surface == NULL) { //it likely will be on the first run
        gl_swap_surface(bundle);
    }
    if (bundle->surface && bridge_eglMakeCurrent(g_EglDisplay, bundle->surface, bundle->surface, bundle->context)) {
        currentBundle = bundle;
        // ★★★ 2026-09-17：swap interval 在这里设（EGL display/context 已就绪）。
        // 不能放在 pojavInit 里：那时 g_EglDisplay 还是 NULL。
        // 也不能不设：MuMu 无真实 vsync 信号，默认 interval=1 会让 eglSwapBuffers 长等。
        gl_swap_interval(0);
    } else {
        if (hasSetMainWindow) {
            pojav_environ->mainWindowBundle->newNativeSurface = NULL;
            gl_swap_surface((gl_render_window_t *) pojav_environ->mainWindowBundle);
            pojav_environ->mainWindowBundle = NULL;
        }
        __android_log_print(ANDROID_LOG_ERROR, g_LogTag, "eglMakeCurrent returned with error: %04x",
                            eglGetError_p());
    }

}

void gl_swap_buffers() {
    if (!currentBundle) return; // before first bind, after unbind, or on a failed context
    gl_render_window_t *bundle = currentBundle;
    if (bundle->state == STATE_RENDERER_NEW_WINDOW) {
        if (!bridge_eglMakeCurrent(g_EglDisplay, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)) return;
        gl_swap_surface(bundle);
        if (!bundle->surface ||
            !bridge_eglMakeCurrent(g_EglDisplay, bundle->surface, bundle->surface, bundle->context)) {
            currentBundle = NULL;
            return;
        }
        bundle->state = STATE_RENDERER_ALIVE;
    }
    if (bundle->surface && !bridge_eglSwapBuffers(g_EglDisplay, bundle->surface)
            && eglGetError_p() == EGL_BAD_SURFACE) {
        if (!bridge_eglMakeCurrent(g_EglDisplay, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)) return;
        bundle->newNativeSurface = NULL;
        gl_swap_surface(bundle);
        if (!bundle->surface ||
            !bridge_eglMakeCurrent(g_EglDisplay, bundle->surface, bundle->surface, bundle->context)) {
            currentBundle = NULL;
        }
        __android_log_print(ANDROID_LOG_INFO, g_LogTag, "The window has died, awaiting window change");
    }
}

void gl_setup_window() {
    if (pojav_environ->mainWindowBundle != NULL) {
        __android_log_print(ANDROID_LOG_INFO, g_LogTag,
                            "Main window bundle is not NULL, changing state");
        pojav_environ->mainWindowBundle->state = STATE_RENDERER_NEW_WINDOW;
        pojav_environ->mainWindowBundle->newNativeSurface = pojav_environ->pojavWindow;
    }
}

void gl_swap_interval(int swapInterval) {
    if (pojav_environ->force_vsync) swapInterval = 1;

    if (eglSwapInterval_p && g_EglDisplay != EGL_NO_DISPLAY) eglSwapInterval_p(g_EglDisplay, swapInterval);
}

JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_PojavRendererInit_nativeInitGl4esInternals(JNIEnv *env, jclass clazz,
                                                                 jobject function_provider) {
    __android_log_print(ANDROID_LOG_INFO, g_LogTag, "GL4ES internals initializing...");
    jclass funcProviderClass = (*env)->GetObjectClass(env, function_provider);
    jmethodID method_getFunctionAddress = (*env)->GetMethodID(env, funcProviderClass,
                                                              "getFunctionAddress",
                                                              "(Ljava/lang/CharSequence;)J");
#define GETSYM(N) ((*env)->CallLongMethod(env, function_provider, method_getFunctionAddress, (*env)->NewStringUTF(env, N)));
    void (*set_getmainfbsize)(void (*new_getMainFBSize)(int *width, int *height)) = (void *) GETSYM(
            "set_getmainfbsize");
    if (set_getmainfbsize != NULL) {
        __android_log_print(ANDROID_LOG_INFO, g_LogTag,
                            "GL4ES internals initialized dimension callback");
        set_getmainfbsize(gl4esi_get_display_dimensions);
    }
#undef GETSYM
}