//
// Created by mio on 2024/8/20.
//

#include <stdio.h>
#include <unistd.h>
#include <pthread.h>
#include <dlfcn.h>
#include <stdint.h>
#include <stdatomic.h>
#include <stdlib.h>
#include "virgl.h"
#include "environ/environ.h"
#include "ctxbridges/osm_bridge.h"
#include "egl_bridge.h"
#include "ctxbridges/egl_loader.h"

int (*vtest_main_p)(int argc, char **argv);

void (*vtest_swap_buffers_p)(void);

// OSMesa writes RGBA pixels to caller-owned memory. Give each rendering
// thread its own target and keep it alive until the next successful bind.
typedef struct {
    void *data;
    size_t capacity;
} VirglTarget;

static pthread_key_t targetKey;
static pthread_once_t targetOnce = PTHREAD_ONCE_INIT;
static int targetKeyError;
static atomic_int serverState; // 0 = starting, 1 = EGL bound, -1 = failed
static bool symbolsReady;

static void releaseTarget(void *ptr) {
    VirglTarget *target = ptr;
    if (target) {
        free(target->data);
        free(target);
    }
}

static void initTargetKey(void) {
    targetKeyError = pthread_key_create(&targetKey, releaseTarget);
}

void *virglGetCurrentContext() {
    return OSMesaGetCurrentContext_p ? OSMesaGetCurrentContext_p() : NULL;
}

void virglSwapBuffers() {
    if (!symbolsReady || atomic_load(&serverState) != 1 || !virglGetCurrentContext()) return;
    glFinish_p();
    vtest_swap_buffers_p();
}

void virglMakeCurrent(void *window) {
    if (!symbolsReady || atomic_load(&serverState) != 1) return;
    if (!window) {
        OSMesaMakeCurrent_p(NULL, NULL, 0, 0, 0);
        return;
    }
    int width = pojav_environ->savedWidth, height = pojav_environ->savedHeight;
    if (width <= 0 || height <= 0 || (size_t) width > SIZE_MAX / 4 / (size_t) height) return;
    size_t bytes = (size_t) width * (size_t) height * 4;
    pthread_once(&targetOnce, initTargetKey);
    if (targetKeyError) return;
    VirglTarget *target = pthread_getspecific(targetKey);
    if (!target) {
        target = calloc(1, sizeof(*target));
        if (!target || pthread_setspecific(targetKey, target)) {
            free(target);
            return;
        }
    }
    void *pixels = bytes <= target->capacity ? target->data : calloc(1, bytes);
    if (!pixels || !OSMesaMakeCurrent_p((OSMesaContext) window, pixels,
                                        GL_UNSIGNED_BYTE, width, height)) {
        if (pixels != target->data) free(pixels);
        printf("VirGL: cannot bind %dx%d pixel target\n", width, height);
        return;
    }
    if (pixels != target->data) {
        free(target->data);
        target->data = pixels;
        target->capacity = bytes;
    }
    glClearColor_p(0.4f, 0.4f, 0.4f, 1.0f);
    glClear_p(GL_COLOR_BUFFER_BIT);

    // Trigger a texture creation, which then set VIRGL_TEXTURE_ID
    int pixelsArr[4];
    glReadPixels_p(0, 0, 1, 1, GL_RGB, GL_INT, &pixelsArr);

    virglSwapBuffers();
}

void *virglCreateContext(void *contextSrc) {
    if (!symbolsReady || atomic_load(&serverState) != 1) return NULL;
    printf("OSMDroid: generating context\n");
    void *ctx = OSMesaCreateContext_p(OSMESA_RGBA, contextSrc);
    printf("OSMDroid: context=%p\n", ctx);
    return ctx;
}

void loadSymbolsVirGL() {
    if (symbolsReady) return;
    if (!dlsym_OSMesa() || !dlsym_EGL() ||
        !OSMesaCreateContext_p || !OSMesaMakeCurrent_p || !OSMesaGetCurrentContext_p ||
        !glFinish_p || !glClear_p || !glClearColor_p || !glReadPixels_p ||
        !eglGetDisplay_p || !eglInitialize_p || !eglChooseConfig_p ||
        !eglGetConfigAttrib_p || !eglBindAPI_p || !eglCreateWindowSurface_p ||
        !eglCreateContext_p || !eglMakeCurrent_p || !eglGetError_p) {
        printf("VirGL: missing OSMesa/EGL entry point\n");
        return;
    }
    const char *dir = getenv("POJAV_NATIVEDIR");
    char fileName[1024];
    int length = snprintf(fileName, sizeof(fileName), "%s%slibvirgl_test_server.so",
                          dir ? dir : "", dir && *dir ? "/" : "");
    if (length < 0 || (size_t) length >= sizeof(fileName)) return;
    void *handle = dlopen(fileName, RTLD_LAZY | RTLD_LOCAL);
    if (!handle) {
        printf("VirGL: unable to open server library\n");
        return;
    }
    vtest_main_p = dlsym(handle, "vtest_main");
    vtest_swap_buffers_p = dlsym(handle, "vtest_swap_buffers");
    if (!vtest_main_p || !vtest_swap_buffers_p) {
        printf("VirGL: server library is incomplete\n");
        dlclose(handle);
        vtest_main_p = NULL;
        vtest_swap_buffers_p = NULL;
        return;
    }
    symbolsReady = true;
}

static int eglFailure(const char *stage) {
    printf("VirGL: %s failed, EGL error 0x%04x\n", stage, (unsigned) eglGetError_p());
    return 0;
}

void *egl_make_current(void *context) {
    if (!eglMakeCurrent_p(potatoBridge.eglDisplay, potatoBridge.eglSurface,
                          potatoBridge.eglSurface, (EGLContext) context)) {
        eglFailure("eglMakeCurrent");
        atomic_store(&serverState, -1);
        return NULL;
    }
    atomic_store(&serverState, 1);
    char *args[] = {"vtest", "--no-loop-or-fork", "--use-gles", NULL};
    if (vtest_main_p(3, args) != 0) atomic_store(&serverState, -1);
    return NULL;
}

void virglSwapInterval(int interval) {
    if (symbolsReady && eglSwapInterval_p) eglSwapInterval_p(potatoBridge.eglDisplay, interval);
}

int virglInit() {
    if (!symbolsReady || !pojav_environ->pojavWindow) return 0;
    if (potatoBridge.eglDisplay == EGL_NO_DISPLAY) {
        potatoBridge.eglDisplay = eglGetDisplay_p(EGL_DEFAULT_DISPLAY);
        if (potatoBridge.eglDisplay == EGL_NO_DISPLAY) return eglFailure("eglGetDisplay");
    }
    if (!eglInitialize_p(potatoBridge.eglDisplay, NULL, NULL)) return eglFailure("eglInitialize");

    static const EGLint attribs[] = {
            EGL_RED_SIZE, 8,
            EGL_GREEN_SIZE, 8,
            EGL_BLUE_SIZE, 8,
            EGL_ALPHA_SIZE, 8,
            // Minecraft required on initial 24
            EGL_DEPTH_SIZE, 24,
            EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
            EGL_NONE
    };

    EGLint num_configs = 0, vid = 0, types = 0;
    if (!eglChooseConfig_p(potatoBridge.eglDisplay, attribs, &config, 1, &num_configs)
            || num_configs <= 0 || !config) return eglFailure("eglChooseConfig");
    if (!eglGetConfigAttrib_p(potatoBridge.eglDisplay, config, EGL_NATIVE_VISUAL_ID, &vid)
            || !eglGetConfigAttrib_p(potatoBridge.eglDisplay, config, EGL_SURFACE_TYPE, &types)
            || !(types & EGL_WINDOW_BIT)) return eglFailure("eglGetConfigAttrib");
    if (ANativeWindow_setBuffersGeometry(pojav_environ->pojavWindow, 0, 0, vid) < 0) {
        printf("VirGL: native window rejected buffer geometry\n");
        return 0;
    }
    if (!eglBindAPI_p(EGL_OPENGL_ES_API)) return eglFailure("eglBindAPI");
    potatoBridge.eglSurface = eglCreateWindowSurface_p(potatoBridge.eglDisplay, config,
                                                       pojav_environ->pojavWindow, NULL);
    if (!potatoBridge.eglSurface) return eglFailure("eglCreateWindowSurface");
    const EGLint ctx_attribs[] = { EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE };
    EGLContext ctx = eglCreateContext_p(potatoBridge.eglDisplay, config, EGL_NO_CONTEXT, ctx_attribs);
    if (!ctx) {
        eglFailure("eglCreateContext");
        goto fail;
    }
    pthread_t thread;
    atomic_store(&serverState, 0);
    if (pthread_create(&thread, NULL, egl_make_current, ctx) != 0) {
        printf("VirGL: cannot create render thread\n");
        goto fail;
    }
    pthread_detach(thread);
    // Preserve the original warm-up interval; never report success if
    // the worker failed to bind its EGL context.
    usleep(100 * 1000);
    for (int i = 0; i < 190 && atomic_load(&serverState) == 0; ++i) usleep(10000);
    int status = atomic_load(&serverState);
    if (status == 1) return 1;
    if (status == 0) {
        // The worker may still own its resources; don't destroy them under it.
        printf("VirGL: timed out waiting for EGL context\n");
        return 0;
    }
fail:
    if (ctx && eglDestroyContext_p) eglDestroyContext_p(potatoBridge.eglDisplay, ctx);
    if (eglDestroySurface_p) eglDestroySurface_p(potatoBridge.eglDisplay, potatoBridge.eglSurface);
    potatoBridge.eglSurface = EGL_NO_SURFACE;
    return 0;
}
