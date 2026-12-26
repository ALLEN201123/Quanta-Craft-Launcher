/*
 * Copyright (c) 2013, Oracle and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores, CA 94065 USA
 * or visit www.oracle.com if you need additional information or have any
 * questions.
 */
#include <android/log.h>
#include <dlfcn.h>
#include <errno.h>
#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <pthread.h>
#include <unistd.h>
// Boardwalk: missing include
#include <string.h>

#include "log.h"
#include "utils.h"
#include <stdarg.h>

/* ★★★★★ 1.6.6：**native 日志同时写文件**
 *
 * 为什么需要：服务端跑在 :server 子进程里，launchAPIInstaller 的 native
 * 阶段出错时只写 logcat（LOGE），而玩家拿到的诊断是 <serverDir>/qcl-launch.log
 * —— 两边对不上，日志就断在"调用 launchAPIInstaller"这一行。
 *
 * 做法：从环境变量 QCL_NATIVE_LOG 取日志文件路径，open 一次常驻，
 * 每条 LOG 都 append 进去。取不到就只写 logcat（不影响功能）。
 */
static FILE* g_native_log = NULL;
static pthread_once_t g_log_once = PTHREAD_ONCE_INIT;

static void open_native_log_once(void) {
    const char* path = getenv("QCL_NATIVE_LOG");
    if (path != NULL && path[0] != '\0') {
        g_native_log = fopen(path, "a");
    }
}

static void native_log(const char* level, const char* fmt, ...) {
    pthread_once(&g_log_once, open_native_log_once);
    va_list ap1, ap2;
    va_start(ap1, fmt);
    va_copy(ap2, ap1);
    __android_log_vprint(level[0] == 'E' ? ANDROID_LOG_ERROR : ANDROID_LOG_INFO,
                         "QCLNative", fmt, ap1);
    if (g_native_log != NULL) {
        fprintf(g_native_log, "[native/%s] ", level);
        vfprintf(g_native_log, fmt, ap2);
        fputc('\n', g_native_log);
        fflush(g_native_log);
    }
    va_end(ap2);
    va_end(ap1);
}

#define NLOGI(...) native_log("I", __VA_ARGS__)
#define NLOGE(...) native_log("E", __VA_ARGS__)


// Uncomment to try redirect signal handling to JVM
// #define TRY_SIG2JVM

// PojavLancher: fixme: are these wrong?
#define FULL_VERSION "1.8.0-internal"
#define DOT_VERSION "1.8"

static const char* const_progname = "java";
static const char* const_launcher = "openjdk";
static const char** const_jargs = NULL;
static const char** const_appclasspath = NULL;
static const jboolean const_javaw = JNI_FALSE;
static const jboolean const_cpwildcard = JNI_TRUE;
static const jint const_ergo_class = 0; // DEFAULT_POLICY
// Normal builds leave signals to Android and HotSpot. The old fallback
// treated SIG_DFL and SIG_IGN as callable pointers, including on SIGPIPE.
#ifdef TRY_SIG2JVM
#include <signal.h>
static int (*JVM_handle_linux_signal)(int, siginfo_t *, void *, int);

static void android_sigaction(int sig, siginfo_t *info, void *context) {
    int saved = errno;
    JVM_handle_linux_signal(sig, info, context, 1);
    errno = saved;
}
#endif

typedef jint JNI_CreateJavaVM_func(JavaVM **pvm, void **penv, void *args);

typedef jint JLI_Launch_func(int argc, char ** argv, /* main argc, argc */
        int jargc, const char** jargv,          /* java args */
        int appclassc, const char** appclassv,  /* app classpath */
        const char* fullversion,                /* full version defined */
        const char* dotversion,                 /* dot version defined */
        const char* pname,                      /* program name */
        const char* lname,                      /* launcher name */
        jboolean javaargs,                      /* JAVA_ARGS */
        jboolean cpwildcard,                    /* classpath wildcard*/
        jboolean javaw,                         /* windows-only javaw */
        jint ergo                               /* ergonomics class policy */
);

static jint launchJVM(int margc, char** margv) {
   // ★★★ 1.6.6 诊断增强：把 dlopen 每一步都打出来。
   //
   //   背景：服务端启动时日志停在「调用 launchAPIInstaller」之后再无输出，
   //   Java 层 catch 也接不到 —— 说明问题在 native 层。原来这里只有
   //   LOGD/LOGE 走 logcat，而 logcat 在 :server 子进程里可能读不到。
   //   现在同时写 stderr（会被 Java 侧的日志线程收进 qcl-launch.log）。
   NLOGI("[native] launchJVM 开始，argc=%d", margc);
   // Arguments can include credentials or private server options.
   // Keep the argument count and loader diagnostics, never argument values.
   const char* ldpath = getenv("LD_LIBRARY_PATH");
   NLOGI("[native] LD_LIBRARY_PATH = %s", ldpath ? ldpath : "(null)");
   const char* jhome = getenv("JAVA_HOME");
   NLOGI("[native] JAVA_HOME = %s", jhome ? jhome : "(null)");
   const char* home = getenv("HOME");
   NLOGI("[native] HOME = %s", home ? home : "(null)");

   void* libjli = dlopen("libjli.so", RTLD_LAZY | RTLD_GLOBAL);

   if (NULL == libjli) {
       NLOGE("[native] ❌ dlopen(libjli.so) 失败: %s", dlerror());
       NLOGE("[native] 这说明 LD_LIBRARY_PATH 里没有 JRE 的 lib 目录，"
            "或者 libjli.so 没被解压出来");
       return -1;
   }
   NLOGI("[native] ✅ libjli.so 已加载 @ %p", libjli);

   JLI_Launch_func *pJLI_Launch =
          (JLI_Launch_func *)dlsym(libjli, "JLI_Launch");
    // Boardwalk: silence
    // LOGD("JLI_Launch = 0x%x", *(int*)&pJLI_Launch);

   if (NULL == pJLI_Launch) {
       NLOGE("JLI_Launch = NULL");
       dlclose(libjli);
       return -1;
   }

   NLOGI("[native] ✅ 找到 JLI_Launch @ %p", (void*)pJLI_Launch);
   NLOGI("[native] 即将调用 JLI_Launch（这一步会创建 JVM，"
        "失败时通常只返回错误码，不抛 Java 异常）");

   jint rc = pJLI_Launch(margc, margv,
                   0, NULL, // sizeof(const_jargs) / sizeof(char *), const_jargs,
                   0, NULL, // sizeof(const_appclasspath) / sizeof(char *), const_appclasspath,
                   FULL_VERSION,
                   DOT_VERSION,
                   *margv, // (const_progname != NULL) ? const_progname : *margv,
                   *margv, // (const_launcher != NULL) ? const_launcher : *margv,
                   (const_jargs != NULL) ? JNI_TRUE : JNI_FALSE,
                   const_cpwildcard, const_javaw, const_ergo_class);

   NLOGI("[native] JLI_Launch 返回 %d", (int)rc);
   return rc;
/*
   return pJLI_Launch(argc, argv, 
       0, NULL, 0, NULL, FULL_VERSION,
       DOT_VERSION, *margv, *margv, // "java", "openjdk",
       JNI_FALSE, JNI_TRUE, JNI_FALSE, 0);
*/
}

/*
 * Class:     com_oracle_dalvik_VMLauncher
 * Method:    launchJVM
 * Signature: ([Ljava/lang/String;)I
 */
JNIEXPORT jint JNICALL Java_com_oracle_dalvik_VMLauncher_launchJVM(JNIEnv *env, jclass clazz, jobjectArray argsArray) {
    char **argv = convert_to_char_array(env, argsArray);
    if (!argv) {
        LOGE("Cannot launch JVM with missing or invalid arguments");
        return -1;
    }
    int argc = (*env)->GetArrayLength(env, argsArray);
    // Reuse the validated argument copy rather than pinning all JNI strings
    // for the lifetime of the VM. Preserve the server's per-instance log.
    for (int i = 0; i + 1 < argc; ++i) {
        if (strcmp(argv[i], "--gameDir") != 0 || !argv[i + 1][0]) continue;
        char logPath[4096];
        int n = snprintf(logPath, sizeof(logPath), "%s/qcl-launch.log", argv[i + 1]);
        if (n > 0 && (size_t) n < sizeof(logPath)) setenv("QCL_NATIVE_LOG", logPath, 1);
        break;
    }

#ifdef TRY_SIG2JVM
    void *libjvm = dlopen("libjvm.so", RTLD_LAZY | RTLD_GLOBAL);
    if (libjvm) JVM_handle_linux_signal = dlsym(libjvm, "JVM_handle_linux_signal");
    if (JVM_handle_linux_signal) {
        struct sigaction catcher = {0};
        sigemptyset(&catcher.sa_mask);
        catcher.sa_sigaction = android_sigaction;
        catcher.sa_flags = SA_SIGINFO | SA_RESTART;
        const int signals[] = {SIGILL, SIGABRT, SIGBUS, SIGFPE, SIGSEGV, SIGPIPE, SIGXFSZ};
        for (size_t i = 0; i < sizeof(signals) / sizeof(signals[0]); ++i)
            sigaction(signals[i], &catcher, NULL);
    }
#endif

    dalvikJNIEnvPtr_ANDROID = env;
    jint result = launchJVM(argc, argv);
    free_char_array(argv, argc);
    return result;
}
