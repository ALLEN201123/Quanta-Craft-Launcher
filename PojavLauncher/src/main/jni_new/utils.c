#include <jni.h>
#include <dlfcn.h>
#include <stdio.h>
#include <stdlib.h>
#include <stdint.h>
#include <string.h>
#include <unistd.h>

#include "log.h"

#include "utils.h"
#include "environ/environ.h"

typedef int (*Main_Function_t)(int, char**);
typedef void (*android_update_LD_LIBRARY_PATH_t)(const char*);

long shared_awt_surface;

// JVM launchers may edit or reorder argv. Keep an independent ownership
// table after argv[argc] and release every JNI string before starting Java.
void free_char_array(char **args, int count) {
    if (!args) return;
    char **owned = args + count + 1;
    for (int i = 0; i < count; ++i) free(owned[i]);
    free(args);
}

char** convert_to_char_array(JNIEnv *env, jobjectArray values) {
    if (!values) return NULL;
    int count = (*env)->GetArrayLength(env, values);
    if (count <= 0 || (size_t) count > (SIZE_MAX / sizeof(char *) - 1) / 2) return NULL;
    char **args = calloc((size_t) count * 2 + 1, sizeof(char *));
    if (!args) return NULL;
    char **owned = args + count + 1;
    for (int i = 0; i < count; ++i) {
        jstring row = (*env)->GetObjectArrayElement(env, values, i);
        if (!row) goto fail;
        const char *text = (*env)->GetStringUTFChars(env, row, NULL);
        if (text) {
            args[i] = owned[i] = strdup(text);
            (*env)->ReleaseStringUTFChars(env, row, text);
        }
        (*env)->DeleteLocalRef(env, row);
        if (!args[i]) goto fail;
    }
    return args;
fail:
    free_char_array(args, count);
    return NULL;
}

jobjectArray convert_from_char_array(JNIEnv *env, char **charArray, int num_rows) {
	jobjectArray resultArr = (*env)->NewObjectArray(env, num_rows, (*env)->FindClass(env, "java/lang/String"), NULL);
	jstring row;
	
	for (int i = 0; i < num_rows; i++) {
		row = (jstring) (*env)->NewStringUTF(env, charArray[i]);
		(*env)->SetObjectArrayElement(env, resultArr, i, row);
    }

	return resultArr;
}

jstring convertStringJVM(JNIEnv* srcEnv, JNIEnv* dstEnv, jstring srcStr) {
    if (srcStr == NULL) {
        return NULL;
    }
    
    const char* srcStrC = (*srcEnv)->GetStringUTFChars(srcEnv, srcStr, 0);
    if (!srcStrC) return NULL;
    jstring dstStr = (*dstEnv)->NewStringUTF(dstEnv, srcStrC);
	(*srcEnv)->ReleaseStringUTFChars(srcEnv, srcStr, srcStrC);
    return dstStr;
}

JNIEXPORT void JNICALL Java_net_kdt_pojavlaunch_utils_JREUtils_setupBridgeSurfaceAWT(JNIEnv *env, jclass clazz, jlong surface) {
	shared_awt_surface = surface;
}

JNIEXPORT jlong JNICALL Java_android_view_Surface_nativeGetBridgeSurfaceAWT(JNIEnv *env, jclass clazz) {
	return (jlong) shared_awt_surface;
}

JNIEXPORT jint JNICALL Java_android_os_OpenJDKNativeRegister_nativeRegisterNatives(JNIEnv *env, jclass clazz, jstring registerSymbol) {
    if (!registerSymbol) return -1;
    const char *register_symbol_c = (*env)->GetStringUTFChars(env, registerSymbol, 0);
    if (!register_symbol_c) return -1;
	void *symbol = dlsym(RTLD_DEFAULT, register_symbol_c);
	if (symbol == NULL) {
        LOGE("Native register symbol unavailable: %s", register_symbol_c);
        (*env)->ReleaseStringUTFChars(env, registerSymbol, register_symbol_c);
		return -1;
	}
	
	int (*registerNativesForClass)(JNIEnv*) = symbol;
	int result = registerNativesForClass(env);
	(*env)->ReleaseStringUTFChars(env, registerSymbol, register_symbol_c);
	
	return (jint) result;
}

JNIEXPORT void JNICALL Java_net_kdt_pojavlaunch_utils_JREUtils_setLdLibraryPath(JNIEnv *env, jclass clazz, jstring ldLibraryPath) {
    if (!ldLibraryPath) return;
    void *lib = dlopen("libdl.so", RTLD_LAZY);
    if (!lib) {
        LOGE("setLdLibraryPath: libdl unavailable; retaining current search path");
        return;
    }
    android_update_LD_LIBRARY_PATH_t update =
            (android_update_LD_LIBRARY_PATH_t) dlsym(lib, "android_update_LD_LIBRARY_PATH");
    if (!update) update = (android_update_LD_LIBRARY_PATH_t) dlsym(lib, "__loader_android_update_LD_LIBRARY_PATH");
    if (update) {
        const char *path = (*env)->GetStringUTFChars(env, ldLibraryPath, NULL);
        if (path) {
            update(path);
            (*env)->ReleaseStringUTFChars(env, ldLibraryPath, path);
        }
    } else {
        LOGE("setLdLibraryPath: no loader update entry point; retaining current search path");
    }
    dlclose(lib);
}

JNIEXPORT jboolean JNICALL Java_net_kdt_pojavlaunch_utils_JREUtils_dlopen(JNIEnv *env, jclass clazz, jstring name) {
    if (!name) return JNI_FALSE;
    const char *nameUtf = (*env)->GetStringUTFChars(env, name, 0);
    if (!nameUtf) return JNI_FALSE;
	void* handle = dlopen(nameUtf, RTLD_GLOBAL | RTLD_LAZY);
	if (!handle) {
		LOGE("dlopen %s failed: %s", nameUtf, dlerror());
	} else {
		LOGD("dlopen %s success", nameUtf);
	}
	(*env)->ReleaseStringUTFChars(env, name, nameUtf);
	return handle != NULL;
}

JNIEXPORT jint JNICALL Java_net_kdt_pojavlaunch_utils_JREUtils_chdir(JNIEnv *env, jclass clazz, jstring nameStr) {
    if (!nameStr) return -1;
    const char *name = (*env)->GetStringUTFChars(env, nameStr, NULL);
    if (!name) return -1;
	int retval = chdir(name);
	(*env)->ReleaseStringUTFChars(env, nameStr, name);
	return retval;
}

JNIEXPORT jint JNICALL Java_net_kdt_pojavlaunch_utils_JREUtils_executeBinary(JNIEnv *env, jclass clazz, jobjectArray cmdArgs) {
    char **args = convert_to_char_array(env, cmdArgs);
    if (!args) return -1;
    int count = (*env)->GetArrayLength(env, cmdArgs);
    void *lib = dlopen(args[0], RTLD_LAZY);
    Main_Function_t run = lib ? (Main_Function_t) dlsym(lib, "main") : NULL;
    if (!run) {
        jclass error = (*env)->FindClass(env, "java/lang/UnsatisfiedLinkError");
        if (error) (*env)->ThrowNew(env, error, lib ? "No main entry point" : "Cannot load binary");
        if (lib) dlclose(lib);
        free_char_array(args, count);
        return -1;
    }
    int result = run(count, args);
    free_char_array(args, count);
    // Keep the library resident: it may have registered callbacks.
    return result;
}

// METHOD 2
/*
JNIEXPORT jint JNICALL Java_net_kdt_pojavlaunch_utils_JREUtils_executeForkedBinary(JNIEnv *env, jclass clazz, jobjectArray cmdArgs) {
	int x, status;
	x = fork();
	if (x > 0) {
		wait(&status);
	} else {
		execvpe();
	}
	return status;
}
*/
JNIEnv* get_attached_env(JavaVM* jvm) {
    if (!jvm) return NULL;
    JNIEnv *jvm_env = NULL;
    jint env_result = (*jvm)->GetEnv(jvm, (void**)&jvm_env, JNI_VERSION_1_4);
    if(env_result == JNI_EDETACHED) {
        env_result = (*jvm)->AttachCurrentThread(jvm, &jvm_env, NULL);
    }
    if(env_result != JNI_OK) {
        printf("get_attached_env failed: %i\n", env_result);
        return NULL;
    }
    return jvm_env;
}
// ★ 1.1.3 热修：把 dalvik 侧 CallbackBridge.notifyLauncher 的解析做成「按需自愈」。
// 原实现只在 JNI_OnLoad 里解析一次；若那时 bridgeClazz / method_notifyLauncher 解析失败
// （时机过早、FindClass 未就绪等），就会永久为 NULL → SDL 集成被静默跳过 →
// 游戏侧 SDL 拿不到 JNI（日志：Request to get environment variables before JNI is ready）
// → 在 SDL_Init 里跳到 NULL（SIGSEGV rip=0）。这里每次调用都可补解析。
// 注意：必须传「当前线程 attach 后」的 env（dvm_env），不能用缓存的 dalvikJNIEnvPtr_ANDROID。
bool ensureNotifyLauncher(JNIEnv *env) {
    if (!env || !pojav_environ) return false;
    if (!pojav_environ->bridgeClazz) {
        jclass local = (*env)->FindClass(env, "org/lwjgl/glfw/CallbackBridge");
        if (local) {
            pojav_environ->bridgeClazz = (*env)->NewGlobalRef(env, local);
            (*env)->DeleteLocalRef(env, local);
        }
        if (!pojav_environ->bridgeClazz) goto fail;
    }
    jclass bridge = pojav_environ->bridgeClazz;
    if (!pojav_environ->method_notifyLauncher) {
        pojav_environ->method_notifyLauncher = (*env)->GetStaticMethodID(env, bridge, "notifyLauncher", "(I[I)Z");
        if (!pojav_environ->method_notifyLauncher) goto fail;
    }
    // Resolve only on demand on ART. A missing optional grab listener must
    // not leave a pending exception or disable the normal SDL callback.
    if (!pojav_environ->method_onGrabStateChanged) {
        pojav_environ->method_onGrabStateChanged = (*env)->GetStaticMethodID(env, bridge, "onGrabStateChanged", "(Z)V");
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
    }
    return true;
fail:
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionDescribe(env);
        (*env)->ExceptionClear(env);
    }
    return false;
}

bool notifyLauncher(JNIEnv *env, int type, int actions[], int len) {
    if (len < 0 || (len && !actions) || !ensureNotifyLauncher(env)) return false;
    jintArray array = (*env)->NewIntArray(env, len);
    jboolean result = JNI_FALSE;
    if (array) {
        if (len) (*env)->SetIntArrayRegion(env, array, 0, len, actions);
        if (!(*env)->ExceptionCheck(env)) {
            result = (*env)->CallStaticBooleanMethod(env, pojav_environ->bridgeClazz,
                    pojav_environ->method_notifyLauncher, type, array);
        }
        (*env)->DeleteLocalRef(env, array);
    }
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionDescribe(env);
        (*env)->ExceptionClear(env);
        return false;
    }
    return result;
}

jintArray convertIntArrayJVM(JNIEnv* srcEnv, JNIEnv* dstEnv, jintArray srcIntArray) {
    if (srcIntArray == NULL) {
        return NULL;
    }
    jsize len = (*srcEnv)->GetArrayLength(srcEnv, srcIntArray);
    if (len == 0) return (*dstEnv)->NewIntArray(dstEnv, 0);
    jint* srcPtr = (*srcEnv)->GetIntArrayElements(srcEnv, srcIntArray, NULL);
    if (!srcPtr) return NULL;
    jintArray dstIntArray = (*dstEnv)->NewIntArray(dstEnv, len);
    if (dstIntArray) (*dstEnv)->SetIntArrayRegion(dstEnv, dstIntArray, 0, len, srcPtr);
    (*srcEnv)->ReleaseIntArrayElements(srcEnv, srcIntArray, srcPtr, JNI_ABORT);
    return dstIntArray;
}
