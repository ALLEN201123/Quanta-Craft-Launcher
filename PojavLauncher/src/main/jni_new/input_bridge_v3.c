/*
 * V3 input bridge implementation.
 *
 * Status:
 * - Active development
 * - Works with some bugs:
 *  + Modded versions gives broken stuff..
 *
 * 
 * - Implements glfwSetCursorPos() to handle grab camera pos correctly.
 */
 
#include <assert.h>
#include <dlfcn.h>
#include <jni.h>
#include <android/log.h>
#include <libgen.h>
#include <stdlib.h>
#include <string.h>
#include <stdatomic.h>
// ★ 2026-10-12 新增：SDL 文本输入/手柄那组 JNI 需要 bool 与 uint32_t
#include <stdbool.h>
#include <stdint.h>
#include <math.h>
#include <pthread.h>

#include "log.h"
#include "utils.h"
#include "environ/environ.h"
#include "native_hooks/native_hooks.h"

extern void updateMonitorSize(int width, int height);

#define EVENT_TYPE_CHAR 1000
#define EVENT_TYPE_CHAR_MODS 1001
#define EVENT_TYPE_CURSOR_ENTER 1002
#define EVENT_TYPE_CURSOR_POS 1003
#define EVENT_TYPE_FRAMEBUFFER_SIZE 1004
#define EVENT_TYPE_KEY 1005
#define EVENT_TYPE_MOUSE_BUTTON 1006
#define EVENT_TYPE_SCROLL 1007
#define EVENT_TYPE_WINDOW_SIZE 1008
#define EVENT_TYPE_WINDOW_ATTRIB 1009

jint (*orig_ProcessImpl_forkAndExec)(JNIEnv *env, jobject process, jint mode, jbyteArray helperpath, jbyteArray prog, jbyteArray argBlock, jint argc, jbyteArray envBlock, jint envc, jbyteArray dir, jintArray std_fds, jboolean redirectErrorStream);

typedef void GLFW_invoke_Char_func(void* window, unsigned int codepoint);
typedef void GLFW_invoke_CharMods_func(void* window, unsigned int codepoint, int mods);
typedef void GLFW_invoke_CursorEnter_func(void* window, int entered);
typedef void GLFW_invoke_CursorPos_func(void* window, double xpos, double ypos);
typedef void GLFW_invoke_FramebufferSize_func(void* window, int width, int height);
typedef void GLFW_invoke_Key_func(void* window, int key, int scancode, int action, int mods);
typedef void GLFW_invoke_MouseButton_func(void* window, int button, int action, int mods);
typedef void GLFW_invoke_Scroll_func(void* window, double xoffset, double yoffset);
typedef void GLFW_invoke_WindowSize_func(void* window, int width, int height);

// Protect both coordinates, including resets issued by the game thread.
// Never call out to GLFW/SDL/Java while holding this mutex.
static pthread_mutex_t cursorLock = PTHREAD_MUTEX_INITIALIZER;

jclass inputBridgeClass_ANDROID, inputBridgeClass_JRE;
jmethodID inputBridgeMethod_ANDROID, inputBridgeMethod_JRE;
jclass bridgeClazz;

JNIEXPORT jboolean JNICALL Java_org_lwjgl_glfw_CallbackBridge_nativeNotifyLauncher(JNIEnv* env, __attribute__((unused)) jclass clazz, jint type, jintArray action) {
    TRY_ATTACH_ENV(dvm_env, pojav_environ->dalvikJavaVMPtr, "nativeNotifyLauncher failed!\n", return JNI_FALSE;);
    // ★ 1.1.3 热修：解析不到就现场补解析（实现在 utils.c），避免 SDL 集成被静默跳过。
    ensureNotifyLauncher(dvm_env);
        if (pojav_environ->method_notifyLauncher == NULL || pojav_environ->bridgeClazz == NULL) {
                return JNI_FALSE;
    }
    jintArray converted = convertIntArrayJVM(env, dvm_env, action);
    jboolean result = JNI_FALSE;
    if (converted && !(*dvm_env)->ExceptionCheck(dvm_env)) {
        result = (*dvm_env)->CallStaticBooleanMethod(dvm_env, pojav_environ->bridgeClazz,
                                                     pojav_environ->method_notifyLauncher, type, converted);
    }
    if (converted) (*dvm_env)->DeleteLocalRef(dvm_env, converted);
    if ((*dvm_env)->ExceptionCheck(dvm_env)) {
        (*dvm_env)->ExceptionDescribe(dvm_env);
        (*dvm_env)->ExceptionClear(dvm_env);
        return JNI_FALSE;
    }
    return result;
}

jint JNI_OnLoad(JavaVM* vm, void* reserved) {
    if (dalvikJavaVMPtr == NULL) {
        //Save dalvik global JavaVM pointer
        dalvikJavaVMPtr = vm;
        // ★ 同步写进 pojav_environ（FCL 全链路读的是结构体字段，utils.h 的 static 是
        //   Pojav 旧桥遗留）。两边保持一致，避免将来某处读结构体那份拿到 NULL。
        pojav_environ->dalvikJavaVMPtr = vm;
        (*vm)->GetEnv(vm, (void**) &dalvikJNIEnvPtr_ANDROID, JNI_VERSION_1_4);
        /* ★ 1.6.6 修复（服务端进程崩溃）：
         *   :server 进程只跑 Minecraft 服务端，不加载图形栈，
         *   org/lwjgl/glfw/CallbackBridge 这个类不存在；
         *   旧代码 assert(bridgeClazz != NULL) 在此直接 abort ——
         *   表现是「点启动后进程静默消失，没有 Java 异常、没有日志」。
         *
         *   现在：找不到类就进入「无图形桥接模式」，清掉挂起异常后跳过
         *   整段 CallbackBridge 解析并正常返回。游戏进程里这个类必然存在，
         *   走的还是原来那条路，行为不变。
         */
        if (dalvikJNIEnvPtr_ANDROID != NULL) {
            jclass localBridge = (*dalvikJNIEnvPtr_ANDROID)->FindClass(
                    dalvikJNIEnvPtr_ANDROID, "org/lwjgl/glfw/CallbackBridge");
            if (localBridge != NULL) {
                bridgeClazz = (*dalvikJNIEnvPtr_ANDROID)->NewGlobalRef(
                        dalvikJNIEnvPtr_ANDROID, localBridge);
            } else {
                if ((*dalvikJNIEnvPtr_ANDROID)->ExceptionCheck(dalvikJNIEnvPtr_ANDROID)) {
                    (*dalvikJNIEnvPtr_ANDROID)->ExceptionClear(dalvikJNIEnvPtr_ANDROID);
                }
                __android_log_print(ANDROID_LOG_INFO, "QCL_DBG",
                        "JNI_OnLoad: CallbackBridge 不存在（服务端进程），跳过图形桥接初始化");
            }
        }

        /* ★ 1.6.6 修复（服务端进程崩溃 · 第二步）：
         *   GetStaticMethodID 会触发 CallbackBridge 的类初始化，
         *   而它在 :server 进程里初始化就会抛 ExceptionInInitializerError，
         *   JNI 层拿到挂起异常后 AssertNoPendingException → abort。
         *
         *   因此这里**不再解析任何方法 ID**，只缓存 jclass（NewGlobalRef 不触发
         *   类初始化）。真正的方法查找交给 utils.c 的 ensureNotifyLauncher()，
         *   它在调用点按需解析，并且带 ExceptionCheck/Clear 保护。
         *
         *   游戏进程：CallbackBridge 正常初始化，首次 notifyLauncher 时
         *   ensureNotifyLauncher 会现场解析出方法 ID，功能与之前完全一致。
         *   服务端进程：根本不会调用 notifyLauncher，也就永远不会触发初始化。
         */
        pojav_environ->bridgeClazz = bridgeClazz;
        pojav_environ->method_notifyLauncher = NULL;
        pojav_environ->method_onGrabStateChanged = NULL;
        pojav_environ->isGrabbing = JNI_FALSE;
        pojav_environ->isUseStackQueueCall = JNI_FALSE;
    } else if (dalvikJavaVMPtr != vm) {
        runtimeJavaVMPtr = vm;
        pojav_environ->runtimeJavaVMPtr = vm;
        (*vm)->GetEnv(vm, (void**) &runtimeJNIEnvPtr_JRE, JNI_VERSION_1_4);
        hookExec();
        // ★ 1.1.3（照搬 FCL）：把 LWJGL 的 ndlopen 重定向到 libpojavexec，绕过 linker namespace 限制。
        //   缺了它，MC 的图形后端拿不到 libEGL.so 句柄 → "Could not retrieve EGL function eglGetDisplay"。
        installLwjglDlopenHook(runtimeJNIEnvPtr_JRE);
    }

    return JNI_VERSION_1_4;
}

// Should be?
void JNI_OnUnload(JavaVM* vm, void* reserved) {
/*
    if (dalvikJavaVMPtr == vm) {
    } else {
    }
    
    DetachCurrentThread(vm);
*/

    //dalvikJNIEnvPtr_JRE = NULL;
    runtimeJNIEnvPtr_ANDROID = NULL;
}

/*
 * 初始化 GLFW/JVM 侧通信所需的方法 ID 与按键缓冲。
 * 由定制版 GLFW.java 的静态块在类加载后调用（GLFW.java:559-560 的
 * System.loadLibrary("pojavexec") + nativeInitializeGLFWNativeBridge()）。
 * GLFW 的加载时机远晚于 pojavexec 被 dlopen，此时 FindClass 才能成功。
 * [1.1.0 移植自 FCL，QCL 原版缺失此函数 -> UnsatisfiedLinkError]
 */
JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_GLFW_nativeInitializeGLFWNativeBridge(__attribute__((unused)) JNIEnv *env,
                                                          __attribute__((unused)) jclass clazz) {
    // ★★★ 1.1.0 修复（2026-09-16 模拟器实测）：
    // 原实现直接解引用 pojav_environ->runtimeJavaVMPtr，但该**结构体字段**从未被赋值
    // （JNI_OnLoad 里设置的是同名的**静态全局变量** runtimeJavaVMPtr），于是这里是 NULL
    // -> (*NULL)->GetEnv 直接 SIGSEGV（实测崩溃地址 = 本函数 +35 字节）。
    // 三层兜底：结构体字段 → 静态全局 → 从传入的 JNIEnv 反查。全拿不到就安全返回。
    JavaVM *qclVm = pojav_environ->runtimeJavaVMPtr;
    if (qclVm == NULL) qclVm = runtimeJavaVMPtr;
    if (qclVm == NULL && env != NULL) (*env)->GetJavaVM(env, &qclVm);
    if (qclVm == NULL) {
        __android_log_print(ANDROID_LOG_ERROR, "QCL_DBG", "nativeInitializeGLFWNativeBridge: JavaVM unavailable, skip");
        return;
    }
    pojav_environ->runtimeJavaVMPtr = qclVm;

    JNIEnv *vmEnv = NULL;
    jint qclEnvRet = (*qclVm)->GetEnv(qclVm, (void **) &vmEnv, JNI_VERSION_1_4);
    if (qclEnvRet != JNI_OK || vmEnv == NULL) {
        if ((*qclVm)->AttachCurrentThread(qclVm, &vmEnv, NULL) != JNI_OK || vmEnv == NULL) {
            __android_log_print(ANDROID_LOG_ERROR, "QCL_DBG", "nativeInitializeGLFWNativeBridge: attach failed (%d)", qclEnvRet);
            return;
        }
    }
    pojav_environ->vmGlfwClass = (*vmEnv)->NewGlobalRef(vmEnv,
                                                        (*vmEnv)->FindClass(vmEnv,
                                                                            "org/lwjgl/glfw/GLFW"));
    // ★★★ 2026-09-17 诊断（b1.7.3 / 1.20.6 画面冻结）：
    // FindClass 可能失败 —— GLFW 类是从**独立的 URLClassLoader**（lwjgl-glfw.jar）加载的，
    // 而本函数若在非 app classloader 线程上跑，FindClass 会抛 ClassNotFoundException 并返回 NULL。
    // 一旦 vmGlfwClass == NULL：
    //   · 下面的 GetStaticMethodID 全部抛异常返回 NULL（还会留下 pending exception）
    //   · updateMonitorSize() 里 `vmGlfwClass == NULL` 直接 return → 尺寸永远停在 0x0
    //   · internalWindowSizeChanged 为 NULL → 窗口尺寸回调永不触发
    //   · 游戏主循环认为窗口是 0x0 → GLThread 空转 → 画面冻结
    // 这里把实际返回值落到 logcat，一眼可见。
    __android_log_print(ANDROID_LOG_ERROR, "QCL_DBG",
                        "nativeInitializeGLFWNativeBridge: vmGlfwClass=%p", pojav_environ->vmGlfwClass);
    if (pojav_environ->vmGlfwClass == NULL) {
        if ((*vmEnv)->ExceptionCheck(vmEnv)) {
            (*vmEnv)->ExceptionDescribe(vmEnv);
            (*vmEnv)->ExceptionClear(vmEnv);
        }
        // 兜底重试：用 Thread.currentThread().getContextClassLoader() 再找一次。
        // MC 在 LaunchClassLoader 里跑，GLFW 由 URLClassLoader 加载，context classloader
        // 通常就是那个 URLClassLoader —— 这是跨 classloader 拿类的标准做法。
        jclass threadCls = (*vmEnv)->FindClass(vmEnv, "java/lang/Thread");
        if (threadCls != NULL) {
            jmethodID curThread = (*vmEnv)->GetStaticMethodID(vmEnv, threadCls, "currentThread",
                                                              "()Ljava/lang/Thread;");
            jmethodID getCcl = (*vmEnv)->GetMethodID(vmEnv, threadCls, "getContextClassLoader",
                                                     "()Ljava/lang/ClassLoader;");
            if (curThread != NULL && getCcl != NULL) {
                jobject th = (*vmEnv)->CallStaticObjectMethod(vmEnv, threadCls, curThread);
                jobject ccl = (*vmEnv)->CallObjectMethod(vmEnv, th, getCcl);
                if (ccl != NULL) {
                    jclass clCls = (*vmEnv)->FindClass(vmEnv, "java/lang/ClassLoader");
                    jmethodID loadCls = (*vmEnv)->GetMethodID(vmEnv, clCls, "loadClass",
                                                              "(Ljava/lang/String;)Ljava/lang/Class;");
                    jstring nm = (*vmEnv)->NewStringUTF(vmEnv, "org.lwjgl.glfw.GLFW");
                    jclass found = (jclass) (*vmEnv)->CallObjectMethod(vmEnv, ccl, loadCls, nm);
                    __android_log_print(ANDROID_LOG_ERROR, "QCL_DBG",
                                        "nativeInitializeGLFWNativeBridge: fallback loadClass=%p", found);
                    if (found != NULL) {
                        pojav_environ->vmGlfwClass = (*vmEnv)->NewGlobalRef(vmEnv, found);
                    }
                }
                if ((*vmEnv)->ExceptionCheck(vmEnv)) (*vmEnv)->ExceptionClear(vmEnv);
            }
            if ((*vmEnv)->ExceptionCheck(vmEnv)) (*vmEnv)->ExceptionClear(vmEnv);
        }
        if ((*vmEnv)->ExceptionCheck(vmEnv)) (*vmEnv)->ExceptionClear(vmEnv);
        if (pojav_environ->vmGlfwClass == NULL) {
            __android_log_print(ANDROID_LOG_ERROR, "QCL_DBG",
                                "nativeInitializeGLFWNativeBridge: GLFW class NOT FOUND, giving up");
            return;
        }
    }
    pojav_environ->method_glftSetWindowAttrib = (*vmEnv)->GetStaticMethodID(
            vmEnv, pojav_environ->vmGlfwClass, "glfwSetWindowAttrib", "(JII)V");
    pojav_environ->method_internalWindowSizeChanged = (*vmEnv)->GetStaticMethodID(
            vmEnv, pojav_environ->vmGlfwClass, "internalWindowSizeChanged", "(J)V");
    pojav_environ->method_internalChangeMonitorSize = (*vmEnv)->GetStaticMethodID(
            vmEnv, pojav_environ->vmGlfwClass, "internalChangeMonitorSize", "(II)V");
    __android_log_print(ANDROID_LOG_ERROR, "QCL_DBG",
                        "nativeInitializeGLFWNativeBridge: setAttrib=%p windowSize=%p monitorSize=%p",
                        pojav_environ->method_glftSetWindowAttrib,
                        pojav_environ->method_internalWindowSizeChanged,
                        pojav_environ->method_internalChangeMonitorSize);
    if ((*vmEnv)->ExceptionCheck(vmEnv)) {
        (*vmEnv)->ExceptionDescribe(vmEnv);
        (*vmEnv)->ExceptionClear(vmEnv);
    }
    // Use the capacity reported by the loaded runtime. The bundled GLFW
    // versions do not use the historical hard-coded keyboard length.
    const char *names[] = { "keyDownBuffer", "mouseDownBuffer" };
    jbyte **addresses[] = { &pojav_environ->keyDownBuffer, &pojav_environ->mouseDownBuffer };
    size_t *sizes[] = { &pojav_environ->keyDownBytes, &pojav_environ->mouseDownBytes };
    for (int i = 0; i < 2; ++i) {
        *addresses[i] = NULL;
        *sizes[i] = 0;
        jfieldID field = (*vmEnv)->GetStaticFieldID(vmEnv, pojav_environ->vmGlfwClass,
                                                     names[i], "Ljava/nio/ByteBuffer;");
        jobject buffer = field ? (*vmEnv)->GetStaticObjectField(vmEnv, pojav_environ->vmGlfwClass, field) : NULL;
        if ((*vmEnv)->ExceptionCheck(vmEnv)) {
            (*vmEnv)->ExceptionClear(vmEnv);
            continue;
        }
        if (buffer == NULL) continue;
        jlong size = (*vmEnv)->GetDirectBufferCapacity(vmEnv, buffer);
        if (size > 0 && (uint64_t) size <= SIZE_MAX) {
            *addresses[i] = (*vmEnv)->GetDirectBufferAddress(vmEnv, buffer);
            if (*addresses[i] != NULL) *sizes[i] = (size_t) size;
        }
        (*vmEnv)->DeleteLocalRef(vmEnv, buffer);
    }
}
/*
 * ★★★ 2026-09-17 深夜：本宏是 1.20.6 / 26.2「鼠标能移动、按不了按钮」的根因所在。
 *
 * 【症状】全量 logcat：
 *   sendMouseButton ... GLFW_invoke_MouseButton=0x0
 *   Pump MOUSE_BUTTON btn=0 act=1 mods=0 invoke=0x0
 *   → isInputReady=1、isUseStackQueueCall=1、环形队列写入正常、
 *     pojavPumpEvents 也确实读到了事件 —— 唯独回调指针是 NULL。
 *
 * 【根因】这里原来被写成往**本文件自己新建的全局变量** GLFW_invoke_##NAME 里写
 *   （宏体里多了一行 `GLFW_invoke_##NAME##_func* GLFW_invoke_##NAME;`），
 *   而 pojavPumpEvents() 读的是 **pojav_environ 结构体字段**
 *   pojav_environ->GLFW_invoke_##NAME（environ.h:76-86 定义）。两套存储，永不相交。
 *
 * 【为什么 b1.7.3 却正常】低版本 isUseStackQueueCall=0，走「直接回调分支」，
 *   那一支读的正好是同名全局变量 —— 与本宏写的是同一份，所以能用。
 *   高版本（minimumLauncherVersion>=21）走队列分支，读结构体字段 → 恒 NULL。
 *   ⇒ 这就是用户问的「为什么只有 b1.7.3 才能触屏有效」的答案。
 *
 * 【修法】严格对齐 FCL 原版（FCL/jni/input_bridge_v3.c:125-130）：
 *   全局只保留结构体字段一份存储，注册写它、直接回调读它、队列 pump 也读它。
 *   下面那些 JNIEXPORT 函数里原本的裸 `GLFW_invoke_XXX` 读，
 *   也一并改成了 `pojav_environ->GLFW_invoke_XXX`。
 *
 * Return the previous callback, as required by the GLFW setter contract.
 */
#define ADD_CALLBACK_WWIN(NAME) \
JNIEXPORT jlong JNICALL Java_org_lwjgl_glfw_GLFW_nglfwSet##NAME##Callback(JNIEnv * env, jclass cls, jlong window, jlong callbackptr) { \
    GLFW_invoke_##NAME##_func *oldCallback = pojav_environ->GLFW_invoke_##NAME; \
    pojav_environ->GLFW_invoke_##NAME = (GLFW_invoke_##NAME##_func*) (uintptr_t) callbackptr; \
    if (getenv("QCL_DBG_INPUT")) { \
        __android_log_print(ANDROID_LOG_INFO, "QCL_INPUT", \
            "SetCallback " #NAME " window=0x%llx ptr=0x%llx (old=0x%llx)", \
            (unsigned long long) window, (unsigned long long) callbackptr, \
            (unsigned long long) (uintptr_t) oldCallback); \
    } \
    return (jlong) (uintptr_t) oldCallback; \
}

ADD_CALLBACK_WWIN(Char);
ADD_CALLBACK_WWIN(CharMods);
ADD_CALLBACK_WWIN(CursorEnter);
ADD_CALLBACK_WWIN(CursorPos);
ADD_CALLBACK_WWIN(FramebufferSize);
ADD_CALLBACK_WWIN(Key);
ADD_CALLBACK_WWIN(MouseButton);
ADD_CALLBACK_WWIN(Scroll);
ADD_CALLBACK_WWIN(WindowSize);

#undef ADD_CALLBACK_WWIN

jboolean attachThread(bool isAndroid, JNIEnv** secondJNIEnvPtr) {
#ifdef DEBUG
    LOGD("Debug: Attaching %s thread to %s, javavm.isNull=%d\n", isAndroid ? "Android" : "JRE", isAndroid ? "JRE" : "Android", (isAndroid ? runtimeJavaVMPtr : dalvikJavaVMPtr) == NULL);
#endif

    if (*secondJNIEnvPtr != NULL || (!pojav_environ->isUseStackQueueCall)) return JNI_TRUE;

    if (isAndroid && runtimeJavaVMPtr) {
        (*runtimeJavaVMPtr)->AttachCurrentThread(runtimeJavaVMPtr, secondJNIEnvPtr, NULL);
        return JNI_TRUE;
    } else if (!isAndroid && dalvikJavaVMPtr) {
        (*dalvikJavaVMPtr)->AttachCurrentThread(dalvikJavaVMPtr, secondJNIEnvPtr, NULL);
        return JNI_TRUE;
    }
    
    return JNI_FALSE;
}

/*
 * ★★★ 2026-09-17 修复「1.20.6 / 26.2 触屏完全失效，b1.7.3 正常」根因。
 *
 * 原实现（旧 Pojav 模式）：把事件通过 CallStaticVoidMethod 回调 Java 静态方法
 *   org.lwjgl.glfw.CallbackBridge.receiveCallback(IIIII)V
 * 但 **QCL 的 CallbackBridge.java 里根本没有这个方法** ——
 * （FCL 的 CallbackBridge 也没有，因为 FCL 根本不用这套机制）。
 * 于是 setClass() 里的 GetStaticMethodID 返回 NULL，sendData 每次都撞上
 *   if (inputBridgeClass_ANDROID == NULL) return;
 * 事件被静默丢弃。
 *
 * 为什么 b1.7.3 没事、1.20.6 就废：
 *   b1.7.3 的 minimumLauncherVersion=7 → isHighVersion=false → isUseStackQueueCall=false
 *   → 输入走 **直接回调分支**（GLFW_invoke_* 直调），完全不经过 sendData。
 *   1.20.6 / 26.2 的 minimumLauncherVersion=21 → true → 走 **队列分支** → 全部丢进黑洞。
 *
 * 修法（照抄参照物 FCL 的 input_bridge_v3.c）：sendData 改为把事件写进
 * pojav_environ 里的 **native 环形缓冲**（events[] + 原子 eventCounter），
 * 由 GLFW 每帧调用 pojavStartPumping/pojavPumpEvents/pojavStopPumping 消费。
 * 这套消费端 QCL 在 1.1.0 移植渲染栈时已经带了（见下面的 pojavPumpEvents），
 * environ.h 的字段也齐备 —— 只差这个生产端还是旧实现。
 *
 * 好处：跨线程零 JNI 调用，不再依赖任何 Java 侧方法，也不会踩
 * 「在非 GL 线程上 CallStaticVoidMethod 到 GLFW」的坑。
 */
// Single render consumer, possibly several UI/keyboard producers. Never overwrite
// unread events while the game is loading. Keep space for a final UP per input
// even during a paste/repeat storm, so a saturated ring cannot strand a key.
static pthread_mutex_t eventLock = PTHREAD_MUTEX_INITIALIZER;
enum { KEY_SLOTS = 349, BUTTON_SLOTS = 8, UP_RESERVE = KEY_SLOTS + BUTTON_SLOTS };
static bool reservedUp[UP_RESERVE], usingReserve;

void sendData(int type, int i1, int i2, int i3, int i4) {
    pthread_mutex_lock(&eventLock);
    size_t count = atomic_load_explicit(&pojav_environ->eventCounter, memory_order_acquire);
    if (count >= EVENT_WINDOW_SIZE - UP_RESERVE) {
        int release = -1;
        if (type == EVENT_TYPE_KEY && i3 == 0 && i1 >= 0 && i1 < KEY_SLOTS) release = i1;
        if (type == EVENT_TYPE_MOUSE_BUTTON && i2 == 0 && i1 >= 0 && i1 < BUTTON_SLOTS)
            release = KEY_SLOTS + i1;
        if (count >= EVENT_WINDOW_SIZE || release < 0 || reservedUp[release]) {
            pthread_mutex_unlock(&eventLock);
            return;
        }
        usingReserve = reservedUp[release] = true;
    } else if (usingReserve) {
        memset(reservedUp, 0, sizeof(reservedUp));
        usingReserve = false;
    }
    GLFWInputEvent *event = &pojav_environ->events[pojav_environ->inEventIndex];
    event->type = type;
    event->i1 = i1;
    event->i2 = i2;
    event->i3 = i3;
    event->i4 = i4;

    if (++pojav_environ->inEventIndex >= EVENT_WINDOW_SIZE)
        pojav_environ->inEventIndex -= EVENT_WINDOW_SIZE;

    atomic_fetch_add_explicit(&pojav_environ->eventCounter, 1, memory_order_release);
    pthread_mutex_unlock(&eventLock);
}

void closeGLFWWindow() {
    /*
    jclass glfwClazz = (*runtimeJNIEnvPtr_JRE)->FindClass(runtimeJNIEnvPtr_JRE, "org/lwjgl/glfw/GLFW");
    assert(glfwClazz != NULL);
    jmethodID glfwMethod = (*runtimeJNIEnvPtr_JRE)->GetStaticMethodID(runtimeJNIEnvPtr_JRE, glfwMethod, "glfwSetWindowShouldClose", "(JZ)V");
    assert(glfwMethod != NULL);
    
    (*runtimeJNIEnvPtr_JRE)->CallStaticVoidMethod(
        runtimeJNIEnvPtr_JRE,
        glfwClazz, glfwMethod,
        (jlong) showingWindow, JNI_TRUE
    );
    */
    exit(-1);
}

/**
 * Hooked version of java.lang.UNIXProcess.forkAndExec()
 * which is used to handle the "open" command.
 */
jint
hooked_ProcessImpl_forkAndExec(JNIEnv *env, jobject process, jint mode, jbyteArray helperpath, jbyteArray prog, jbyteArray argBlock, jint argc, jbyteArray envBlock, jint envc, jbyteArray dir, jintArray std_fds, jboolean redirectErrorStream) {
    char *pProg = (char *)((*env)->GetByteArrayElements(env, prog, NULL));

    // Here we only handle the "xdg-open" command
    if (strcmp(basename(pProg), "xdg-open")) {
        (*env)->ReleaseByteArrayElements(env, prog, (jbyte *)pProg, 0);
        return orig_ProcessImpl_forkAndExec(env, process, mode, helperpath, prog, argBlock, argc, envBlock, envc, dir, std_fds, redirectErrorStream);
    }
    (*env)->ReleaseByteArrayElements(env, prog, (jbyte *)pProg, 0);

    Java_org_lwjgl_glfw_CallbackBridge_nativeClipboard(env, NULL, /* CLIPBOARD_OPEN */ 2002, argBlock);
    return 0;
}

void hookExec() {
    jclass cls;
    orig_ProcessImpl_forkAndExec = dlsym(RTLD_DEFAULT, "Java_java_lang_UNIXProcess_forkAndExec");
    if (!orig_ProcessImpl_forkAndExec) {
        orig_ProcessImpl_forkAndExec = dlsym(RTLD_DEFAULT, "Java_java_lang_ProcessImpl_forkAndExec");
        cls = (*runtimeJNIEnvPtr_JRE)->FindClass(runtimeJNIEnvPtr_JRE, "java/lang/ProcessImpl");
    } else {
        cls = (*runtimeJNIEnvPtr_JRE)->FindClass(runtimeJNIEnvPtr_JRE, "java/lang/UNIXProcess");
    }
    JNINativeMethod methods[] = {
        {"forkAndExec", "(I[B[B[BI[BI[B[IZ)I", (void *)&hooked_ProcessImpl_forkAndExec}
    };
    (*runtimeJNIEnvPtr_JRE)->RegisterNatives(runtimeJNIEnvPtr_JRE, cls, methods, 1);
    printf("Registered forkAndExec\n");
}

JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeSetUseInputStackQueue(JNIEnv *env, jclass clazz,
                                                               jboolean use_input_stack_queue) {
    // This entry point runs on ART after CallbackBridge initialization, before
    // game startup. GLFW-only games never have to call SDL notifyLauncher.
    // Do NOT resolve these methods from JNI_OnLoad (also used by :server).
    ensureNotifyLauncher(env);
    pojav_environ->isUseStackQueueCall = (int) use_input_stack_queue;
    // ★ 诊断：确认 Java 侧到底传了什么进来
    __android_log_print(ANDROID_LOG_INFO, "QCL_INPUT",
        "nativeSetUseInputStackQueue(%d)", (int) use_input_stack_queue);
}

JNIEXPORT jboolean JNICALL Java_org_lwjgl_glfw_CallbackBridge_nativeAttachThreadToOther(JNIEnv* env, jclass clazz, jboolean isAndroid, jboolean isUseStackQueueBool) {
#ifdef DEBUG
    LOGD("Debug: JNI attaching thread, isUseStackQueue=%d\n", isUseStackQueueBool);
#endif

    jboolean result;

    //isUseStackQueueCall = (int) isUseStackQueueBool;
    if (isAndroid) {
        result = attachThread(true, &runtimeJNIEnvPtr_ANDROID);
    } /* else {
        result = attachThread(false, &dalvikJNIEnvPtr_JRE);
        // getJavaInputBridge(&inputBridgeClass_JRE, &inputBridgeMethod_JRE);
    } */
    
    if (pojav_environ->isUseStackQueueCall && isAndroid && result) {
        isPrepareGrabPos = true;
    }
    return result;
}

JNIEXPORT jstring JNICALL Java_org_lwjgl_glfw_CallbackBridge_nativeClipboard(JNIEnv* env, jclass clazz, jint action, jbyteArray copySrc) {
#ifdef DEBUG
    LOGD("Debug: Clipboard access is going on\n", pojav_environ->isUseStackQueueCall);
#endif

    JNIEnv *dalvikEnv;
    (*dalvikJavaVMPtr)->AttachCurrentThread(dalvikJavaVMPtr, &dalvikEnv, NULL);
    assert(dalvikEnv != NULL);
    assert(bridgeClazz != NULL);
    LOGD("Clipboard: Obtaining method\n");
    jmethodID bridgeMethod = (*dalvikEnv)->GetStaticMethodID(dalvikEnv, bridgeClazz, "accessAndroidClipboard", "(ILjava/lang/String;)Ljava/lang/String;");
    assert(bridgeMethod != NULL);
    
    LOGD("Clipboard: Converting string\n");
    char *copySrcC = NULL;
    jstring copyDst = NULL;
    if (copySrc) {
        copySrcC = (char *)((*env)->GetByteArrayElements(env, copySrc, NULL));
        copyDst = (*dalvikEnv)->NewStringUTF(dalvikEnv, copySrcC);
    }

    LOGD("Clipboard: Calling 2nd\n");
    jstring pasteDst = convertStringJVM(dalvikEnv, env, (jstring) (*dalvikEnv)->CallStaticObjectMethod(dalvikEnv, bridgeClazz, bridgeMethod, action, copyDst));

    if (copySrc) {
        (*dalvikEnv)->DeleteLocalRef(dalvikEnv, copyDst);    
        (*env)->ReleaseByteArrayElements(env, copySrc, (jbyte *)copySrcC, 0);
    }
    (*dalvikJavaVMPtr)->DetachCurrentThread(dalvikJavaVMPtr);
    return pasteDst;
}

JNIEXPORT jboolean JNICALL
JavaCritical_org_lwjgl_glfw_CallbackBridge_nativeSetInputReady(jboolean inputReady) {
    pojav_environ->isInputReady = inputReady;
    return pojav_environ->isUseStackQueueCall;
}

JNIEXPORT jboolean JNICALL Java_org_lwjgl_glfw_CallbackBridge_nativeSetInputReady(JNIEnv* env, jclass clazz, jboolean inputReady) {
#ifdef DEBUG
    LOGD("Debug: Changing input state, isReady=%d, isUseStackQueueCall=%d\n", inputReady, pojav_environ->isUseStackQueueCall);
#endif
    // ★ 诊断：这条链路决定"输入是否放行"以及"走队列还是走直连"
    __android_log_print(ANDROID_LOG_INFO, "QCL_INPUT",
        "nativeSetInputReady(%d) -> isUseStackQueueCall=%d (env=%d)",
        (int) inputReady, (int) pojav_environ->isUseStackQueueCall,
        (int) pojav_environ->isUseStackQueueCall);
    pojav_environ->isInputReady = inputReady;
    return pojav_environ->isUseStackQueueCall;
}

// ★ 必须与游戏侧 jar 的调用签名一致：lwjgl-glfw.jar 的 GLFW.glfwSetInputMode
//   调 CallbackBridge.nativeSetGrabbing:(Z)V —— 单参数！老的三参数 (ZII)V 是 HMCL-PE 遗留，
//   ART 按描述符精确匹配，签名不符 → 找不到实现 → isGrabbing 恒 false
//   → VirtualMouseGrabThread 永不切 gameCursorMode → 视角转不动。
JNIEXPORT void JNICALL Java_org_lwjgl_glfw_CallbackBridge_nativeSetGrabbing(JNIEnv* env, jclass clazz, jboolean grabbing) {
    // LWJGL 3.4.1 SDLMouse repeats the requested flag even on error.
    // A matching failed/overridden request is not a second GLFW transition.
    if (!qclConsumeSdlGrabEcho(grabbing)) qclSetGrabState(grabbing);
}

void qclSetGrabState(jboolean grabbing) {
    if (pojav_environ == NULL) return;
    pthread_mutex_lock(&cursorLock);
    if (pojav_environ->isGrabbing == grabbing) {
        pthread_mutex_unlock(&cursorLock);
        return;
    }
    pojav_environ->isGrabbing = grabbing;
    if (pojav_environ->isUseStackQueueCall) {
        // A late menu MOVE must not be delivered as the first look event.
        // cLast is the last position visible to the game, including its own warps.
        pojav_environ->cursorX = pojav_environ->cLastX;
        pojav_environ->cursorY = pojav_environ->cLastY;
        pojav_environ->shouldUpdateMouse = false;
    }
    pthread_mutex_unlock(&cursorLock);

    JavaVM* dalvikJvm = pojav_environ->dalvikJavaVMPtr;
    if (dalvikJvm && pojav_environ->bridgeClazz && pojav_environ->method_onGrabStateChanged) {
        JNIEnv* dalvikEnv = NULL;
        jboolean needDetach = JNI_FALSE;
        jint envResult = (*dalvikJvm)->GetEnv(dalvikJvm, (void**) &dalvikEnv, JNI_VERSION_1_4);
        if (envResult == JNI_EDETACHED) {
            envResult = (*dalvikJvm)->AttachCurrentThread(dalvikJvm, &dalvikEnv, NULL);
            needDetach = JNI_TRUE;
        }
        if (envResult == JNI_OK && dalvikEnv != NULL) {
            (*dalvikEnv)->CallStaticVoidMethod(dalvikEnv, pojav_environ->bridgeClazz,
                                               pojav_environ->method_onGrabStateChanged, grabbing);
            if ((*dalvikEnv)->ExceptionCheck(dalvikEnv)) {
                (*dalvikEnv)->ExceptionClear(dalvikEnv);
            }
        }
        if (needDetach && envResult == JNI_OK) {
            (*dalvikJvm)->DetachCurrentThread(dalvikJvm);
        }
    }
}

JNIEXPORT jboolean JNICALL Java_org_lwjgl_glfw_CallbackBridge_nativeIsGrabbing(JNIEnv* env, jclass clazz) {
    pthread_mutex_lock(&cursorLock);
    jboolean value = pojav_environ->isGrabbing;
    pthread_mutex_unlock(&cursorLock);
    return value;
}

/**
 * ★★★★★ 2026-10-12 新增（移植自 FCL 的 `critical_reset_input_state` / `nativeResetInputState`）：
 * **复位原生侧的按键/鼠标按下状态**。
 *
 * <p>为什么必须要它（用户实测「打开一次 ESC / 背包后卡在鼠标模式，
 * 返回游戏视角还跟着点的地方跑、方向轮盘也消失」）：
 * 游戏侧与启动器侧各存一份"哪些键按着"的状态，切菜单/切窗口时若只更新了一侧，
 * 就会永久错位 —— 表现为"以为你一直按着某键"或"以为还在鼠标模式"。
 * FCL 的做法是在**窗口失焦**和**退出**时把两边都清零（见 JVMActivity）。
 *
 * <p>这里清的是 QCL 侧真正在用的两份按下表（都在 pojav_environ 里，
 * 由 nativeInitGLFWNativeBridge 从游戏侧 jar 的静态字段取到）：
 * <ul>
 *   <li>{@code keyDownBuffer}：按实际容量</li>
 *   <li>{@code mouseDownBuffer}：按实际容量</li>
 * </ul>
 *
 * <p>★ Java 侧由 {@code CallbackBridge.resetInputState()} 调用，
 * 那里还会补一个 SDL 的 ACTION_UP 并清掉修饰键状态。
 */
JNIEXPORT void JNICALL Java_org_lwjgl_glfw_CallbackBridge_nativeResetInputState(JNIEnv* env, jclass clazz) {
    if (pojav_environ == NULL) {
        return;
    }
    if (pojav_environ->keyDownBuffer != NULL) {
        memset(pojav_environ->keyDownBuffer, 0, pojav_environ->keyDownBytes);
    }
    if (pojav_environ->mouseDownBuffer != NULL) {
        memset(pojav_environ->mouseDownBuffer, 0, pojav_environ->mouseDownBytes);
    }
    __android_log_print(ANDROID_LOG_INFO, "QCL_INPUT",
                        "nativeResetInputState: keyDownBuffer/mouseDownBuffer 已清零");
}

JNIEXPORT jboolean JNICALL Java_org_lwjgl_glfw_CallbackBridge_nativeSendChar(JNIEnv* env, jclass clazz, jchar codepoint /* jint codepoint */) {
    if (pojav_environ->GLFW_invoke_Char && pojav_environ->isInputReady) {
        if (pojav_environ->isUseStackQueueCall) {
            sendData(EVENT_TYPE_CHAR, codepoint, 0, 0, 0);
        } else {
            pojav_environ->GLFW_invoke_Char((void*) pojav_environ->showingWindow, (unsigned int) codepoint);
            // return lwjgl2_triggerCharEvent(codepoint);
        }
        return JNI_TRUE;
    }
    return JNI_FALSE;
}

JNIEXPORT jboolean JNICALL Java_org_lwjgl_glfw_CallbackBridge_nativeSendCharMods(JNIEnv* env, jclass clazz, jchar codepoint, jint mods) {
    if (pojav_environ->GLFW_invoke_CharMods && pojav_environ->isInputReady) {
        if (pojav_environ->isUseStackQueueCall) {
            sendData(EVENT_TYPE_CHAR_MODS, (unsigned int) codepoint, mods, 0, 0);
        } else {
            pojav_environ->GLFW_invoke_CharMods((void*) pojav_environ->showingWindow, codepoint, mods);
        }
        return JNI_TRUE;
    }
    return JNI_FALSE;
}
/*
JNIEXPORT void JNICALL Java_org_lwjgl_glfw_CallbackBridge_nativeSendCursorEnter(JNIEnv* env, jclass clazz, jint entered) {
    if (pojav_environ->GLFW_invoke_CursorEnter && isInputReady) {
        pojav_environ->GLFW_invoke_CursorEnter(showingWindow, entered);
    }
}
*/
// In direct mode LWJGLX subtracts lastPhysicalX/Y, NOT the window centre.
// In queued mode Minecraft may call glfwSetCursorPos before OR after grabbing.
// Only the bridge knows that game's actual origin. Keep it in double precision.
static void sendCursorMotion(double x, double y, bool relative) {
    if (!isfinite(x) || !isfinite(y) || !pojav_environ->isInputReady ||
            !pojav_environ->GLFW_invoke_CursorPos) return;

    pthread_mutex_lock(&cursorLock);
    if ((pojav_environ->isGrabbing == JNI_TRUE) != relative) {
        pthread_mutex_unlock(&cursorLock);
        return; // UI handler has not yet seen a mode change.
    }
    if (relative) {
        x += pojav_environ->cursorX;
        y += pojav_environ->cursorY;
    }
    pojav_environ->cursorX = x;
    pojav_environ->cursorY = y;
    const bool queued = pojav_environ->isUseStackQueueCall;
    if (!queued) {
        pojav_environ->cLastX = x;
        pojav_environ->cLastY = y;
    }
    pthread_mutex_unlock(&cursorLock);

    if (!pojav_environ->isCursorEntered) {
        if (pojav_environ->GLFW_invoke_CursorEnter) {
            pojav_environ->isCursorEntered = true;
            if (queued) sendData(EVENT_TYPE_CURSOR_ENTER, 1, 0, 0, 0);
            else pojav_environ->GLFW_invoke_CursorEnter((void*) pojav_environ->showingWindow, 1);
        } else if (relative) {
            pojav_environ->isCursorEntered = true;
        }
    }
    if (!queued) {
        if (getenv("QCL_DBG_INPUT")) {
            __android_log_print(ANDROID_LOG_INFO, "QCL_INPUT",
                    "cursor %s x=%.2f y=%.2f", relative ? "look" : "menu", x, y);
        }
        pojav_environ->GLFW_invoke_CursorPos((void*) pojav_environ->showingWindow, x, y);
    }
}

JNIEXPORT void JNICALL Java_org_lwjgl_glfw_CallbackBridge_nativeSendCursorPos(
        JNIEnv* env, jclass clazz, jfloat x, jfloat y) {
    sendCursorMotion(x, y, false);
}

JNIEXPORT void JNICALL Java_org_lwjgl_glfw_CallbackBridge_nativeSendCursorDelta(
        JNIEnv* env, jclass clazz, jfloat dx, jfloat dy) {
    sendCursorMotion(dx, dy, true);
}

JNIEXPORT void JNICALL Java_org_lwjgl_glfw_CallbackBridge_nativeSendKey(JNIEnv* env, jclass clazz, jint key, jint scancode, jint action, jint mods) {
    if (pojav_environ->GLFW_invoke_Key && pojav_environ->isInputReady) {
        if (pojav_environ->isUseStackQueueCall) {
            sendData(EVENT_TYPE_KEY, key, scancode, action, mods);
        } else {
            pojav_environ->GLFW_invoke_Key((void*) pojav_environ->showingWindow, key, scancode, action, mods);
        }
    }
}

JNIEXPORT void JNICALL Java_org_lwjgl_glfw_CallbackBridge_nativeSendMouseButton(JNIEnv* env, jclass clazz, jint button, jint action, jint mods) {
    // ★ 2026-09-17 诊断打点：1.20.6 鼠标能移动但按不下去，这里把真实分支打出来。
    // ★ 2026-09-18 补注：状态位统一到 pojav_environ 后，日志里 isInputReady 与
    //   pojav_environ->isInputReady 已是**同一份**（原来打两份是为了暴露"两套存储"病灶）。
    if (getenv("QCL_DBG_INPUT")) {
        __android_log_print(ANDROID_LOG_INFO, "QCL_INPUT",
            "sendMouseButton btn=%d act=%d mods=%d | isInputReady=%d isUseStackQueueCall=%d "
            "invoke_MouseButton=%p",
            button, action, mods,
            (int) pojav_environ->isInputReady, (int) pojav_environ->isUseStackQueueCall,
            (void*) pojav_environ->GLFW_invoke_MouseButton);
    }
    if (pojav_environ->isInputReady) {
        if (button == -1) {
            // Notify to prepare set new grab pos
            isPrepareGrabPos = true;
        } else if (pojav_environ->GLFW_invoke_MouseButton) {
            if (pojav_environ->isUseStackQueueCall) {
                sendData(EVENT_TYPE_MOUSE_BUTTON, button, action, mods, 0);
            } else {
                pojav_environ->GLFW_invoke_MouseButton((void*) pojav_environ->showingWindow, button, action, mods);
            }
        }
    }
}

JNIEXPORT void JNICALL Java_org_lwjgl_glfw_CallbackBridge_nativeSendScreenSize(JNIEnv* env, jclass clazz, jint width, jint height) {
    // ★★★ 2026-09-18：同 showingWindow / isGrabbing，savedWidth/Height 也曾经是
    // 「utils.h 的 static」与「environ.h 结构体字段」两份 —— 这里写 static 那份，
    // 而 egl_bridge.c 写 pojav_environ->savedWidth、pojavStartPumping 读
    // pojav_environ->savedWidth 做 monitor size 上报，于是屏幕尺寸永远对不上。
    // 对齐 FCL/.../jni/input_bridge_v3.c:640-641，统一写结构体。
    if (width <= 0 || height <= 0) return;
    pthread_mutex_lock(&cursorLock);
    pojav_environ->savedWidth = width;
    pojav_environ->savedHeight = height;
    const bool queued = pojav_environ->isUseStackQueueCall;
    const bool ready = pojav_environ->isInputReady;
    // internalWindowSizeChanged in both GLFW jars invokes BOTH callbacks.
    // One coherent, coalesced size replaces the two unhandled event types.
    if (ready && queued) pojav_environ->shouldUpdateMonitorSize = true;
    pthread_mutex_unlock(&cursorLock);
    if (!ready || queued) return;
    if (pojav_environ->GLFW_invoke_FramebufferSize)
        pojav_environ->GLFW_invoke_FramebufferSize((void*) pojav_environ->showingWindow, width, height);
    if (pojav_environ->GLFW_invoke_WindowSize)
        pojav_environ->GLFW_invoke_WindowSize((void*) pojav_environ->showingWindow, width, height);
}

JNIEXPORT void JNICALL Java_org_lwjgl_glfw_CallbackBridge_nativeSendScroll(JNIEnv* env, jclass clazz, jdouble xoffset, jdouble yoffset) {
    if (pojav_environ->GLFW_invoke_Scroll && pojav_environ->isInputReady) {
        if (pojav_environ->isUseStackQueueCall) {
            sendData(EVENT_TYPE_SCROLL, xoffset, yoffset, 0, 0);
        } else {
            pojav_environ->GLFW_invoke_Scroll((void*) pojav_environ->showingWindow, (double) xoffset, (double) yoffset);
        }
    }
}

JNIEXPORT void JNICALL Java_org_lwjgl_glfw_GLFW_nglfwSetShowingWindow(JNIEnv* env, jclass clazz, jlong window) {
    pojav_environ->showingWindow = (long) window;
}

JNIEXPORT void JNICALL Java_org_lwjgl_glfw_CallbackBridge_nativeSetWindowAttrib(JNIEnv* env, jclass clazz, jint attrib, jint value) {
    if (!pojav_environ->showingWindow || !pojav_environ->isUseStackQueueCall) {
        // If the window is not shown, there is nothing to do yet.
        // For Minecraft < 1.13, calling to JNI functions here crashes the JVM for some reason, therefore it is skipped for now.
        return;
    }

    // This runs on Android's UI thread. Do not use a JNIEnv from the game's JVM
    // here. Deliver on its own pump thread, using the class cached at startup.
    sendData(EVENT_TYPE_WINDOW_ATTRIB, attrib, value, 0, 0);
}

JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_CallbackBridge_setClass(JNIEnv *env, jclass clazz) {
    inputBridgeMethod_ANDROID = (*env)->GetStaticMethodID(env, clazz, "receiveCallback", "(IIIII)V");
    inputBridgeClass_ANDROID = (*env)->NewGlobalRef(env, clazz);
}


/*
 * [1.1.0 移植自 FCL] GLFW 事件泵函数。
 * 定制版 GLFW.java 的 GLFW$Functions 需要 pojavStartPumping/pojavPumpEvents/
 * pojavStopPumping 三个符号（apiGetFunctionAddress 查找），QCL 原版缺失
 * -> "A required function is missing: pojavPumpEvents" -> GLFW 初始化失败。
 */

static JNIEnv *currentGameEnv(void) {
    JNIEnv *env = NULL;
    JavaVM *vm = pojav_environ->runtimeJavaVMPtr;
    if (vm == NULL || !pojav_environ->vmGlfwClass ||
        (*vm)->GetEnv(vm, (void **) &env, JNI_VERSION_1_4) != JNI_OK) return NULL;
    return env;
}

// The pump processes many events inside one native call. A failed window
// notification must be reported and cleared before dispatching another one.
static void checkWindowCallback(JNIEnv *env) {
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionDescribe(env);
        (*env)->ExceptionClear(env);
    }
}

void updateWindowSize(void *window) {
    JNIEnv *env = currentGameEnv();
    if (env && pojav_environ->method_internalWindowSizeChanged) {
        (*env)->CallStaticVoidMethod(env, pojav_environ->vmGlfwClass,
                  pojav_environ->method_internalWindowSizeChanged, (jlong) window);
        checkWindowCallback(env);
    }
}

static void updateWindowAttrib(void *window, int attrib, int value) {
    if ((long) window != pojav_environ->showingWindow) return;
    JNIEnv *env = currentGameEnv();
    if (env && pojav_environ->method_glftSetWindowAttrib) {
        (*env)->CallStaticVoidMethod(env, pojav_environ->vmGlfwClass,
                  pojav_environ->method_glftSetWindowAttrib, (jlong) window, attrib, value);
        checkWindowCallback(env);
    }
}

void pojavPumpEvents(void *window) {
    pthread_mutex_lock(&cursorLock);
    bool move = pojav_environ->shouldUpdateMouse && pojav_environ->GLFW_invoke_CursorPos;
    double x = pojav_environ->frameCursorX, y = pojav_environ->frameCursorY;
    if (move) {
        // A frame may be cancelled between StartPumping and the first window.
        // Only a delivered pair may serve as the next relative origin.
        pojav_environ->cLastX = x;
        pojav_environ->cLastY = y;
    }
    pthread_mutex_unlock(&cursorLock);
    if (move) {
        // Preserve fractional input (especially negative subpixel motion).
        pojav_environ->GLFW_invoke_CursorPos(window, x, y);
    }
    if (pojav_environ->monitorSizeConsumed) updateWindowSize(window);

    size_t index = pojav_environ->outEventIndex;
    // When all slots are filled, begin == end. Always consume the snapshot count.
    for (size_t remaining = pojav_environ->inEventCount; remaining != 0; --remaining) {
        GLFWInputEvent event = pojav_environ->events[index];
        switch (event.type) {
            case EVENT_TYPE_WINDOW_ATTRIB:
                updateWindowAttrib(window, event.i1, event.i2);
                break;
            case EVENT_TYPE_CHAR:
                if (pojav_environ->GLFW_invoke_Char)
                    pojav_environ->GLFW_invoke_Char(window, event.i1);
                break;
            case EVENT_TYPE_CHAR_MODS:
                if (pojav_environ->GLFW_invoke_CharMods)
                    pojav_environ->GLFW_invoke_CharMods(window, event.i1, event.i2);
                break;
            case EVENT_TYPE_KEY:
                if (pojav_environ->GLFW_invoke_Key)
                    pojav_environ->GLFW_invoke_Key(window, event.i1, event.i2, event.i3, event.i4);
                break;
            case EVENT_TYPE_MOUSE_BUTTON:
                // ★ 诊断：确认队列消费端真的收到了鼠标按键
                if (getenv("QCL_DBG_INPUT")) {
                    __android_log_print(ANDROID_LOG_INFO, "QCL_INPUT",
                        "Pump MOUSE_BUTTON btn=%d act=%d mods=%d invoke=%p",
                        event.i1, event.i2, event.i3,
                        (void*) pojav_environ->GLFW_invoke_MouseButton);
                }
                if (pojav_environ->GLFW_invoke_MouseButton)
                    pojav_environ->GLFW_invoke_MouseButton(window, event.i1, event.i2, event.i3);
                break;
            case EVENT_TYPE_CURSOR_ENTER:
                if (pojav_environ->GLFW_invoke_CursorEnter)
                    pojav_environ->GLFW_invoke_CursorEnter(window, event.i1);
                break;
            case EVENT_TYPE_SCROLL:
                if (pojav_environ->GLFW_invoke_Scroll)
                    pojav_environ->GLFW_invoke_Scroll(window, event.i1, event.i2);
                break;
        }

        index++;
        if (index >= EVENT_WINDOW_SIZE)
            index -= EVENT_WINDOW_SIZE;
    }
}

/** Prepare the library for sending out callbacks to all windows */
void pojavStartPumping() {
    size_t counter = atomic_load_explicit(&pojav_environ->eventCounter, memory_order_acquire);
    size_t index = pojav_environ->outEventIndex;

    size_t targetIndex = (index + counter) % EVENT_WINDOW_SIZE;

    // Only accessed by one unique thread, no need to atomic store
    pojav_environ->inEventCount = counter;
    pojav_environ->outTargetIndex = targetIndex;

    //PumpEvents is called for every window, so this logic should be there in order to correctly distribute events to all windows.
    pthread_mutex_lock(&cursorLock);
    pojav_environ->shouldUpdateMouse = pojav_environ->isUseStackQueueCall &&
            pojav_environ->GLFW_invoke_CursorPos &&
            (pojav_environ->cLastX != pojav_environ->cursorX ||
             pojav_environ->cLastY != pojav_environ->cursorY);
    if (pojav_environ->shouldUpdateMouse) {
        pojav_environ->frameCursorX = pojav_environ->cursorX;
        pojav_environ->frameCursorY = pojav_environ->cursorY;
    }
    int width = pojav_environ->savedWidth, height = pojav_environ->savedHeight;
    pojav_environ->monitorSizeConsumed = pojav_environ->shouldUpdateMonitorSize;
    pojav_environ->shouldUpdateMonitorSize = false;
    pthread_mutex_unlock(&cursorLock);
    if (pojav_environ->monitorSizeConsumed) {
        JNIEnv *env = currentGameEnv();
        if (env && pojav_environ->method_internalChangeMonitorSize) {
            (*env)->CallStaticVoidMethod(env, pojav_environ->vmGlfwClass,
                      pojav_environ->method_internalChangeMonitorSize, width, height);
            checkWindowCallback(env);
        } else {
            pojav_environ->monitorSizeConsumed = false;
            pthread_mutex_lock(&cursorLock);
            pojav_environ->shouldUpdateMonitorSize = true;
            pthread_mutex_unlock(&cursorLock);
        }
    }
}

/** Prepare the library for the next round of new events */
void pojavStopPumping() {
    pojav_environ->outEventIndex = pojav_environ->outTargetIndex;

    // New events may have arrived while pumping, so remove only the difference before the start and end of execution
    atomic_fetch_sub_explicit(&pojav_environ->eventCounter, pojav_environ->inEventCount,
                              memory_order_release);
    pojav_environ->inEventCount = 0;
    pthread_mutex_lock(&cursorLock);
    pojav_environ->shouldUpdateMouse = false;
    pthread_mutex_unlock(&cursorLock);
    // A resize queued during the pump belongs to the next frame.
    pojav_environ->monitorSizeConsumed = false;
}

/*
 * ★★★ 1.1.2 修复「进存档后 Ticking screen 崩溃」（照搬 FCL input_bridge_v3.c，一个字不改）：
 *   MC 崩溃报告：java.lang.UnsatisfiedLinkError:
 *     'void org.lwjgl.glfw.GLFW.glfwSetCursorPos(long, double, double)'
 *     at eyv.a(MouseHandler:489) → Ticking screen → 游戏退出（随后关音频踩已销毁 mutex 报 SIGABRT，属二次伤害）。
 *   根因：QCL 移植 input_bridge_v3.c 时只搬了注释、漏掉了下面这一组 JNI 实现。
 *   MC 的 MouseHandler 在屏幕 tick 中调 glfwSetCursorPos 归中镜头，缺符号即崩；
 *   nglfwGetCursorPos / nglfwGetCursorPosA 是 MC 轮询光标位置的同族符号，一并补齐。
 *   （手柄/SDL 的 JNI 符号 FCL 虽有，但 QCL Java 侧无对应 native 声明、零引用，不搬。）
 */

static void readCursor(double *x, double *y) {
    pthread_mutex_lock(&cursorLock);
    if (x) *x = pojav_environ->cursorX;
    if (y) *y = pojav_environ->cursorY;
    pthread_mutex_unlock(&cursorLock);
}

// The bundled wrappers pass the buffer itself, not an address adjusted by
// its current position. Respect buffer position, capacity and optional nulls.
static double *cursorOutput(JNIEnv *env, jobject buffer) {
    if (!buffer || (*env)->ExceptionCheck(env)) return NULL;
    jlong capacity = (*env)->GetDirectBufferCapacity(env, buffer);
    if (capacity <= 0) return NULL;
    jclass cls = (*env)->GetObjectClass(env, buffer);
    if (!cls) return NULL;
    jmethodID position = (*env)->GetMethodID(env, cls, "position", "()I");
    (*env)->DeleteLocalRef(env, cls);
    if (!position) return NULL;
    jint index = (*env)->CallIntMethod(env, buffer, position);
    if ((*env)->ExceptionCheck(env) || index < 0 || index >= capacity) return NULL;
    double *base = (*env)->GetDirectBufferAddress(env, buffer);
    return base ? base + index : NULL;
}

JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_GLFW_nglfwGetCursorPos(JNIEnv *env, __attribute__((unused)) jclass clazz,
                                           __attribute__((unused)) jlong window, jobject xpos,
                                           jobject ypos) {
    double *x = cursorOutput(env, xpos);
    double *y = cursorOutput(env, ypos);
    readCursor(x, y);
}

JNIEXPORT void JNICALL
JavaCritical_org_lwjgl_glfw_GLFW_nglfwGetCursorPosA(__attribute__((unused)) jlong window,
                                                    jint lengthx, jdouble *xpos, jint lengthy,
                                                    jdouble *ypos) {
    readCursor(lengthx > 0 ? xpos : NULL, lengthy > 0 ? ypos : NULL);
}

JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_GLFW_nglfwGetCursorPosA(JNIEnv *env, __attribute__((unused)) jclass clazz,
                                            __attribute__((unused)) jlong window,
                                            jdoubleArray xpos, jdoubleArray ypos) {
    double x, y;
    readCursor(&x, &y);
    if (xpos && (*env)->GetArrayLength(env, xpos) > 0)
        (*env)->SetDoubleArrayRegion(env, xpos, 0, 1, &x);
    if (ypos && (*env)->GetArrayLength(env, ypos) > 0)
        (*env)->SetDoubleArrayRegion(env, ypos, 0, 1, &y);
}

JNIEXPORT void JNICALL
JavaCritical_org_lwjgl_glfw_GLFW_glfwSetCursorPos(__attribute__((unused)) jlong window,
                                                  jdouble xpos,
                                                  jdouble ypos) {
    if (!isfinite(xpos) || !isfinite(ypos)) return;
    pthread_mutex_lock(&cursorLock);
    pojav_environ->cLastX = pojav_environ->cursorX = xpos;
    pojav_environ->cLastY = pojav_environ->cursorY = ypos;
    pojav_environ->shouldUpdateMouse = false;
    pthread_mutex_unlock(&cursorLock);
}

JNIEXPORT void JNICALL
Java_org_lwjgl_glfw_GLFW_glfwSetCursorPos(__attribute__((unused)) JNIEnv *env,
                                          __attribute__((unused)) jclass clazz,
                                          __attribute__((unused)) jlong window, jdouble xpos,
                                          jdouble ypos) {
    JavaCritical_org_lwjgl_glfw_GLFW_glfwSetCursorPos(window, xpos, ypos);
}

/*
 * ============================================================================
 * ★★★★★ 2026-10-12 补齐「手柄 + SDL 文本输入」（用户要求「全部抄过来」）
 *
 *   上面那段注释原本写着「手柄/SDL 的 JNI 符号 FCL 虽有，但 QCL Java 侧无对应
 *   native 声明、零引用，不搬」—— 现在 Java 侧声明已经补上（CallbackBridge 的
 *   两个 gamepad buffer、SdlBridge 的文本输入与手柄子系统），所以必须一起搬过来，
 *   否则类初始化时就会 UnsatisfiedLinkError：'ByteBuffer ...nativeCreateGamepadButtonBuffer()'。
 * ============================================================================
 */

/* ---- 手柄直通：把 pojav_environ->gamepadState 直接暴露成 Java 的 DirectByteBuffer ---- */
JNIEXPORT jobject JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeCreateGamepadButtonBuffer(JNIEnv *env,
                                                                  __attribute__((unused)) jclass clazz) {
    return (*env)->NewDirectByteBuffer(env, pojav_environ->gamepadState.buttons,
                                       sizeof(pojav_environ->gamepadState.buttons));
}

JNIEXPORT jobject JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeCreateGamepadAxisBuffer(JNIEnv *env,
                                                                __attribute__((unused)) jclass clazz) {
    return (*env)->NewDirectByteBuffer(env, pojav_environ->gamepadState.axes,
                                       sizeof(pojav_environ->gamepadState.axes));
}

/* ---- SDL 文本输入（照 FCL）：SDL3 的文本输入 API 必须在主线程调用，用 SDL_RunOnMainThread 投递 ---- */
typedef struct SDL_Window SDL_Window;
typedef uint32_t SDL_PropertiesID;
typedef void (*SDL_MainThreadCallback)(void *userdata);
typedef bool (*sdlStartTextInput_t)(SDL_Window *, SDL_PropertiesID);
typedef bool (*sdlStopTextInput_t)(SDL_Window *);
typedef bool (*sdlRunOnMainThread_t)(SDL_MainThreadCallback, void *, bool);

/* 由 sdl_hook.c 提供：返回首个成功创建的 SDL 窗口（SDL 渲染路径存活的判据）。 */
extern SDL_Window *sdlHookGetPrimaryWindow(void);

static void qclSdlTextInputMainThreadCallback(void *userdata) {
    void *handle = dlopen("libSDL3.so", RTLD_NOW);
    if (handle == NULL) {
        __android_log_print(ANDROID_LOG_ERROR, "QCL_INPUT",
                            "文本输入: libSDL3.so dlopen 失败");
        return;
    }
    SDL_Window *window = sdlHookGetPrimaryWindow();
    if (window == NULL) {
        __android_log_print(ANDROID_LOG_WARN, "QCL_INPUT",
                            "文本输入: 暂无 SDL 窗口，跳过");
        return;
    }
    if (userdata != NULL) {
        sdlStartTextInput_t start = (sdlStartTextInput_t) dlsym(handle, "SDL_StartTextInput");
        if (start != NULL) {
            start(window, 0);
            __android_log_print(ANDROID_LOG_INFO, "QCL_INPUT", "文本输入: SDL_StartTextInput OK");
        } else {
            __android_log_print(ANDROID_LOG_ERROR, "QCL_INPUT",
                                "文本输入: 找不到 SDL_StartTextInput");
        }
    } else {
        sdlStopTextInput_t stop = (sdlStopTextInput_t) dlsym(handle, "SDL_StopTextInput");
        if (stop != NULL) {
            stop(window);
            __android_log_print(ANDROID_LOG_INFO, "QCL_INPUT", "文本输入: SDL_StopTextInput OK");
        } else {
            __android_log_print(ANDROID_LOG_ERROR, "QCL_INPUT",
                                "文本输入: 找不到 SDL_StopTextInput");
        }
    }
}

JNIEXPORT jboolean JNICALL
Java_org_lwjgl_glfw_CallbackBridge_nativeIsSdlRelativeMouseMode(__attribute__((unused)) JNIEnv *env,
                                                                __attribute__((unused)) jclass clazz) {
    // ★★★★★ 2026-10-12 新增（修「滑动屏幕出现巨大视角偏移」）：
    //   直接问 **SDL 自己的真实相对模式**，而不是用启动器侧的 isGrabbing 猜。
    //   为什么必须这样：发"相对增量"还是"绝对坐标"必须与 SDL 当前怎么解释严格对应，
    //   一旦错位（把增量当绝对坐标），光标会被搬到屏幕角落 ⇒ 每次滑动都巨大跳变。
    //
    //   取不到窗口/符号时**返回 false**（= 按绝对坐标发）—— 这一侧是安全的：
    //   绝对坐标在非相对模式下是正确的；而在相对模式下把绝对坐标当增量，
    //   退化为"小位移"，不会产生跳变，比反过来安全得多。
    void *handle = dlopen("libSDL3.so", RTLD_NOW);
    if (handle == NULL) {
        return JNI_FALSE;
    }
    void *win = (void *) sdlHookGetPrimaryWindow();
    if (win == NULL) {
        return JNI_FALSE;
    }
    typedef bool (*getRel_t)(void *);
    getRel_t getRel = (getRel_t) dlsym(handle, "SDL_GetWindowRelativeMouseMode");
    if (getRel == NULL) {
        return JNI_FALSE;
    }
    return getRel(win) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_org_libsdl_app_SdlBridge_nativeIsSdlRenderActive(__attribute__((unused)) JNIEnv *env,
                                                      __attribute__((unused)) jclass clazz) {
    // SDL 渲染路径以「首个 SDL 窗口已创建」为标志；仅手柄子系统初始化 SDL 时没有窗口。
    return sdlHookGetPrimaryWindow() != NULL ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_org_libsdl_app_SdlBridge_nativeSetNativeTextInputActive(__attribute__((unused)) JNIEnv *env,
                                                             __attribute__((unused)) jclass clazz,
                                                             jboolean active) {
    if (sdlHookGetPrimaryWindow() == NULL) {
        __android_log_print(ANDROID_LOG_WARN, "QCL_INPUT",
                            "setNativeTextInputActive: 暂无 SDL 窗口（SDL 渲染路径未启用）");
        return JNI_FALSE;
    }
    void *handle = dlopen("libSDL3.so", RTLD_NOW);
    if (handle == NULL) {
        __android_log_print(ANDROID_LOG_ERROR, "QCL_INPUT",
                            "setNativeTextInputActive: libSDL3.so dlopen 失败");
        return JNI_FALSE;
    }
    sdlRunOnMainThread_t runOnMain =
            (sdlRunOnMainThread_t) dlsym(handle, "SDL_RunOnMainThread");
    if (runOnMain == NULL) {
        __android_log_print(ANDROID_LOG_ERROR, "QCL_INPUT",
                            "setNativeTextInputActive: 找不到 SDL_RunOnMainThread");
        return JNI_FALSE;
    }
    // SDL3 文本输入 API 要求主线程，经 SDL_RunOnMainThread 投递；
    // 不等待完成，激活结果由 SDL 回调 showTextInput 异步镜像回 Java 层。
    bool result = runOnMain(qclSdlTextInputMainThreadCallback,
                            (void *) (intptr_t) (active ? 1 : 0), false);
    if (!result) {
        __android_log_print(ANDROID_LOG_ERROR, "QCL_INPUT",
                            "setNativeTextInputActive: SDL_RunOnMainThread 投递失败");
    }
    return result ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_org_libsdl_app_SdlBridge_nativeInitializeControllerSubsystems(__attribute__((unused)) JNIEnv *env,
                                                                   __attribute__((unused)) jclass clazz) {
    // MC 26.2+ 挂 Controlify 等手柄 mod 时会请求初始化 gamepad/joystick 子系统。
    // SDL3 的子系统初始化由 SDL_InitSubSystem 完成，而它已被 sdl_hook.c 挂钩；
    // 这里只需保证 SDL 库已加载（其 JNI_OnLoad 已在启动器侧完成注册）。
    void *handle = dlopen("libSDL3.so", RTLD_NOW);
    __android_log_print(handle != NULL ? ANDROID_LOG_INFO : ANDROID_LOG_WARN, "QCL_INPUT",
                        "initializeControllerSubsystems: libSDL3.so %s",
                        handle != NULL ? "已加载" : "加载失败");
}

