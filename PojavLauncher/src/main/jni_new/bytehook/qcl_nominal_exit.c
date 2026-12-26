//
// ★★★ 1.1.1：QCL 版的 nominal_exit —— 替代 FCL 的 fcl/fcl_loader.c 里同名实现。
//
// 本文件编进 libpojavexec.so（与 native_hooks 同库），所以能直接读 pojav_environ 与
// get_attached_env()。游戏调用 exit() 后，exit_hook.c 的 custom_atexit 会调用这里，
// 反射调用 Java 静态方法 QCLHooks.onExit(int) 通知启动器弹出退出界面，然后终止进程。
#include "qcl_internal.h"
#include <jni.h>
#include <unistd.h>
#include <android/log.h>
#include "environ/environ.h"
#include "utils.h"

// QCLHooks is an Android class, not part of the embedded Java game's
// class path. Keep the ART class from its Java native call; don't try
// FindClass on an arbitrary atexit thread or against the wrong JavaVM.
static JavaVM *exitVm;
static jclass exitClass;
static jmethodID onExit;

bool qclCacheExitCallback(JNIEnv *env, jclass clazz) {
    if (exitClass) return true;
    if (!env || !clazz || (*env)->GetJavaVM(env, &exitVm) != JNI_OK) return false;
    onExit = (*env)->GetStaticMethodID(env, clazz, "onExit", "(I)V");
    if (onExit) exitClass = (*env)->NewGlobalRef(env, clazz);
    if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
    return exitClass != NULL;
}

static void notifyAndroidExit(int code) {
    if (!exitVm || !exitClass || !onExit) return;
    JNIEnv *env = get_attached_env(exitVm);
    if (!env || (*env)->ExceptionCheck(env)) return;
    (*env)->CallStaticVoidMethod(env, exitClass, onExit, code);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionDescribe(env);
        (*env)->ExceptionClear(env);
    }
}

_Noreturn void nominal_exit(int code) {
    notifyAndroidExit(code);
    // Terminate only this process; never signal the process group or turn
    // a normal exit into an unconditional failure code.
    _exit(code);
}
