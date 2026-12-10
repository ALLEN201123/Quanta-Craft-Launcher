package com.qcl.launcher.launcher.launch;

import android.content.Context;
import java.io.File;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/* loaded from: classes2.dex */
public final class RendererCompat {
    /**
     * 外部渲染器库是否就位。
     *
     * <p><b>1.5.8 起 MobileGlues（mg）已**内置**在 APK 里</b>（{@code QCL/libs/MobileGlues-release.aar}），
     * Gradle 会把它解到 {@code nativeLibraryDir}，因此正常路径下一定能找到。
     * 下面这套「外部目录 / 插件 APK」的逻辑现在退化为**兜底**：
     * 内置库异常缺失时，仍允许玩家自己放一份到 {@code <游戏目录>/renderer/mg/}，或装 MG 的插件 APK。
     * 历史背景：1.5.8 之前 mg 确实是外部渲染器，{@code libmobileglues.so} 不进 APK，
     * 由玩家自行下载后放进 {@code <游戏目录>/renderer/mg/}（该目录会在启动时挂进
     * java.library.path，见 PojavLauncher）。因此不能用 APK 的 nativeLibraryDir 判断，
     * 否则列表里永远看不到 mg（玩家反馈"检测不到"的根因）。
     *
     * @param id          渲染器 id
     * @param versionPath 当前版本目录（{@code <gameDir>/versions/<ver>}），用于推导 gameDir
     * @param gameDir     已知的游戏目录，可为 null
     */
    /** 由版本目录推出游戏目录：{@code <gameDir>/versions/<ver>} → {@code <gameDir>}。 */
    public static String gameDirOf(String versionPath) {
        try {
            java.io.File v = new java.io.File(versionPath == null ? "" : versionPath);
            java.io.File versions = v.getParentFile();
            if (versions != null && versions.getParentFile() != null) {
                return versions.getParentFile().getAbsolutePath();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * 在**已安装的应用**里找提供该渲染器库的插件（对齐 FCL 的插件渲染器语义：
     * FCL 的 RendererPlugin 会把配置里的 {@code **|} 前缀替换为「插件的 nativeLibraryDir」，
     * 也就是说 MobileGlues 这类外部渲染器的 {@code libmobileglues.so} 来自它自己的插件 APK，
     * 而不是让玩家手工拷贝）。
     *
     * <p>实现上不依赖具体包名：查询所有带启动图标的应用，谁的 nativeLibraryDir 下有目标 so 就用谁。
     * （Android 11+ 需要在 manifest 里声明 {@code <queries>}，见 AndroidManifest.xml。）
     *
     * @return 命中则返回该插件应用的 nativeLibraryDir，否则 null
     */
    /**
     * 在目录里查找目标 so —— **忽略大小写**（MobileGlues 官方包内是 {@code libmobileglues.so}
     * 全小写，历史上代码里写成 {@code libMobileGlues.so} 驼峰，在大小写敏感的文件系统上直接判定为不存在）。
     */
    private static boolean hasLibIgnoreCase(java.io.File dir, String libName) {
        if (dir == null || libName == null) {
            return false;
        }
        java.io.File exact = new java.io.File(dir, libName);
        if (exact.isFile() && exact.length() > 0L) {
            return true;
        }
        java.io.File[] children = dir.listFiles();
        if (children == null) {
            return false;
        }
        for (java.io.File c : children) {
            if (c.isFile() && c.length() > 0L && c.getName().equalsIgnoreCase(libName)) {
                return true;
            }
        }
        return false;
    }

    public static String findInstalledRendererLibDir(android.content.Context context, String id) {
        Info info = find(id);
        if (context == null || info == null || info.glName == null || info.glName.isEmpty()) {
            return null;
        }
        try {
            android.content.pm.PackageManager pm = context.getPackageManager();
            // 与 FCL PluginManager 的扫描保持一致：裸 ACTION_MAIN（不限启动图标），范围更宽，
            // 以免某些「无启动图标但声明 MAIN」的插件应用被漏掉。
            android.content.Intent intent = new android.content.Intent(android.content.Intent.ACTION_MAIN);
            java.util.List<android.content.pm.ResolveInfo> list =
                    pm.queryIntentActivities(intent, 0);
            if (list == null) {
                return null;
            }
            for (android.content.pm.ResolveInfo ri : list) {
                try {
                    android.content.pm.ApplicationInfo ai = ri.activityInfo.applicationInfo;
                    if (ai == null || ai.nativeLibraryDir == null) {
                        continue;
                    }
                    if (hasLibIgnoreCase(new java.io.File(ai.nativeLibraryDir), info.glName)) {
                        return ai.nativeLibraryDir;
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * 解析外部渲染器的库目录，按优先级：
     * <ol>
     *   <li>已安装的插件应用（如 MobileGlues Plugin）的 nativeLibraryDir —— 与 FCL 一致；</li>
     *   <li>{@code <gameDir>/renderer/<id>/}（手工放置的兜底用法）。</li>
     * </ol>
     *
     * @return 命中目录；都没有则 null
     */
    public static String resolveRendererLibDir(android.content.Context context, String id,
                                              String versionPath, String gameDir) {
        // ★★★★★ 1.5.8：**内置渲染器优先**（照 FCL 1.3.4.3 的「内置 MobileGlues」）。
        //
        //   顺序改成：APK 自带（nativeLibraryDir） → 外部插件 APK → 手放目录。
        //
        //   为什么把内置放最前：内置的 libmobileglues.so 是随 APK 编译进去的，
        //   与当前 QCL 版本、JNI 接口天然匹配；而外部插件 APK 的版本不受控
        //   （玩家可能装了个很旧的 MG），混用容易出现符号不匹配。
        //   玩家如果确实想用自己装的插件版，仍可通过下面的分支命中（内置缺失时）。
        String fromBuiltin = findBuiltinRendererLibDir(context, id);
        if (fromBuiltin != null) {
            return fromBuiltin;
        }
        String fromPlugin = findInstalledRendererLibDir(context, id);
        if (fromPlugin != null) {
            return fromPlugin;
        }
        Info info = find(id);
        if (info == null || info.glName == null || info.glName.isEmpty()) {
            return null;
        }
        java.util.List<java.io.File> roots = new java.util.ArrayList<java.io.File>();
        if (gameDir != null && !gameDir.isEmpty()) {
            roots.add(new java.io.File(gameDir));
        }
        String gd = gameDirOf(versionPath);
        if (gd != null && !gd.isEmpty()) {
            roots.add(new java.io.File(gd));
        }
        for (java.io.File root : roots) {
            java.io.File dir = new java.io.File(root, "renderer/" + id);
            if (hasLibIgnoreCase(dir, info.glName)) {
                return dir.getAbsolutePath();
            }
        }
        return null;
    }

    public static boolean isExternalLibPresent(String id, String versionPath, String gameDir) {
        Info info = find(id);
        if (info == null || info.glName == null || info.glName.isEmpty()) {
            return false;
        }
        java.util.List<java.io.File> roots = new java.util.ArrayList<java.io.File>();
        if (gameDir != null && !gameDir.isEmpty()) {
            roots.add(new java.io.File(gameDir));
        }
        // 从 <gameDir>/versions/<ver> 往上一级推 gameDir
        if (versionPath != null && !versionPath.isEmpty()) {
            java.io.File v = new java.io.File(versionPath);
            java.io.File p1 = v.getParentFile();                 // versions
            java.io.File p2 = (p1 != null) ? p1.getParentFile() : null;   // gameDir
            if (p2 != null) {
                roots.add(p2);
            }
        }
        for (java.io.File root : roots) {
            if (hasLibIgnoreCase(new java.io.File(root, "renderer/" + id), info.glName)) {
                return true;
            }
        }
        return false;
    }

    // ★★★★ 2026-10-06 按用户实测反馈重标（截图证据：列表里"全都标着含远古版本"、上限还只有 ≤）
    //   Info(id, name, displayName, glName, eglName, minMcVer, maxMcVer, displayMax, builtin, recommended)
    //   · supportRangeText()：min 空 + max 空 → 「支持所有版本」；min 空 + max 有 → 「支持 ≤ X（含远古版本）」；
    //     min 有 + max 有 → 「支持 min ~ max」（**不再含远古标记**）。
    //   所以「含远古版本」= 靠 **minMcVer 留空** 来表达的，之前 7 个全留空 ⇒ 全被标成含远古。
    //   按用户"真实支持情况"重填：
    //     · Holy-GL4ES / VGPU：远古可用（老 OpenGL 2.x 路线）—— min 留空
    //     · Krypton Wrapper：**最好的，支持全部版本** —— min/max/displayMax 全留空 ⇒「支持所有版本」
    //     · Zink / VirGL / Freedreno：实际跑不了 indev/infdev/classic —— min 填 1.8 走区间文案
    //     · MobileGlues：上限已提到 **26.4**（★ 2026-12-10 更正：代码里本来就是 "26.4"，
    //       这条注释长期滞后写成 26.3，容易让人以为上限只到 26.3）
    //   recommended：之前 5 个都标 ★推荐，现只保留 Krypton（用户指定的"最好的"）。
    //     · Krypton Wrapper：**最好的，支持全部历史版本（含远古），但不支持 26.3** ——
    //       min 留空 ⇒ 保留「含远古版本」；max 填 26.2 ⇒ 不会误导成支持 26.3
    public static final Info[] ALL = {new Info("opengles2", "Holy-GL4ES", "Holy GL4ES (OpenGL 2.1)", "libgl4es_114.so", "libEGL.so", "", "1.21.4", "1.21.4", true, false), new Info("ng_gl4es", "Krypton Wrapper", "Krypton Wrapper (OpenGL 3.1+；支持所有历史版本含远古，不支持 26.3)", "libng_gl4es.so", "libEGL.so", "", "26.2", "26.2", true, true), new Info("zink", "Zink", "Kopper Zink (OpenGL 4.6, Mesa zink on Vulkan；26.3+ 唯一有希望的选项，需要设备有可用 Vulkan)", "libglxshim.so", "libEGL_mesa.so", "1.8", "26.4", "26.4", true, false), new Info("opengles3_virgl", "VirGLRenderer", "VirGLRenderer (OpenGL 4.3, Mesa 软渲染；上限已放开至 26.4，但真机能否跑 26.3+ 未实测)", "libOSMesa_81.so", "libEGL.so", "1.8", "26.4", "26.4", true, false), new Info("opengles3_virgl_osmesa8", "Freedreno", "Freedreno (OpenGL 4.6, 仅高通 adreno616-a660；超出该型号的 Adreno 不可用)", "libOSMesa_8.so", "libEGL.so", "1.8", "26.4", "26.4", true, false), new Info("opengles3_vgpu", "VGPU", "VGPU (OpenGL 2.1+)", "libvgpu.so", "libEGL.so", "", "1.16.5", "1.16.5", true, false), new Info("mg", "MobileGlues", "MobileGlues (已内置，无需另装插件；叠加 SFPEW 兼容层后可跑远古/1.8.9 等固定管线版本，26.3 及以上 QCL 自动追加 --graphicsBackend vulkan)", "libmobileglues.so", "libEGL.so", "", "26.4", "26.4", false, false)};

    public static String defaultRendererId() {
        // ★★★ 1.4.9 修正：原来这里返回 "opengles2"（Holy-GL4ES），但
        //   InitializeSetting:97 写进全局设置的初始值是 "ng_gl4es"（Krypton Wrapper）。
        //   两处不一致 → 读不到设置时兜底到 Holy-GL4ES、而界面显示 Krypton，
        //   玩家切了渲染器却"进游戏还是另一个"（表现为切换没生效）。
        //   现在兜底与初始值保持一致：**Krypton Wrapper**（也是唯一 builtin 且
        //   「支持所有历史版本含远古」的渲染器，兜底到它最不容易让游戏开不起来）。
        return "ng_gl4es";
    }

    /* loaded from: classes2.dex */
    public static final class Info {
        public final boolean builtin;
        public final String displayMax;
        public final String displayName;
        public final String eglName;
        public final String glName;
        public final String id;
        public final String maxMcVer;
        public final String minMcVer;
        public final String name;
        public final boolean recommended;

        Info(String str, String str2, String str3, String str4, String str5, String str6, String str7, String str8, boolean z, boolean z2) {
            this.id = str;
            this.name = str2;
            this.displayName = str3;
            this.glName = str4;
            this.eglName = str5;
            this.minMcVer = str6;
            this.maxMcVer = str7;
            this.displayMax = str8;
            this.builtin = z;
            this.recommended = z2;
        }

        public String supportRangeText() {
            return (this.minMcVer.isEmpty() && this.maxMcVer.isEmpty()) ? "支持所有版本" : this.minMcVer.isEmpty() ? "支持 ≤ " + this.displayMax + "（含远古版本）" : this.maxMcVer.isEmpty() ? "支持 ≥ " + this.minMcVer : "支持 " + this.minMcVer + " ~ " + this.displayMax;
        }

        public String uiLabel() {
            String str;
            if (this.minMcVer.isEmpty() && this.maxMcVer.isEmpty()) {
                str = "支持所有版本";
            } else if (this.minMcVer.isEmpty()) {
                str = "支持 ≤ " + this.displayMax + "（含远古版本）";
            } else {
                str = this.maxMcVer.isEmpty() ? "支持 ≥ " + this.minMcVer : "支持 " + this.minMcVer + " ~ " + this.displayMax;
            }
            return this.displayName + "\n（" + str + "）" + (this.recommended ? " ★推荐" : "");
        }
    }

    public static String resolveAuto(Context context, boolean z) {
        return Lwjgl333Helper.isZinkUsable(context) ? "zink" : new File(context.getApplicationInfo().nativeLibraryDir, "libng_gl4es.so").isFile() ? "ng_gl4es" : "opengles2";
    }

    public static Info find(String str) {
        for (Info info : ALL) {
            if (info.id.equals(str)) {
                return info;
            }
        }
        return null;
    }

    private RendererCompat() {
    }

    public static long parseVer(String str) {
        if (str == null) {
            return 0L;
        }
        Matcher matcher = Pattern.compile("(\\d+)\\.(\\d+)(?:\\.(\\d+))?").matcher(str.trim());
        if (!matcher.find()) {
            return 0L;
        }
        return (Long.parseLong(matcher.group(1)) * 10000) + (Long.parseLong(matcher.group(2)) * 100) + (matcher.group(3) != null ? Long.parseLong(matcher.group(3)) : 0L);
    }

    public static boolean isAncient(String str) {
        if (str == null) {
            return false;
        }
        String lowerCase = str.toLowerCase();
        return lowerCase.startsWith("b") || lowerCase.startsWith("a") || lowerCase.startsWith("c") || lowerCase.startsWith("inf") || lowerCase.startsWith("in-") || lowerCase.startsWith("rd") || lowerCase.startsWith("pre");
    }

    public static boolean supports(String str, String str2) {
        Info find;
        if ("auto".equals(str) || (find = find(str)) == null || !find.builtin) {
            return true;      // 内置默认（opengles3）不在 ALL 表里 → 视为支持
        }
        // ★★★★ 2026-10-06 修复（用户实测"渲染器全都标着支持远古版本"）
        //   原来这里还有 `|| isAncient(str2)`，等于**远古版本一律 return true** ——
        //   于是 Zink / VirGL / Freedreno / VGPU / MobileGlues 全都被标成"支持远古版"，
        //   玩家选了照样跑不起来。
        //   实际只有两类支持远古版本：
        //     · opengles3 —— QCL 内置默认，不在 ALL 表里（上面已 return true）
        //     · opengles2（Holy-GL4ES）—— minMcVer 为空 = 无下限
        //   照 FCL 的口径（VersionInstallPage/RendererCompat 同一套 min/maxMcVer 判据）：
        //     minMcVer 为空 ⇒ 全版本支持；否则按区间判，远古版本按"无下限"这一条单独判。
        //
        // ★★★★★ 1.6.0：**SFPEW 兼容层启用时，mg 的 1.17 下限不再适用**（照 FCL 1.3.4.4 #1983）。
        //   SFPEW 给后端补上固定管线（FPE），于是 mg 也能跑 1.17 以下与远古版本
        //   （FCL 实测 1.8.9 可跑）。因此 mg 的 minMcVer 已改为空串（全版本），
        //   下面的判定自然放行 —— 但**最高版本限制保留**：层不扩展渲染器的现代 GL 上限。
        if (isAncient(str2)) {
            return find.minMcVer.isEmpty();
        }
        long parseVer = parseVer(str2);
        if (parseVer == 0) {
            return true;
        }
        if (find.maxMcVer.isEmpty() || parseVer <= parseVer(find.maxMcVer)) {
            return find.minMcVer.isEmpty() || parseVer >= parseVer(find.minMcVer);
        }
        return false;
    }

    public static String warningOf(String str, String str2) {
        if (supports(str, str2)) {
            return null;
        }
        Info find = find(str);
        if (find != null) {
            str = find.displayName;
        }
        return "当前渲染器「" + str + "」不支持该游戏版本（" + str2 + "）。\n\n该渲染器最高支持到 " + (find != null ? find.displayMax : "?") + "，继续使用可能导致画面错误、贴图错乱或游戏崩溃！\n\n是否仍要使用这个渲染器？";
    }

    /**
     * ★ 1.5.8：内置渲染器（APK 自带）的库目录。
     *
     * <p>QCL 把 MobileGlues 的 AAR 打进了 APK，Gradle 会把
     * {@code jni/<abi>/libmobileglues.so} 解到 {@code nativeLibraryDir}。
     * 因此只要那个目录里有目标 so，就认为「内置可用」。
     *
     * @return 目录绝对路径；没有内置库时返回 null
     */
    public static String findBuiltinRendererLibDir(android.content.Context context, String id) {
        if (context == null) {
            return null;
        }
        Info info = find(id);
        if (info == null || info.glName == null || info.glName.isEmpty()) {
            return null;
        }
        try {
            String nativeDir = context.getApplicationInfo().nativeLibraryDir;
            if (nativeDir == null || nativeDir.isEmpty()) {
                return null;
            }
            java.io.File dir = new java.io.File(nativeDir);
            if (!dir.isDirectory()) {
                return null;
            }
            // 不区分大小写地找一遍（部分设备/ABI 会带前缀）
            java.io.File[] files = dir.listFiles();
            if (files == null) {
                return null;
            }
            for (java.io.File f : files) {
                if (f != null && f.isFile()
                        && f.getName().equalsIgnoreCase(info.glName)) {
                    return dir.getAbsolutePath();
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 内置渲染器是否可用（给渲染器选择列表标注「内置」用）。 */
    public static boolean isBuiltinLibPresent(android.content.Context context, String id) {
        return findBuiltinRendererLibDir(context, id) != null;
    }

}
