//
// Created by maks on 15.01.2025.
//
#include "native_hooks.h"
#include "bytehook/qcl_internal.h"

#include <jni.h>
#include <stdbool.h>
#include <stdatomic.h>
#include <bytehook.h>
#include <dlfcn.h>
#include <stdlib.h>

static _Atomic bool exit_tripped = false;

static _Atomic int exit_code = 0;
extern bool qclCacheExitCallback(JNIEnv *env, jclass clazz);

typedef void (*exit_func)(int);
// Use the exit hook *only* to store the exit code.
static void custom_exit(int code) {
    exit_code = code;
    BYTEHOOK_CALL_PREV(custom_exit, exit_func, code);
    BYTEHOOK_POP_STACK();
}

static void custom_atexit() {
    if (atomic_exchange(&exit_tripped, true)) return;
    nominal_exit(exit_code);
}


static void create_hooks(bytehook_hook_all_t bytehook_hook_all_p) {
    bytehook_stub_t stub_exit = bytehook_hook_all_p(NULL, "exit", &custom_exit, NULL, NULL);
    printf("Successfully initialized exit hook, stub: %p", stub_exit);
    // Only apply chmod hooks on devices where the game directory is in games/PojavLauncher
    // which is below API 29
    if(android_get_device_api_level() < 29) {
        create_chmod_hooks(bytehook_hook_all_p);
    }
    // SDL3 集成：hook SDL_Init 通知启动器初始化、窗口复用、EGL 兼容等（照搬 FCL）
    create_sdl_hooks(bytehook_hook_all_p);
    // 隔离游戏 JVM 加载 libSDL3.so 时的 JNI_OnLoad，避免双 VM 边界被破坏
    create_sdl_dlopen_hooks(bytehook_hook_all_p);
}

static bool init_hooks() {
    void* bytehook_handle = dlopen("libbytehook.so", RTLD_NOW);
    if(bytehook_handle == NULL) {
        goto dlerror;
    }

    bytehook_hook_all_t bytehook_hook_all_p;
    int (*bytehook_init_p)(int mode, bool debug);

    bytehook_hook_all_p = dlsym(bytehook_handle, "bytehook_hook_all");
    bytehook_init_p = dlsym(bytehook_handle, "bytehook_init");

    if(bytehook_hook_all_p == NULL || bytehook_init_p == NULL) {
        goto dlerror;
    }
    int bhook_status = bytehook_init_p(BYTEHOOK_MODE_AUTOMATIC, false);
    if(bhook_status == BYTEHOOK_STATUS_CODE_OK) {
        create_hooks(bytehook_hook_all_p);
        return true;
    } else {
        printf("bytehook_init failed (%i)", bhook_status);
        dlclose(bytehook_handle);
        return false;
    }

    dlerror:
    if(bytehook_handle != NULL) dlclose(bytehook_handle);
    printf("Failed to load hook library: %s", dlerror());
    return false;
}

JNIEXPORT void JNICALL
Java_com_qcl_launcher_launcher_launch_QCLHooks_nativeInitializeHooks(JNIEnv *env, jclass clazz) {
    // QCLHooks.initializeHooks is synchronized. Do not register callbacks
    // or wrap the same entry points again after an Activity recreation.
    static bool installed, registered;
    if (!registered && qclCacheExitCallback(env, clazz)) {
        registered = (atexit(custom_atexit) == 0);
    }
    if (!installed) {
        installed = init_hooks();
        if (!installed) printf("Failed to initialize native hooks!");
    }
}
