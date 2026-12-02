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
static struct sigaction old_sa[NSIG];

void (*__old_sa)(int signal, siginfo_t *info, void *reserved);
int (*JVM_handle_linux_signal)(int signo, siginfo_t* siginfo, void* ucontext, int abort_if_unrecognized);

void android_sigaction(int signal, siginfo_t *info, void *reserved) {
  printf("process killed with signal %d code %p addr %p\n", signal,info->si_code,info->si_addr);
  if (JVM_handle_linux_signal == NULL) { // should not happen, but still
      __old_sa = old_sa[signal].sa_sigaction;
      __old_sa(signal,info,reserved);
      exit(1);
  } else {
      // Based on https://github.com/PojavLauncherTeam/openjdk-multiarch-jdk8u/blob/aarch64-shenandoah-jdk8u272-b10/hotspot/src/os/linux/vm/os_linux.cpp#L4688-4693
      int orig_errno = errno;  // Preserve errno value over signal handler.
      JVM_handle_linux_signal(signal, info, reserved, true);
      errno = orig_errno;
  }
}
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
   for (int i = 0; i < margc && i < 12; i++) {
       NLOGI("[native]   argv[%d] = %s", i, margv[i] ? margv[i] : "(null)");
   }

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
    /* ★★★ 1.6.6：**把 args 里的 --gameDir 解析出来，设成 QCL_NATIVE_LOG 的目录基准**。
     *
     * 为什么必须在这里做：native_log() 只在 getenv("QCL_NATIVE_LOG") 有值时才写文件，
     * 而 Java 侧从来没设过这个变量（全工程搜 QCL_NATIVE_LOG 只有本文件）。
     * 结果是：服务端起不来时，native 的每一步诊断只进 logcat，
     * 存进 <serverDir>/qcl-launch.log 的日志仍然断在"调用 launchAPIInstaller"那一行 ——
     * 玩家和我们看到的都只是"无输出"，看不出卡在哪。
     *
     * 这里从 JVM 自己的参数里找 --gameDir（服务端启动时 QCL 一定会传），
     * 拼成 <gameDir>/qcl-launch.log 后 setenv，native_log() 就会往同一个文件追加。
     */
    if (argsArray != NULL) {
        jsize n = (*env)->GetArrayLength(env, argsArray);
        const char* gameDir = NULL;
        for (jsize i = 0; i < n; i++) {
            jstring js = (jstring)(*env)->GetObjectArrayElement(env, argsArray, i);
            if (js == NULL) continue;
            const char* a = (*env)->GetStringUTFChars(env, js, NULL);
            if (a != NULL) {
                if (gameDir == NULL && strcmp(a, "--gameDir") == 0 && i + 1 < n) {
                    jstring jd = (jstring)(*env)->GetObjectArrayElement(env, argsArray, i + 1);
                    if (jd != NULL) {
                        const char* d = (*env)->GetStringUTFChars(env, jd, NULL);
                        if (d != NULL) {
                            gameDir = strdup(d);
                            (*env)->ReleaseStringUTFChars(env, jd, d);
                        }
                        (*env)->DeleteLocalRef(env, jd);
                    }
                }
                (*env)->ReleaseStringUTFChars(env, js, a);
            }
            (*env)->DeleteLocalRef(env, js);
        }
        if (gameDir != NULL) {
            char logPath[4096];
            snprintf(logPath, sizeof(logPath), "%s/qcl-launch.log", gameDir);
            setenv("QCL_NATIVE_LOG", logPath, 1);
            /* 这行会立刻写进文件，用来确认日志链路是通的 */
            NLOGI("[native] QCL_NATIVE_LOG = %s （native 日志已接入该文件）", logPath);
            free((void*)gameDir);
        } else {
            NLOGI("[native] 未在 JVM 参数里找到 --gameDir，native 日志只进 logcat");
        }
    }

#ifdef TRY_SIG2JVM
  void* libjvm = dlopen("libjvm.so", RTLD_LAZY | RTLD_GLOBAL);
  if (NULL == libjvm) {
      LOGE("JVM lib = NULL: %s", dlerror());
      return -1;
  }
  JVM_handle_linux_signal = dlsym(libjvm, "JVM_handle_linux_signal");
#endif

   jint res = 0;
   // int i;
   //Prepare the signal trapper
   struct sigaction catcher;
   memset(&catcher,0,sizeof(sigaction));
   catcher.sa_sigaction = android_sigaction;
   catcher.sa_flags = SA_SIGINFO|SA_RESTART;
   // SA_RESETHAND;
#define CATCHSIG(X) sigaction(X, &catcher, &old_sa[X])
    CATCHSIG(SIGILL);
    CATCHSIG(SIGABRT);
    CATCHSIG(SIGBUS);
    CATCHSIG(SIGFPE);
#ifdef TRY_SIG2JVM
    CATCHSIG(SIGSEGV);
#endif
    CATCHSIG(SIGSTKFLT);
    CATCHSIG(SIGPIPE);
    CATCHSIG(SIGXFSZ);
   //Signal trapper ready

    // Save dalvik JNIEnv pointer for JVM launch thread
    dalvikJNIEnvPtr_ANDROID = env;

    if (argsArray == NULL) {
        LOGE("Args array null, returning");
        //handle error
        return 0;
    }

    int argc = (*env)->GetArrayLength(env, argsArray);
    char **argv = convert_to_char_array(env, argsArray);

    LOGD("Done processing args");

    res = launchJVM(argc, argv);

    LOGD("Going to free args");
    free_char_array(env, argsArray, argv);

    LOGD("Free done");

    return res;
}
