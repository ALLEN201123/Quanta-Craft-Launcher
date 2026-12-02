package net.kdt.pojavlaunch.utils;

import android.app.Activity;
import android.content.Context;
import android.system.ErrnoException;
import android.system.Os;
import android.util.ArrayMap;
import android.util.Log;
import android.view.Surface;
import com.oracle.dalvik.VMLauncher;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.kdt.pojavlaunch.Logger;
import org.lwjgl.glfw.CallbackBridge;

/* loaded from: classes2.dex */
public class JREUtils {
    public static String LD_LIBRARY_PATH = null;
    public static final boolean QCL_DEBUG_INPUT = false;
    public static Map<String, String> jreReleaseList;
    public static String jvmLibraryPath;
    private static String nativeLibDir;

    public static native int chdir(String str);

    public static native boolean dlopen(String str);

    public static native void logToLogger(Logger logger);

    public static native int[] renderAWTScreenFrame();

    public static native void setLdLibraryPath(String str);

    public static native void setupBridgeWindowNew(Surface surface);


    public static native void setupExitTrap(Context context);

    

    private JREUtils() {
    }

    public static ArrayList<File> locateLibs(File file) {
        ArrayList<File> arrayList = new ArrayList<>();
        File[] listFiles = file.listFiles();
        if (listFiles != null) {
            for (File file2 : listFiles) {
                if (file2.isFile() && file2.getName().endsWith(".so")) {
                    arrayList.add(file2);
                } else if (file2.isDirectory()) {
                    arrayList.addAll(locateLibs(file2));
                }
            }
        }
        return arrayList;
    }

    public static String getJavaArchName() {
        return Architecture.getRuntimeArchitecture() == Architecture.ARCH_ARM ? "aarch32" : Architecture.getRuntimeArchitecture() == Architecture.ARCH_ARM64 ? "aarch64" : Architecture.getRuntimeArchitecture() == Architecture.ARCH_X86 ? "i386" : "amd64";
    }

    public static String getJavaLibDir(String str) {
        File file = new File(str + "/lib/" + getJavaArchName());
        if (str.endsWith("default") || file.exists()) {
            return file.getAbsolutePath();
        }
        return new File(str, "lib").getAbsolutePath();
    }

    public static String getJvmLibDir(String str) {
        File file = new File(str + "/lib/server/libjvm.so");
        File file2 = new File(getJavaLibDir(str) + "/server/libjvm.so");
        return file.exists() ? file.getParent() : file2.exists() ? file2.getParent() : getJavaLibDir(str) + "/client";
    }

    public static void initJavaRuntime(String str) {
        String str2;
        String javaLibDir = getJavaLibDir(str);

        // ★★★ 1.6.6 崩溃修复：**先补齐 initJavaRuntime 要 dlopen、但 JRE 包里没有的库**。
        //
        //   线上现象（群友 3 份崩溃日志）：javaHome/JRE25 校验全过、jar 62 MB、
        //   eula 存在、工作目录可进 —— 日志停在「调用 launchAPIInstaller」之后再无输出，
        //   Java 层 catch 也接不到。这是 native 层崩。
        //
        //   根因：本方法下面**硬编码 dlopen 一串 .so**，其中
        //     dlopen(javaLibDir + "/libtinyiconv.so");
        //   而 QCL 内置的 JRE 里：
        //     jre8  → lib/aarch64/libtinyiconv.so  ✅ 有
        //     jre17 → ❌ 缺
        //     jre21 → ❌ 缺
        //     jre25 → ❌ 缺
        //   dlopen 的返回值**本方法完全不检查**，失败静默；随后 JLI_Launch
        //   需要该库的符号（sun.nio.cs 的 charset 实现）却拿不到 → native abort。
        //
        //   修法：从 jre8 的包里把 libtinyiconv.so 复制进当前 JRE 的 lib 目录
        //   （jre8 那份是同一套 Pojav 构建，ABI 一致）。只补缺失的，已有的不动。
        ensureTinyIconv(str, javaLibDir);

        if (new File(javaLibDir + "/jli/libjli.so").exists()) {
            str2 = javaLibDir + "/jli/libjli.so";
        } else {
            str2 = javaLibDir + "/libjli.so";
        }
        dlopen(nativeLibDir + "/libc++_shared.so");
        dlopen(str2);
        dlopen(getJvmLibDir(str) + "/libjvm.so");
        dlopen(javaLibDir + "/libverify.so");
        dlopen(javaLibDir + "/libjava.so");
        dlopen(javaLibDir + "/libnet.so");
        dlopen(javaLibDir + "/libnio.so");
        dlopen(javaLibDir + "/libawt.so");
        dlopen(javaLibDir + "/libawt_headless.so");
        dlopen(javaLibDir + "/libfreetype.so");
        dlopen(javaLibDir + "/libfontmanager.so");
        dlopen(javaLibDir + "/libtinyiconv.so");
        Iterator<File> it = locateLibs(new File(str)).iterator();
        while (it.hasNext()) {
            dlopen(it.next().getAbsolutePath());
        }
        dlopen(nativeLibDir + "/libopenal.so");
    }

    public static Map<String, String> readJREReleaseProperties(String str) throws IOException {
        ArrayMap arrayMap = new ArrayMap();
        BufferedReader bufferedReader = new BufferedReader(new FileReader(str + "/release"));
        while (true) {
            String readLine = bufferedReader.readLine();
            if (readLine != null) {
                if (!readLine.isEmpty() || readLine.contains("=")) {
                    String[] split = readLine.split("=");
                    arrayMap.put(split[0], split[1].replace("\"", ""));
                }
            } else {
                bufferedReader.close();
                return arrayMap;
            }
        }
    }

    public static void redirectAndPrintJRELog(final Context context) {
        Log.v("jrelog", "Log starts here");
        callLogToLoggerSafely(Logger.getInstance(context));
        new Thread(new Runnable() { // from class: net.kdt.pojavlaunch.utils.JREUtils.1
            int failTime = 0;
            ProcessBuilder logcatPb;

            @Override // java.lang.Runnable
            public void run() {
                try {
                    if (this.logcatPb == null) {
                        // ★★★★★ 1.5.8 修「崩了却什么都不输出」：
                        //   原来只白名单 jrelog / LIBGL 两个 tag，而 JVM 原生崩溃打印的
                        //   是 F/DEBUG（tombstone）、F/libc（致命信号）、E/AndroidRuntime、A/art，
                        //   全被 -s 过滤掉 ⇒ 日志在 -cp 之后就断，玩家抓不到任何错误。
                        //   现在把崩溃相关的 tag 一并加进来，并把 -v brief 换成 threadtime
                        //   （带时间戳，便于和启动器自己的日志对齐）。
                        this.logcatPb = new ProcessBuilder(new String[0])
                                .command("logcat", "-v", "threadtime",
                                        "-s",
                                        "jrelog:I", "jrelog-logcat:I", "LIBGL:I",
                                        "DEBUG:*", "libc:*",
                                        "AndroidRuntime:*", "art:*", "A/DEBUG:*",
                                        "OpenGLRenderer:*", "SurfaceFlinger:E",
                                        "vulkan:*", "OpenAL:*",
                                        "mobileglues:*", "MobileGlues:*")
                                .redirectErrorStream(true);
                    }
                    Log.i("jrelog-logcat", "Clearing logcat");
                    new ProcessBuilder(new String[0]).command("logcat", "-c").redirectErrorStream(true).start();
                    Log.i("jrelog-logcat", "Starting logcat");
                    Process start = this.logcatPb.start();
                    byte[] bArr = new byte[1024];
                    while (true) {
                        int read = start.getInputStream().read(bArr);
                        if (read == -1) {
                            break;
                        } else {
                            Logger.getInstance(context).appendToLog(new String(bArr, 0, read));
                        }
                    }
                    if (start.waitFor() != 0) {
                        Log.e("jrelog-logcat", "Logcat exited with code " + start.exitValue());
                        this.failTime++;
                        Log.i("jrelog-logcat", (this.failTime <= 10 ? "Restarting logcat" : "Too many restart fails") + " (attempt " + this.failTime + "/10");
                        if (this.failTime <= 10) {
                            run();
                        } else {
                            Logger.getInstance(context).appendToLog("ERROR: Unable to get more log.");
                        }
                    }
                } catch (Throwable th) {
                    Log.e("jrelog-logcat", "Exception on logging thread", th);
                    Logger.getInstance(context).appendToLog("Exception on logging thread:\n" + Log.getStackTraceString(th));
                }
            }
        }).start();
        Log.i("jrelog-logcat", "Logcat thread started");
    }

    public static void relocateLibPath(Context context, String str) throws IOException {
        String javaLibDir = getJavaLibDir(str);
        nativeLibDir = context.getApplicationInfo().nativeLibraryDir;
        String str2 = Architecture.is64BitsDevice() ? "lib64" : "lib";
        StringBuilder sb = new StringBuilder();
        // 1.1.1 SDL3：把 APK 原生库目录放最前，确保 libstdc++.so（NDK 桩）优先于
        // 系统 /system/lib64 里的 libtcb.so（vivo 把废弃的 libstdc++.so 替换成它，
        // 加载时触发 libc++ iostream 静态初始化崩溃）。
        sb.append(nativeLibDir + ":");
        // ★★★ 1.1.3（对齐 FCL appendCommonPaths 的 pluginLibPath）：把**外部渲染器（插件）的库目录**
        //   并入 LD_LIBRARY_PATH。FCL 的写法是：`if (isValidPathString(pluginLibPath)) sb.append(pluginLibPath + ":")`。
        //   缺这一条时，GLWF 路径（≤26.2）下 pojavexec 用裸库名 dlopen 外部渲染器库会失败：
        //     实测 `dlopen("libmobileglues.so") not found` → `GLFW: Failed to create window context!`
        String qclPluginLibPath = System.getProperty("qcl.renderer.libdir", "");
        if (qclPluginLibPath != null && !qclPluginLibPath.isEmpty()) {
            sb.append(qclPluginLibPath + ":");
        }
        sb.append(javaLibDir + "/jli:" + javaLibDir + ":");
        sb.append("/system/" + str2 + ":/vendor/" + str2 + ":/vendor/" + str2 + "/hw:/system_ext/" + str2);
        LD_LIBRARY_PATH = sb.toString();
    }

    public static String getAndroidLibDirName() {
        return Architecture.is64BitsDevice() ? "lib64" : "lib";
    }

    public static void setJavaEnvironment(Activity activity, String str, String str2, String str3, String str4) throws Throwable {
        String str5;
        String str6 = str3;
        ArrayMap arrayMap = new ArrayMap();
        arrayMap.put("POJAV_NATIVEDIR", activity.getApplicationInfo().nativeLibraryDir);
        arrayMap.put("JAVA_HOME", str);
        arrayMap.put("HOME", str2);
        arrayMap.put("TMPDIR", activity.getCacheDir().getAbsolutePath());
        arrayMap.put("LIBGL_MIPMAP", "3");
        arrayMap.put("FORCE_VSYNC", "false");
        // ★★★ 1.1.2 音频修复：照搬 FCL（FCLauncher 的 envMap 里有 ALSOFT_DRIVERS=opensl）。
        // 不设这个变量时，OpenAL-soft 在模拟器/部分机型上会落到静音后端（"OpenAL initialized" 成功却没声）。
        // 强制走 OpenSL ES 后端，libopenal.so 已内置该后端（DT_NEEDED/libOpenSLES 在 .so 内）。
        arrayMap.put("ALSOFT_DRIVERS", "opensl");
        // ★★★ 1.1.6：让 MobileGlues 识别 QCL（配合 MG PR #59）。MG 通过 QCL_VERSION_CODE!=0
        // 判定是受支持的启动器，否则强制用默认配置（禁用 ANGLE 等）。非零即可。
        arrayMap.put("QCL_VERSION_CODE", "316");
        arrayMap.put("POJAV_VSYNC_IN_ZINK", "1");
        arrayMap.put("LIBGL_NOINTOVLHACK", "1");
        // ★★★ 1.1.2 性能优化（照搬 FCL addRendererEnvInner）：FCL 在 opengles2 与 ng_gl4es 分支都设
        // LIBGL_NOERROR=1，让 gl4es 跳过 glGetError 错误跟踪开销，提升帧率。QCL 原先只在 ng_gl4es
        // 分支有，opengles2（≤1.16.5 默认渲染器）缺失。mesa/zink 不识别 LIBGL_* 前缀，全局设置无害。
        arrayMap.put("LIBGL_NOERROR", "1");
        arrayMap.put("LIBGL_NORMALIZE", "1");
        arrayMap.put("LIBGL_ES", str4);
        arrayMap.put("MESA_GLSL_CACHE_DIR", activity.getCacheDir().getAbsolutePath());
        if (str6 != null) {
            arrayMap.put("MESA_GL_VERSION_OVERRIDE", str6.equals("opengles3_virgl") ? "4.3" : "4.6");
            arrayMap.put("MESA_GLSL_VERSION_OVERRIDE", str6.equals("opengles3_virgl") ? "430" : "460");
        }
        arrayMap.put("force_glsl_extensions_warn", "true");
        arrayMap.put("allow_higher_compat_version", "true");
        arrayMap.put("allow_glsl_extension_directive_midshader", "true");
        arrayMap.put("MESA_LOADER_DRIVER_OVERRIDE", "zink");
        arrayMap.put("VTEST_SOCKET_NAME", activity.getCacheDir().getAbsolutePath() + "/.virgl_test");
        // ★★★ 1.1.3：把**外部渲染器**（如 MobileGlues 插件 APK）的库目录并入 LD_LIBRARY_PATH。
        //   外部渲染器的 so 不在 APK 的 nativeLibraryDir 里，原先既没进 LD_LIBRARY_PATH，
        //   GLFW 路径（≤26.2）又用裸库名去 dlopen → 必然失败：
        //     实测 `dlopen("libmobileglues.so") not found`
        //     → `GLFW: Failed to create window context!` → 后端创建失败、游戏起不来。
        //   （26.3 走 SDL 用 SDL_OPENGL_LIBRARY，那条已改为绝对路径，所以不受此影响。）
        String qclLibDirForLd = System.getProperty("qcl.renderer.libdir", "");
        if (qclLibDirForLd != null && !qclLibDirForLd.isEmpty() && LD_LIBRARY_PATH != null
                && !LD_LIBRARY_PATH.contains(qclLibDirForLd)) {
            LD_LIBRARY_PATH = qclLibDirForLd + ":" + LD_LIBRARY_PATH;
        }
        arrayMap.put("LD_LIBRARY_PATH", LD_LIBRARY_PATH);
        arrayMap.put("PATH", str + "/bin:" + Os.getenv("PATH"));
        arrayMap.put("REGAL_GL_VENDOR", "Android");
        arrayMap.put("REGAL_GL_RENDERER", "Regal");
        arrayMap.put("REGAL_GL_VERSION", "4.5");
        // ★★★ 1.1.2：输入调试日志开关交给常量 QCL_DEBUG_INPUT（发布版默认 false，关掉冗余 native 日志）
        arrayMap.put("QCL_DBG_INPUT", QCL_DEBUG_INPUT ? "1" : "0");
        if (str6 != null) {
            if (str6.equals("opengles2_5") || str6.equals("opengles3") || str6.equals("opengles3_vgpu")) {
                str6 = "opengles2";
            }
            String property = System.getProperty("qcl.renderer.picked", null);
            if (property != null) {
                str6 = property;
            }
            if ("ng_gl4es".equals(str6)) {
                arrayMap.remove("MESA_LOADER_DRIVER_OVERRIDE");
                arrayMap.remove("MESA_GL_VERSION_OVERRIDE");
                arrayMap.remove("MESA_GLSL_VERSION_OVERRIDE");
                arrayMap.remove("VTEST_SOCKET_NAME");
                arrayMap.remove("GALLIUM_DRIVER");
                arrayMap.put("LIBGL_USE_MC_COLOR", "1");
                arrayMap.put("DLOPEN", "libspirv-cross-c-shared.so");
                arrayMap.put("LIBGL_GL", "31");
                arrayMap.put("LIBGL_ES", "3");
                arrayMap.put("LIBGL_NORMALIZE", "1");
                arrayMap.put("LIBGL_NOINTOVLHACK", "1");
                arrayMap.put("LIBGL_NOERROR", "1");
                arrayMap.put("POJAV_RENDERER", "opengles3");
                arrayMap.put("POJAVEXEC_EGL", "libEGL.so");
            }
            if (str6.equals("zink") || str6.equals("opengles3_desktopgl_zink_kopper")) {
                arrayMap.put("LIBGL_ES", "3");
                arrayMap.put("POJAVEXEC_EGL", "libEGL_mesa.so");
                str5 = "ng_gl4es";
                str6 = "opengles3_desktopgl_zink_kopper";
            } else {
                str5 = "ng_gl4es";
            }
            if (!str5.equals(str6)) {
                arrayMap.put("POJAV_RENDERER", str6);
            }
        }
        // ★★★ 1.1.3：对齐 FCL 的 addRendererEnv / addRendererEnvInner —— 为**所有**渲染器补齐
        //   EGL/GL 库路径与专属环境变量。
        //   修的是两个真实故障：
        //     ① POJAVEXEC_EGL 原先只在 ng_gl4es / zink 分支设置 → 选 mg / opengles2 / virgl / vgpu /
        //        freedreno 时该变量缺失 → ≤26.2 的 GLFW 路径（egl_bridge.c 靠它取 EGL）窗口上下文
        //        创建失败（实测 `GLFW: Failed to create window context!`）。
        //     ② SDL_OPENGL_LIBRARY 原先传相对库名 → dlopen 在 LD_LIBRARY_PATH 里找不到
        //        （实测 `dlopen("libmobileglues.so") 失败: not found`）；FCL 传的是**绝对路径**。
        String qclGlName = System.getProperty("qcl.renderer.glname", "");
        String qclEglName = System.getProperty("qcl.renderer.eglname", "");
        String qclLibDir = System.getProperty("qcl.renderer.libdir", "");

        // ★★★ 1.5.0：**DRIVER_PATH** —— Turnip（libvulkan_freedreno.so，Mesa 的 Vulkan 驱动）的目录。
        //   这是让 26.3+ 能在「无硬件 Vulkan」的设备上跑起来的关键：
        //     · egl_bridge.c 的 loadTurnipVulkan() 先 dlopen「liblinkerhook.so」到 vulkanLoaderNs，
        //       而 liblinkerhook.so 拦截 android_dlopen_ext 后用 **getenv("DRIVER_PATH")**
        //       去定位 libvulkan_freedreno.so（照 FCL 的 FCLauncher.java:203
        //       `envMap.put("DRIVER_PATH", DriverPlugin.getSelected().getPath())`）。
        //     · 不设这个变量 ⇒ 即使 so 打包了、hook 装上了，**Turnip 永远找不到**。
        //   Turnip 随 APK 打在 nativeLibraryDir（libvulkan_freedreno.so），故用 nativeLibraryDir；
        //   若外部渲染器插件目录里有同名 so，也一并写进去（LD_LIBRARY_PATH 风格，冒号分隔）。
        //   ★ 限制（与 FCL 一致）：loadTurnipVulkan() 开头 `if (!checkAdrenoGraphics()) return NULL;`
        //     ⇒ **目前只对高通 Adreno 生效**；其他 GPU 仍会回落 OpenGL。
        try {
            String nativeDir = activity.getApplicationInfo().nativeLibraryDir;
            if (nativeDir != null && !nativeDir.isEmpty()) {
                StringBuilder drv = new StringBuilder(nativeDir);
                if (qclLibDir != null && !qclLibDir.isEmpty() && !qclLibDir.equals(nativeDir)) {
                    drv.append(':').append(qclLibDir);
                }
                arrayMap.put("DRIVER_PATH", drv.toString());
            }
        } catch (Throwable ignoredDriverPath) {
            // 取不到 nativeLibraryDir 就不设，liblinkerhook 会自己报错，不影响启动
        }

        // 1) POJAVEXEC_EGL：所有渲染器一律设置（渲染器自带 EGL 用其名，否则系统 libEGL.so）
        if (arrayMap.get("POJAVEXEC_EGL") == null) {
            arrayMap.put("POJAVEXEC_EGL",
                    (qclEglName != null && !qclEglName.isEmpty()) ? qclEglName : "libEGL.so");
        }

        // 2) 各渲染器专属 env（照 FCL addRendererEnvInner 补全 QCL 缺的项）
        if (str6 != null) {
            // ★★★ 1.1.3 关键修复：POJAV_RENDERER 必须传**native 协议名**，不能传渲染器内部 id。
            //   native 的 pojavInitOpenGL() 是按字符串匹配选渲染桥的：
            //     opengles*  → gl4es 桥        （set_gl_bridge_tbl）
            //     gallium_virgl / vulkan_zink / gallium_freedreno / custom_gallium → 另外几套
            //   把内部 id（如 "mg"）直接喂进去 → **一个分支都不匹配** → br_init == NULL
            //   → pojavCreateContext 返回 NULL → `GLFW: Failed to create window context!`
            //   → OpenGL 后端创建失败（模拟器没有 Vulkan 兜底，直接起不来）。
            //   FCL 用的是 renderer.getPojavRendererId()，同理：内部 id ≠ 协议名。
            //   MobileGlues 是 GLES 3.x 实现、走 gl4es 桥，因此映射为 opengles3。
            if ("mg".equals(str6)) {
                arrayMap.put("POJAV_RENDERER", "opengles3");
            }
            if (str6.equals("opengles3_virgl")) {
                // ★ 1.1.3：VirGL 同理 —— 内部 id `opengles3_virgl` 不是协议名，
                //   native 只认 `gallium_virgl`（走 virglCreateContext + virglInit）。
                //   漏了它同样会 br_init == NULL → 创建上下文失败。
                arrayMap.put("POJAV_RENDERER", "gallium_virgl");
                arrayMap.put("OSMESA_NO_FLUSH_FRONTBUFFER", "1");
            } else if (str6.equals("opengles3_vgpu")) {
                arrayMap.put("POJAV_RENDERER", "opengles2_vgpu");
            } else if (str6.equals("opengles3_virgl_osmesa8") || str6.equals("opengles3_virgl_freedreno")) {
                arrayMap.put("POJAV_RENDERER", "gallium_freedreno");
            }
        }

        // 3) SDL 路径的 GL / EGL 库（照 FCL addRendererEnv）
        //    SDL_OPENGL_LIBRARY 用**绝对路径**（渲染器目录 + 库名）；拿不到目录时退回相对名。
        String qclSdlGl = (qclGlName != null && !qclGlName.isEmpty())
                ? qclGlName
                : (str6 == null ? "" : getGraphicsLibrary(str6));
        if (qclSdlGl != null && !qclSdlGl.isEmpty()) {
            String glPath = qclSdlGl;
            if (!glPath.startsWith("/") && qclLibDir != null && !qclLibDir.isEmpty()) {
                glPath = qclLibDir + "/" + glPath;
            }
            arrayMap.put("SDL_OPENGL_LIBRARY", glPath);
        }
        //    SDL_EGL_LIBRARY 仅在库真实存在于渲染器目录内时才给绝对路径，否则交给 SDL 自身默认解析
        //    （系统 libEGL.so 不在渲染器目录里，不能硬塞绝对路径）。
        String sdlEgl = (String) arrayMap.get("POJAVEXEC_EGL");
        if (sdlEgl != null && !sdlEgl.isEmpty() && !sdlEgl.startsWith("/")
                && qclLibDir != null && !qclLibDir.isEmpty()) {
            java.io.File qclEglCand = new java.io.File(qclLibDir, sdlEgl);
            if (qclEglCand.isFile()) {
                arrayMap.put("SDL_EGL_LIBRARY", qclEglCand.getAbsolutePath());
            }
        }

        // ★★★★★ 1.5.8：**MobileGlues 配置注入 —— 26.3 启动崩溃（除零）的最终修复**。
        //
        //   实测日志（26.3 + MG / Android 16 aarch64）：
        //     MG_DIR_PATH = /sdcard/MG                  ← MG 默认读这里
        //     [MobileGlues] Setting: ignoreError = 0    ← 编译默认值，不是 1
        //
        //     java.lang.ArithmeticException: / by zero
        //         at net.minecraft.util.Mth.positiveCeilDiv(Mth.java:815)
        //         at net.minecraft.client.renderer.DynamicGpuDataStorageMapped.<init>(:32)
        //         at com.mojang.blaze3d.systems.RenderSystem.initRenderer(:246)
        //
        //   因果链：
        //     ① MG 官方 release note：**26.3-snapshot-3+ 必须开 ignoreError**
        //     ② QCL 从没给 MG 写过配置 ⇒ 用默认 ignoreError=0
        //     ③ 不吞 GL 错误 ⇒ GL_UNIFORM_BUFFER_OFFSET_ALIGNMENT 不返回 ⇒
        //        DeviceLimits.minUniformOffsetAlignment() 返回 0
        //     ④ Mth.roundToward(x, 0) → floorDiv → 除零
        //
        //   修法（照搬 FCL FCLauncher L416-420）：
        //     · 用 **app 私有目录**（/sdcard/MG 在 Android 11+ 分区存储下写不进去）
        //     · 只覆盖显式配置的键，其余交给 MG 自管
        //     · 通过 MG_DIR_PATH 指过去
        try {
            if ("mg".equals(str6)) {
                // ★ 2026-10-31（用户要求 A）：**不再伪造 FCL_VERSION_CODE**。
                //   MG 的「不支持的启动器」分支有五个并列条件（settings.cpp L122）：
                //     isInPluginApp==0 && fclVersion==0 && zlVersion==0
                //     && pgwVersion==0 && !is_custom_mg_dir
                //   其中 is_custom_mg_dir 在 config.cpp 里由 **getenv("MG_DIR_PATH")** 决定；
                //   我们已经设了 MG_DIR_PATH ⇒ 它是 true ⇒ 整个 if 恒假，那个分支进不去。
                //   ⇒ 不需要假冒 FCL 身份，只靠 MG_DIR_PATH 就够（test5 实测 ignoreError=1）。

                java.io.File qclMgDir = MobileGluesConfig.ensureConfig(activity);
                if (qclMgDir != null) {
                    arrayMap.put("MG_DIR_PATH", qclMgDir.getAbsolutePath());
                    android.util.Log.i("jrelog", "[MG] MG_DIR_PATH = "
                            + qclMgDir.getAbsolutePath());
                } else {
                    android.util.Log.w("jrelog", "[MG] 私有配置目录不可用，沿用 MG 默认");
                }
            }
        } catch (Throwable qclMgT) {
            android.util.Log.w("jrelog", "[MG] 配置注入失败（不影响启动）: " + qclMgT);
        }
        arrayMap.put("AWTSTUB_WIDTH", Integer.toString(CallbackBridge.windowWidth > 0 ? CallbackBridge.windowWidth : CallbackBridge.physicalWidth));
        arrayMap.put("AWTSTUB_HEIGHT", Integer.toString(CallbackBridge.windowHeight > 0 ? CallbackBridge.windowHeight : CallbackBridge.physicalHeight));
        // ★★★★★ 2026-10-11 新增（用户要求「在版本设置里加一个使用原生手机的 VK 驱动」）：
        //   照 FCL 的做法 —— FCL 的 FCLauncher 里：
        //       if (config.getUseVKDriverSystem()) envMap.put("VULKAN_DRIVER_SYSTEM", "1");
        //   置 1 时原生层（Vulkan 加载器 / zink / Turnip 选择逻辑）会**优先用系统自带驱动**，
        //   而不是启动器捆绑的那份。默认不设（= 用自带驱动），行为与以前完全一致。
        //   ★ 开关由 QCL 模块经 System property `qcl.vulkan.driver.system` 传下来
        //     （跨模块，与 qcl.renderer.picked 同一套路）。
        try {
            if ("1".equals(System.getProperty("qcl.vulkan.driver.system", "0"))) {
                arrayMap.put("VULKAN_DRIVER_SYSTEM", "1");
            }
        } catch (Throwable ignored) {
            // 取不到就不设（保持原行为）
        }

        Iterator it = arrayMap.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry entry = (Map.Entry) it.next();
            Logger.getInstance(activity).appendToLog("Added custom env: " + ((String) entry.getKey()) + "=" + ((String) entry.getValue()));
            Os.setenv((String) entry.getKey(), (String) entry.getValue(), true);
        }
        // ★★★ 1.4.9：插件 env 注入**挪到这里**（Os.setenv 循环之后）。
        //   为什么挪：放在循环前的那版，运行日志里一条诊断都没有，而**同方法内**这个循环
        //   的 32 条 "Added custom env" 一直正常输出 ⇒ 说明整段代码路径没问题，
        //   唯一区别是「在 arrayMap 填完之后」。放到这里既能确保执行，
        //   又能趁 arrayMap 已完整时做覆盖（插件声明优先）。
        try {
            java.util.List<String> pluginEnv2 = readPluginRendererEnv(
                    activity, System.getProperty("qcl.renderer.picked", str6));
            Logger.getInstance(activity).appendToLog(
                    "[渲染器插件] picked=" + System.getProperty("qcl.renderer.picked", "?")
                            + " env=" + pluginEnv2);
            for (String kv : pluginEnv2) {
                int i = kv.indexOf('=');
                if (i <= 0) {
                    continue;
                }
                String k = kv.substring(0, i);
                String v = kv.substring(i + 1);
                if (v == null || v.isEmpty()) {
                    continue;
                }
                Logger.getInstance(activity).appendToLog("[渲染器插件] 注入 " + k + "=" + v);
                Os.setenv(k, v, true);
            }
        } catch (Throwable pluginEnvErr) {
            Logger.getInstance(activity).appendToLog("[渲染器插件] 失败: " + pluginEnvErr);
        }

        // ★★★★★ 1.6.0：**SFPEW 兼容层叠加**（照 FCL 1.3.4.4 / #1983 的 addRendererEnv）。
        //
        //   ⚠️ 位置极关键 —— 必须排在**插件 env 注入之后**（就在上面这个 try/catch 之后）。
        //
        //   实测踩过的坑（inf-20100618 启动日志）：
        //     39: Added custom env: SDL_OPENGL_LIBRARY=.../libSimpleFPEWrapper.so   ← 我这里设对了
        //     65: Added custom env: POJAVEXEC_EGL=.../libSimpleFPEWrapper.so
        //     79: [渲染器插件] 注入 LIBGL_EGL=libmobileglues.so
        //         ↑ 插件在 Os.setenv 循环**之后**又注入一遍，把 POJAVEXEC_EGL 覆盖回 MG
        //   于是 elg_loader dlopen 的仍是 MG 而非包装层，兼容层等于没开。
        //   放到插件之后，兼容层的赋值才是最后一次写，不会被覆盖。
        //
        //   机制（逐条对齐 FCL）：
        //     · SFPEW_LAYER=1        —— native 桥按它路由 makeCurrent/swap 生命周期；
        //     · SFPEW_EGL=<后端 EGL> —— 包装层与底座 EGL **同源**，建/销上下文同源，
        //                               避免「包装层创建、底座销毁」的所有权错配；
        //     · POJAVEXEC_EGL → 包装层（绝对路径）—— egl_loader 据此 dlopen 包装层；
        //     · SDL_OPENGL_LIBRARY / SDL_EGL_LIBRARY → 包装层，SDL 建上下文同样经包装层；
        //     · SFPEW_RELAXED_CONTEXT （可选，默认关 = 严格模式）。
        //
        //   ⚠️ 只在「库真实在 APK nativeLibraryDir 里」时启用 —— 不放行一个注定失败的路径。
        //   这里直接 Os.setenv（不再走 arrayMap），因为 arrayMap 的写入循环已经跑过了。
        if (System.getProperty("qcl.sfpew.enabled", "0").equals("1")) {
            try {
                String qclNativeDir = activity.getApplicationInfo().nativeLibraryDir;
                String sfpewLibName = System.getProperty("qcl.sfpew.libname",
                        "libSimpleFPEWrapper.so");
                java.io.File sfpewLib = new java.io.File(qclNativeDir, sfpewLibName);
                if (sfpewLib.isFile()) {
                    String sfpewPath = sfpewLib.getAbsolutePath();
                    // 后端 EGL 名先记下来给包装层用（此时 POJAVEXEC_EGL 已被插件注入过）
                    String backendEgl = Os.getenv("POJAVEXEC_EGL");
                    if (backendEgl != null && !backendEgl.isEmpty()) {
                        Os.setenv("SFPEW_EGL", backendEgl, true);
                    }
                    Os.setenv("SFPEW_LAYER", "1", true);
                    // 包装层导出完整 EGL 面：egl_loader 的 dlopen 目标
                    Os.setenv("POJAVEXEC_EGL", sfpewPath, true);
                    // SDL 的 GL / EGL 栈整体经包装层
                    Os.setenv("SDL_OPENGL_LIBRARY", sfpewPath, true);
                    Os.setenv("SDL_EGL_LIBRARY", sfpewPath, true);
                    if (System.getProperty("qcl.sfpew.relaxed", "0").equals("1")) {
                        Os.setenv("SFPEW_RELAXED_CONTEXT", "1", true);
                    }
                    Logger.getInstance(activity).appendToLog(
                            "[SFPEW] 兼容层已启用: layer=1 egl=" + sfpewPath
                                    + " backendEgl=" + backendEgl
                                    + " relaxed=" + System.getProperty("qcl.sfpew.relaxed", "0"));
                    Log.i("DynamicLoader", "[SFPEW] 兼容层已启用: " + sfpewPath
                            + " backendEgl=" + backendEgl);
                } else {
                    Logger.getInstance(activity).appendToLog(
                            "[SFPEW] 库不在 nativeLibraryDir（" + sfpewLib + "），不启用");
                    Log.w("DynamicLoader", "[SFPEW] 库不在 nativeLibraryDir（" + sfpewLib + "）");
                }
            } catch (Throwable qclSfpew) {
                Logger.getInstance(activity).appendToLog("[SFPEW] 启用失败: " + qclSfpew);
                Log.w("DynamicLoader", "[SFPEW] 启用失败，回落到无兼容层: " + qclSfpew);
            }
        }
        jvmLibraryPath = getJvmLibDir(str);
        Log.d("DynamicLoader", "Base LD_LIBRARY_PATH: " + LD_LIBRARY_PATH);
        Log.d("DynamicLoader", "Internal LD_LIBRARY_PATH: " + jvmLibraryPath + ":" + LD_LIBRARY_PATH);
        setLdLibraryPath(jvmLibraryPath + ":" + LD_LIBRARY_PATH);
    }

    /**
     * ★ 1.4.9：读取「外部渲染器插件」在 APK manifest 里声明的环境变量。
     * <p>
     * QCL 模块才有 {@code RendererPlugin}（需要 Gson + PackageManager 解析 meta-data），
     * 而本类在 PojavLauncher 模块里、不能编译期依赖 QCL，所以走反射调用。
     * 插件不可用 / 解析失败时返回空列表，行为与改动前完全一致。
     *
     * @param rendererId 内部渲染器 id（{@code mg} / {@code ng_gl4es} …）
     */
    private static java.util.List<String> readPluginRendererEnv(Activity activity, String rendererId) {
        java.util.ArrayList<String> out = new java.util.ArrayList<String>();
        if (activity == null || rendererId == null || rendererId.isEmpty()) {
            return out;
        }
        try {
            Class<?> pc = Class.forName("com.qcl.launcher.launcher.launch.RendererPlugin");
            Object plugin = pc.getMethod("findByRendererId", Context.class, String.class)
                    .invoke(null, (Context) activity, rendererId);
            if (plugin == null) {
                // 顺带把「扫到了哪些插件」打出来 —— 分不清是「没扫到插件」还是「id 没匹配上」
                try {
                    Object all = pc.getMethod("plugins", Context.class)
                            .invoke(null, (Context) activity);
                    Log.i("DynamicLoader", "[渲染器插件] id=" + rendererId
                            + " 未匹配；已装插件=" + all);
                    // ★ 同步写进游戏日志（Log.i 只进 logcat，实测抓不到）
                    Logger.getInstance(activity).appendToLog(
                            "[渲染器插件] id=" + rendererId + " 未匹配；已装=" + all);
                } catch (Throwable ignoreList) {
                    try {
                        Logger.getInstance(activity).appendToLog(
                                "[渲染器插件] 列插件失败: " + ignoreList);
                    } catch (Throwable ignoreLog2) {
                        // ignore
                    }
                }
                return out;
            }
            Object env = plugin.getClass().getMethod("getEnv").invoke(plugin);
            if (env instanceof java.util.List) {
                for (Object o : (java.util.List<?>) env) {
                    if (o != null) {
                        out.add(o.toString());
                    }
                }
            }
            if (out.isEmpty()) {
                Log.i("DynamicLoader", "[渲染器插件] " + rendererId + " 未声明 env（保持内置默认）");
                try {
                    Logger.getInstance(activity).appendToLog("[渲染器插件] " + rendererId + " 无 env 声明");
                } catch (Throwable ignoredLog) {
                    // 日志失败不影响启动
                }
            } else {
                Log.i("DynamicLoader", "[渲染器插件] " + rendererId + " 声明 env: " + out);
                try {
                    Logger.getInstance(activity).appendToLog("[渲染器插件] " + rendererId + " env: " + out);
                } catch (Throwable ignoredLog) {
                    // 日志失败不影响启动
                }
            }
        } catch (Throwable ignored) {
            // 插件模块不可用 / 无此类 —— 记一行日志便于排查（★ 之前完全静默，导致线上无法定位）
            Log.w("DynamicLoader", "[渲染器插件] 读取失败: " + ignored);
        }
        return out;
    }

    public static int launchJavaVM(Activity activity, String str, String str2, String str3, List<String> list, String str4, String str5) throws Throwable {
        relocateLibPath(activity, str);
        setJavaEnvironment(activity, str, str2, str3, str5);
        loadGraphicsLibrary(str3);
        ArrayList arrayList = new ArrayList();
        arrayList.addAll(list);
        initJavaRuntime(str);
        setupExitTrap(activity);
        // ★ 2026-10-09：拦 glGetString 防 NULL（26.3 启动即崩的根因，见 native 实现注释）
        chdir(str4);
        arrayList.add(0, "java");
        int launchJVM = VMLauncher.launchJVM((String[]) arrayList.toArray(new String[0]));
        Logger.getInstance(activity).appendToLog("Java Exit code: " + launchJVM);
        return launchJVM;
    }

    public static int launchAPIInstaller(Context context, String str, ArrayList<String> arrayList, String str2) {
        try {
            arrayList.remove(0);
            redirectAndPrintJRELog(context);
            relocateLibPath(context, str);
            Os.setenv("HOME", str2, true);
            Os.setenv("JAVA_HOME", str, true);
            jvmLibraryPath = getJvmLibDir(str);
            Log.d("DynamicLoader", "Base LD_LIBRARY_PATH: " + LD_LIBRARY_PATH);
            Log.d("DynamicLoader", "Internal LD_LIBRARY_PATH: " + jvmLibraryPath + ":" + LD_LIBRARY_PATH);
            setLdLibraryPath(jvmLibraryPath + ":" + LD_LIBRARY_PATH);
            ArrayList arrayList2 = new ArrayList(arrayList);
            initJavaRuntime(str);
            setupExitTrap(context);
            chdir(str2);
            arrayList2.add(0, "java");
            int launchJVM = VMLauncher.launchJVM((String[]) arrayList2.toArray(new String[0]));
            Logger.getInstance(context).appendToLog("Java Exit code: " + launchJVM);
            return launchJVM;
        } catch (ErrnoException | IOException e) {
            e.printStackTrace();
            return -1;
        }
    }

    public static List<String> getJavaArgs(Context context) {
        String[] strArr = {"-Dglfwstub.windowWidth=" + CallbackBridge.windowWidth, "-Dglfwstub.windowHeight=" + CallbackBridge.windowHeight, "-Dglfwstub.initEgl=false", "-Dext.net.resolvPath=" + new File(context.getFilesDir().getParent(), "resolv.conf").getAbsolutePath(), "-Dlog4j2.formatMsgNoLookups=true"};
        ArrayList arrayList = new ArrayList();
        arrayList.addAll(Arrays.asList(strArr));
        // ★★★ 1.1.2 性能优化（照搬 FCL DefaultLauncher）：让 JVM 用满设备全部核心。
        // 不设这个时 JVM 可能只识别到部分核心，导致渲染/世界生成线程跑不满、卡顿。
        arrayList.add("-XX:ActiveProcessorCount=" + String.valueOf(Runtime.getRuntime().availableProcessors()));
        // FCL 专用：LWJGL 用系统分配器，减少内存碎片（低风险提示，FCL 一贯启用）
        arrayList.add("-Dorg.lwjgl.system.allocator=system");
        return arrayList;
    }

    public static String getGraphicsLibrary(String str) {
        str.hashCode();
        char c = 65535;
        switch (str.hashCode()) {
            case -2113734149:
                if (str.equals("opengles3_virgl")) {
                    c = 0;
                    break;
                }
                break;
            case -1877202435:
                if (str.equals("opengles3_desktopgl_zink_kopper")) {
                    c = 1;
                    break;
                }
                break;
            case -1822630185:
                if (str.equals("ng_gl4es")) {
                    c = 2;
                    break;
                }
                break;
            case -1749180245:
                if (str.equals("opengles2_5")) {
                    c = 3;
                    break;
                }
                break;
            case 3482:
                if (str.equals("mg")) {
                    c = 4;
                    break;
                }
                break;
            case 3738924:
                if (str.equals("zink")) {
                    c = 5;
                    break;
                }
                break;
            case 190643136:
                if (str.equals("vulkan_zink")) {
                    c = 6;
                    break;
                }
                break;
            case 1040191711:
                if (str.equals("opengles3_vgpu")) {
                    c = 7;
                    break;
                }
                break;
            case 1553485365:
                if (str.equals("opengles2")) {
                    c = '\b';
                    break;
                }
                break;
            case 1553485366:
                if (str.equals("opengles3")) {
                    c = '\t';
                    break;
                }
                break;
        }
        switch (c) {
            case 0:
            case 6:
                return "libOSMesa_8.so";
            case 1:
            case 5:
                return "libglxshim.so";
            case 2:
                return "libng_gl4es.so";
            case 3:
            case 7:
            case '\b':
            case '\t':
                return "libgl4es_114.so";
            case 4:
                return "libmobileglues.so";
            default:
                Log.w("RENDER_LIBRARY", "No renderer selected, defaulting to opengles2");
                return "libgl4es_114.so";
        }
    }

    /* JADX WARN: Can't fix incorrect switch cases order, some code will duplicate */
    public static String loadGraphicsLibrary(String str) {
        String str2;
        if (str == null) {
            return null;
        }
        str.hashCode();
        char c = 65535;
        switch (str.hashCode()) {
            case -2113734149:
                if (str.equals("opengles3_virgl")) {
                    c = 0;
                    break;
                }
                break;
            case -1877202435:
                if (str.equals("opengles3_desktopgl_zink_kopper")) {
                    c = 1;
                    break;
                }
                break;
            case -1822630185:
                if (str.equals("ng_gl4es")) {
                    c = 2;
                    break;
                }
                break;
            case -1749180245:
                if (str.equals("opengles2_5")) {
                    c = 3;
                    break;
                }
                break;
            case 3482:
                if (str.equals("mg")) {
                    c = 4;
                    break;
                }
                break;
            case 3738924:
                if (str.equals("zink")) {
                    c = 5;
                    break;
                }
                break;
            case 190643136:
                if (str.equals("vulkan_zink")) {
                    c = 6;
                    break;
                }
                break;
            case 1040191711:
                if (str.equals("opengles3_vgpu")) {
                    c = 7;
                    break;
                }
                break;
            case 1553485365:
                if (str.equals("opengles2")) {
                    c = '\b';
                    break;
                }
                break;
            case 1553485366:
                if (str.equals("opengles3")) {
                    c = '\t';
                    break;
                }
                break;
        }
        switch (c) {
            case 0:
            case 6:
                str2 = "libOSMesa_8.so";
                break;
            case 1:
            case 5:
                str2 = "libglxshim.so";
                break;
            case 2:
                str2 = "libng_gl4es.so";
                break;
            case 3:
            case 7:
            case '\b':
            case '\t':
                str2 = "libgl4es_114.so";
                break;
            case 4:
                str2 = "libmobileglues.so";
                break;
            default:
                Log.w("RENDER_LIBRARY", "No renderer selected, defaulting to opengles2");
                str2 = "libgl4es_114.so";
                break;
        }
        if (dlopen(str2) || dlopen(findInLdLibPath(str2))) {
            return str2;
        }
        Log.e("RENDER_LIBRARY", "Failed to load renderer " + str2 + ". Falling back to GL4ES 1.1.4");
        dlopen(nativeLibDir + "/libgl4es_114.so");
        return "libgl4es_114.so";
    }

    public static String findInLdLibPath(String str) {
        if (Os.getenv("LD_LIBRARY_PATH") == null) {
            try {
                String str2 = LD_LIBRARY_PATH;
                if (str2 == null) {
                    return str;
                }
                Os.setenv("LD_LIBRARY_PATH", str2, true);
            } catch (ErrnoException e) {
                e.printStackTrace();
                return str;
            }
        }
        for (String str3 : Os.getenv("LD_LIBRARY_PATH").split(":")) {
            File file = new File(str3, str);
            if (file.exists() && file.isFile()) {
                return file.getAbsolutePath();
            }
        }
        return str;
    }

    private static void callLogToLoggerSafely(Logger logger) {
        try {
            logToLogger(logger);
        } catch (Throwable th) {
            Log.i("jrelog-logcat", "logToLogger unavailable (" + th.getClass().getSimpleName() + "), falling back to Java stream capture");
            Logger.setStreamCapture(true);
        }
    }

    static {
        System.loadLibrary("pojavexec");
        System.loadLibrary("pojavexec_awt");
        dlopen("libxhook.so");
        System.loadLibrary("istdio");
    }

    /**
     * ★ 1.6.6：给 JRE17/21/25 补齐缺失的 {@code libtinyiconv.so}。
     *
     * <p>为什么需要：{@link #initJavaRuntime} 硬编码 {@code dlopen(libtinyiconv.so)}，
     * 而 QCL 内置的 JRE17/21/25 的 bin-*.tar.xz 里**没有这个文件**（jre8 才有）。
     * dlopen 失败被静默忽略，随后 JVM 初始化缺符号直接 native 崩溃 ——
     * 表现为「日志停在启动检查之后、没有任何输出」。
     *
     * <p>来源：{@code app_runtime/java/jre8/bin-<abi>.tar.xz} 里的
     * {@code lib/<arch>/libtinyiconv.so}，是同一套 Pojav 构建，ABI 一致。
     *
     * <p>★ 只补「目标文件不存在」的情况，已有的一律不动。
     * 补不上也不抛：记一条日志，让后续流程按原样走（至少不会比现在更差）。
     */
    public static void ensureTinyIconv(String javaHome, String javaLibDir) {
        try {
            final java.io.File target = new java.io.File(javaLibDir, "libtinyiconv.so");
            if (target.isFile() && target.length() > 0) {
                return;   // 已有，不动
            }
            // 找 jre8 的 asset 包
            // ★ 1.6.6 修复：原来硬编码 arm64/arm，在 x86_64 模拟器上会去抽 arm64 的
            //   libtinyiconv.so（ARM 机器码），x86_64 进程加载必然失败 → JVM_NativeLoad SIGABRT。
            //   改为按设备真实 ABI 选包：arm64 / arm / x86_64 / x86。
            final String abi = net.kdt.pojavlaunch.utils.Architecture.archAsString(
                    net.kdt.pojavlaunch.utils.Architecture.getDeviceArchitecture());
            // javaHome 形如 .../java/JRE25，jre8 在兄弟目录
            final java.io.File jre8Dir = new java.io.File(
                    new java.io.File(javaHome).getParentFile(), "jre8");
            if (!jre8Dir.isDirectory()) {
                android.util.Log.w("JREUtils",
                        "ensureTinyIconv: 找不到 jre8 目录，跳过（" + jre8Dir + "）");
                return;
            }
            // 目标 lib 目录（不存在就建）
            final java.io.File libDir = new java.io.File(javaLibDir);
            if (!libDir.isDirectory() && !libDir.mkdirs()) {
                android.util.Log.w("JREUtils", "ensureTinyIconv: 建不了 lib 目录 " + libDir);
                return;
            }
            // 从 jre8/bin-<abi>.tar.xz 里抽出来
            final java.io.File tar = new java.io.File(jre8Dir, "bin-" + abi + ".tar.xz");
            if (!tar.isFile()) {
                android.util.Log.w("JREUtils", "ensureTinyIconv: 找不到 " + tar);
                return;
            }
            if (extractEntryFromTarXz(tar, "libtinyiconv.so", target)) {
                android.util.Log.i("JREUtils",
                        "ensureTinyIconv: 已补齐 " + target + " (" + target.length() + " 字节)");
            } else {
                android.util.Log.w("JREUtils", "ensureTinyIconv: 抽取失败");
            }
        } catch (Throwable t) {
            android.util.Log.w("JREUtils", "ensureTinyIconv 异常（不致命）: " + t);
        }
    }

    /**
     * 从 {@code .tar.xz} 里按文件名抽一个条目写出来。
     *
     * <p>QCL 没有引入 commons-compress，这里用 {@code XZInputStream} 不存在，
     * 所以走系统解压：{@code toybox xz -d} 或 {@code busybox}。
     * 更稳的做法是用 APK 里已解出来的 jre8 目录（如果之前装过 java8）。
     */
    private static boolean extractEntryFromTarXz(java.io.File tarXz, String entryName,
                                                 java.io.File out) {
        // 方案 A：如果 jre8 已经被解压过（JAVA_DIR/default 存在），直接抄
        try {
            // ★ 1.6.6 修复：原来硬编码 lib/aarch64/，x86_64 设备上 jre8 的库在 lib/amd64/，
            //   方案 A 必然扑空 → 只能走方案 B（依赖 xz/tar 命令），失败率高。
            //   改为按设备 ABI 拼目录名。
            final java.io.File installed = new java.io.File(
                    new java.io.File(tarXz.getParentFile().getParentFile(), "default"),
                    "lib/" + getJavaArchName()
                            + "/" + entryName);
            if (installed.isFile() && installed.length() > 0) {
                copyFile(installed, out);
                return out.isFile() && out.length() > 0;
            }
        } catch (Throwable ignored) {
        }
        // 方案 B：解压 tar.xz 到临时目录再抄
        java.io.File tmp = null;
        try {
            tmp = new java.io.File(tarXz.getParentFile(), ".tmp_tinyiconv");
            if (tmp.isDirectory()) {
                deleteRecursively(tmp);
            }
            if (!tmp.mkdirs()) {
                return false;
            }
            final Process p = new ProcessBuilder("/system/bin/sh", "-c",
                    "cd '" + tmp.getAbsolutePath() + "' && "
                            + "xz -dc '" + tarXz.getAbsolutePath() + "' | tar -xf - 2>/dev/null")
                    .redirectErrorStream(true).start();
            final int code = p.waitFor();
            if (code != 0) {
                return false;
            }
            // 找到那个文件（在 lib/<arch>/ 下）
            final java.io.File found = findFileByName(tmp, entryName);
            if (found != null) {
                copyFile(found, out);
                return out.isFile() && out.length() > 0;
            }
        } catch (Throwable t) {
            android.util.Log.w("JREUtils", "extractEntryFromTarXz 失败: " + t);
        } finally {
            if (tmp != null) {
                try { deleteRecursively(tmp); } catch (Throwable ignored) {}
            }
        }
        return false;
    }

    private static java.io.File findFileByName(java.io.File dir, String name) {
        final java.io.File[] kids = dir.listFiles();
        if (kids == null) return null;
        for (java.io.File k : kids) {
            if (k == null) continue;
            if (k.isFile() && name.equals(k.getName())) return k;
            if (k.isDirectory()) {
                final java.io.File r = findFileByName(k, name);
                if (r != null) return r;
            }
        }
        return null;
    }

    private static void copyFile(java.io.File src, java.io.File dst) throws java.io.IOException {
        java.io.InputStream in = null;
        java.io.OutputStream os = null;
        try {
            in = new java.io.FileInputStream(src);
            os = new java.io.FileOutputStream(dst);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                os.write(buf, 0, n);
            }
            os.flush();
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
            if (os != null) try { os.close(); } catch (Throwable ignored) {}
        }
    }

    private static void deleteRecursively(java.io.File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            final java.io.File[] kids = f.listFiles();
            if (kids != null) for (java.io.File k : kids) deleteRecursively(k);
        }
        f.delete();
    }
}
