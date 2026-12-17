package com.qcl.launcher.launcher.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.annotations.SerializedName;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * ★ 1.6.6：【单个服务端的配置与持久化】。
 *
 * <p>一个服务端 = 磁盘上一个目录 + 一份 {@code qcl-server.json}。
 * 目录结构（与 Minecraft 服务端自身约定一致，不要自创）：
 * <pre>
 *   &lt;serverDir&gt;/
 *     qcl-server.json      ← 本类负责读写（QCL 私有，服务端不认）
 *     server.jar           ← 服务端核心（名字可能是别的，见 coreFile）
 *     eula.txt             ← 必须是 eula=true 才能启动
 *     server.properties    ← Minecraft 自己的配置，由 ServerProperties 读写
 *     logs/latest.log      ← 服务端日志（ServerConsole 增量 tail 它）
 *     world/               ← 存档（服务端自己建）
 * </pre>
 *
 * <p><b>为什么单独放一份 json 而不塞进 server.properties</b>：
 * server.properties 是 Minecraft 的，服务端启动时会重写它（删掉不认识的键）。
 * 把「核心类型 / 是哪个版本」存进去会被吃掉，下次打开列表就不知道这是 Paper 还是 Fabric。
 *
 * <p><b>为什么用 Gson 而不是手写 key=value</b>：QCL 其它地方
 * （{@code LauncherSetting} 等）统一用 Gson，保持一致；而且 Gson 天然处理转义。
 *
 * <p>★ 写盘一律「先写 .tmp 再 rename」：玩家在启动过程中杀进程会导致半截 json，
 * 下次读就整个列表都废了。rename 在同一分区上是原子的。
 */
public final class ServerConfig {

    /** 配置文件在服务端目录里的固定文件名。 */
    public static final String FILE_NAME = "qcl-server.json";

    // ---- 持久化字段（字段名即 json 键名，改了会读不出旧配置） ----

    /** 显示给玩家看的名字（可重名，不参与寻址）。 */
    @SerializedName("displayName")
    public String displayName = "";

    /**
     * 核心类型 id，例如 {@code paper} / {@code fabric}。
     * <p>★ 刻意用 String 而不是枚举：枚举序列化后往里加新值会让旧配置读失败；
     * 而且枚举类 {@code ServerCore} 由另一个开发者在同一包内实现，
     * 这里不硬依赖它，避免编译期耦合。
     */
    @SerializedName("coreId")
    public String coreId = "";

    /** Minecraft 版本，如 {@code 1.20.1}。 */
    @SerializedName("mcVersion")
    public String mcVersion = "";

    /** 核心文件在服务端目录里的相对文件名（Paper 叫 paper.jar，Fabric 叫 fabric-server-launch.jar…）。 */
    @SerializedName("coreFile")
    public String coreFile = "server.jar";

    /**
     * 启动时传给 JVM 的额外参数，如 Forge 的
     * {@code @libraries/net/minecraftforge/forge/.../unix_args.txt}。
     * 为空表示用默认的 {@code -jar <coreFile> nogui}。
     */
    @SerializedName("launchArgs")
    public List<String> launchArgs = new ArrayList<String>();

    /** 最大堆内存（MB）。默认 1024 —— 手机上再高容易 OOM。 */
    @SerializedName("maxMemoryMb")
    public int maxMemoryMb = 1024;

    /**
     * ★ 1.6.6：是否真的把 {@code -Xmx} 等 JVM 参数传给 JVM。
     *
     * <p>默认 <b>false</b> —— 真机实测：多传 {@code -Djava.awt.headless} /
     * {@code -Dfile.encoding} 会让 JVM 在 native 层直接崩（日志停在启动检查之后，
     * Java 层 catch 不到）。默认与 {@code JarLaunchActivity} 一致，只传 {@code -jar}。
     */
    @SerializedName("useCustomJvmArgs")
    public boolean useCustomJvmArgs = false;

    /** 端口，对应 server.properties 的 server-port。 */
    @SerializedName("port")
    public int port = 25565;

    /** 是否正版验证（默认开启；★ 1.7.1 起默认 true：第三方启动器合规要求开服默认只允许正版账号）。 */
    @SerializedName("onlineMode")
    public boolean onlineMode = true;

    /**
     * ★ 1.6.6：{@code enforce-secure-profile} 是否开启。
     *
     * <p>1.19+ 引入。开着时服务端要求客户端提供带签名链的聊天公钥，
     * 离线账号给不出来 ⇒ 进不去。
     * <p>恒等于 {@code onlineMode} 即可（正版验证时才有意义），
     * 所以不单独开设置项，写 properties 时跟着 onlineMode 走。
     */

    /** 上次退出时是否还在运行 —— 用来判断「异常退出」并在 UI 上提示。 */
    @SerializedName("wasRunning")
    public boolean wasRunning = false;

    /**
     * ★ 1.6.6：用户最后一次点「停止」的时间戳（毫秒），0 = 没点过。
     *
     * <p><b>为什么需要这个</b>：服务端点 stop 之后要先存档再退出，大世界实测
     * 要十几秒甚至更久。如果只看「进程退了但 wasRunning 还是 true」就判定
     * 「异常退出」，玩家每次正常关服都会被红字吓一跳。
     *
     * <p>Minexa 的做法值得抄：给「用户已请求停止」一个 <b>5 分钟</b>宽限窗口 ——
     * 远大于正常关停耗时，同时保证「停完之后过很久才发生的真实崩溃」
     * 仍能被正确判成异常（那时标记早该失效）。
     */
    @SerializedName("stopRequestedAtMs")
    public long stopRequestedAtMs = 0L;

    /** 创建时间（毫秒），用于列表排序。 */
    @SerializedName("createdAt")
    public long createdAt = 0L;

    // ─────────────────────────── 卡片外观（★ 1.6.9） ───────────────────────────

    /**
     * 卡片背景不透明度，0~255。
     *
     * <p>{@code 255} = 完全不透明（纯色/纯图），{@code 0} = 全透明（沿用原来的玻璃拟态）。
     * 默认 {@code 0} —— 与 1.6.8 及以前的观感一致，不改变老玩家的习惯。
     */
    public int cardAlpha = 0;

    /**
     * 卡片自定义背景图路径（本地文件绝对路径）。
     *
     * <p>为空表示不用图片，只按 {@link #cardAlpha} 调整默认底色。
     * 图片由玩家自己在设置里选（走系统文件选择器），启动器只记路径、不复制。
     */
    public String cardImagePath = "";

    /**
     * 自定义图片叠在默认底色之上的不透明度，0~255。
     *
     * <p>{@code 0} 表示图片视为完全透明（等于不用），{@code 255} 表示图片完全不透明。
     * 默认 {@code 255} —— 玩家选了图就该看得见。
     */
    public int cardImageAlpha = 255;

    /**
     * 图片铺满方式：0 = 居中裁剪铺满（centerCrop），1 = 完整显示（fitCenter）。
     *
     * <p>默认 0：卡片是固定比例的横条，cover 观感更好。
     */
    public int cardImageScale = 0;

    // ---- 非持久化（瞬态） ----

    private transient File dir;

    private ServerConfig() {
        // 反序列化用
    }

    /**
     * 新建一个服务端配置（还没落盘）。
     *
     * @param displayName 显示名
     * @param coreId      核心类型 id
     * @param mcVersion   MC 版本
     * @param dir         服务端目录（会被记住）
     */
    public static ServerConfig create(String displayName, String coreId,
                                      String mcVersion, File dir) {
        final ServerConfig c = new ServerConfig();
        c.displayName = displayName == null ? "" : displayName;
        c.coreId = coreId == null ? "" : coreId;
        c.mcVersion = mcVersion == null ? "" : mcVersion;
        c.createdAt = System.currentTimeMillis();
        c.dir = dir;
        return c;
    }

    /** 服务端目录（反序列化后由 {@link #load(File)} 填回）。 */
    public File getDir() {
        return this.dir;
    }

    /** 这个服务端是否已经落过盘（有目录且 json 存在）。 */
    public boolean isPersisted() {
        return this.dir != null && new File(this.dir, FILE_NAME).isFile();
    }

    /**
     * 从服务端目录读取配置。
     *
     * <p>读失败时返回 null 而不是抛异常 —— 列表页要能跳过坏条目继续显示其它的，
     * 不能因为一个目录里 json 坏了就整页白屏。
     *
     * @param dir 服务端目录
     * @return 配置；目录不存在 / json 缺失 / 解析失败时返回 null
     */
    public static ServerConfig load(File dir) {
        if (dir == null || !dir.isDirectory()) {
            return null;
        }
        final File f = new File(dir, FILE_NAME);
        if (!f.isFile()) {
            return null;
        }
        Reader reader = null;
        try {
            reader = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8);
            final ServerConfig c = newGson().fromJson(reader, ServerConfig.class);
            if (c == null) {
                return null;
            }
            c.dir = dir;
            c.normalize();
            return c;
        } catch (Throwable ignored) {
            // 坏文件：**不要删**，留给玩家自己看。列表里跳过即可。
            return null;
        } finally {
            closeQuietly(reader);
        }
    }

    /**
     * 扫描一个根目录下的所有服务端。
     *
     * <p>只认「子目录里有 {@code qcl-server.json}」的目录，别的目录一律忽略 ——
     * 玩家可能把开服目录和存档目录混在一起。
     *
     * @param root 根目录，如 {@code getExternalFilesDir()/servers}
     * @return 按创建时间倒序（新的在前）；目录不存在时返回空表
     */
    public static List<ServerConfig> scanAll(File root) {
        final List<ServerConfig> out = new ArrayList<ServerConfig>();
        if (root == null || !root.isDirectory()) {
            return out;
        }
        final File[] children = root.listFiles();
        if (children == null) {
            return out;
        }
        for (File child : children) {
            if (child == null || !child.isDirectory()) {
                continue;
            }
            final ServerConfig c = load(child);
            if (c != null) {
                out.add(c);
            }
        }
        // 新的排前面。createdAt 为 0 的老配置排最后，但不会丢。
        java.util.Collections.sort(out, new java.util.Comparator<ServerConfig>() {
            @Override
            public int compare(ServerConfig a, ServerConfig b) {
                return Long.compare(b.createdAt, a.createdAt);
            }
        });
        return out;
    }

    /**
     * 保存到 {@code <dir>/qcl-server.json}。
     *
     * <p>★ 先写 {@code .tmp} 再 rename：断电/杀进程时不会留下半截 json。
     *
     * @return 是否成功
     */
    public boolean save() {
        if (this.dir == null) {
            return false;
        }
        if (!this.dir.isDirectory() && !this.dir.mkdirs()) {
            return false;
        }
        final File target = new File(this.dir, FILE_NAME);
        final File tmp = new File(this.dir, FILE_NAME + ".tmp");
        Writer writer = null;
        try {
            writer = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8);
            newGson().toJson(this, writer);
            writer.flush();
            closeQuietly(writer);
            writer = null;
            // rename 覆盖：先删旧的（Android 的 File.renameTo 在目标存在时行为不定）
            if (target.exists() && !target.delete()) {
                return false;
            }
            return tmp.renameTo(target);
        } catch (Throwable ignored) {
            return false;
        } finally {
            closeQuietly(writer);
            if (tmp.exists() && !target.exists()) {
                // 失败时别留垃圾
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        }
    }

    /**
     * 把外部读进来的字段修正到合法范围。
     *
     * <p>手改过的 json、或旧版本写的配置，可能有 {@code maxMemoryMb=0}、
     * 未知 coreId 之类。这里统一兜底，避免启动时把 {@code -Xmx0m} 传给 JVM 直接崩。
     */
    private void normalize() {
        if (this.displayName == null) {
            this.displayName = "";
        }
        if (this.coreId == null) {
            this.coreId = "";
        }
        if (this.mcVersion == null) {
            this.mcVersion = "";
        }
        if (this.coreFile == null || this.coreFile.isEmpty()) {
            this.coreFile = "server.jar";
        }
        if (this.launchArgs == null) {
            this.launchArgs = new ArrayList<String>();
        }
        // 手机内存有限：低于 256 抬到 256，高于 8192 压到 8192。
        if (this.maxMemoryMb < 256) {
            this.maxMemoryMb = 256;
        } else if (this.maxMemoryMb > 8192) {
            this.maxMemoryMb = 8192;
        }
        if (this.port < 1 || this.port > 65535) {
            this.port = 25565;
        }
    }

    /**
     * 拼出启动用的参数列表（不含可执行文件名）。
     *
     * <p>两种形态：
     * <ul>
     *   <li>有 {@link #launchArgs} → 原样用它（Forge/NeoForge 走这条路，
     *       它们要用 {@code @unix_args.txt} 而不是 {@code -jar}）</li>
     *   <li>没有 → {@code -jar <coreFile> nogui}</li>
     * </ul>
     *
     * <p>★ {@code --nogui} 一定要带：不带的话服务端会尝试打开 Swing 窗口，
     * Android 上没有 AWT/Swing 的显示后端，会直接抛异常退出。
     *
     * @return 可直接交给 {@code VMLauncher.launchJVM} 的参数（JVM 参数 + 程序参数）
     */
    public List<String> buildJavaArgs() {
        final List<String> args = new ArrayList<String>();
        // ★★★ 1.6.6 实测修正：**JVM 参数必须极简，默认一个都不加**。
        //
        //   真机日志（群友提交的 qcl-server-crash-*.txt）：
        //     18:15:59  eula.txt = 存在
        //     ← 之后什么都没有，连 launchAPIInstaller 的返回码都没打印，
        //       Java 层 catch (Throwable) 也没抓到。
        //     ⇒ 这是 **native 层崩溃**（JVM 加载阶段 abort），Java 接不住。
        //
        //   参照 JarLaunchActivity（QCL 里已经能正常跑 jar 的功能）：
        //   它传给 launchAPIInstaller 的参数只有 ["java", "-jar", <path>]，
        //   一个 -Xmx 都不加。而 JREUtils.initJavaRuntime 里硬编码 dlopen 一串 .so
        //   （libawt / libfontmanager / libfreetype / libtinyiconv …），
        //   我们额外传的 -Djava.awt.headless / -Dfile.encoding 会改变它的初始化路径，
        //   极可能就是崩因。
        //
        //   ⇒ 默认只给 `-jar <coreFile> <nogui>`，与、JarLaunchActivity 完全一致。
        //     需要调内存时再由玩家显式打开 useCustomJvmArgs。
        if (this.useCustomJvmArgs) {
            args.add("-Xmx" + this.maxMemoryMb + "m");
            args.add("-Djava.awt.headless=true");
            args.add("-Dfile.encoding=UTF-8");
        }
        if (!this.launchArgs.isEmpty()) {
            args.addAll(this.launchArgs);
        } else {
            // ★ 1.6.6：Forge / NeoForge 安装完后根目录可能**没有**可 -jar 的 jar
            //   （1.17.1 起改用 @unix_args.txt）。这时必须让 ForgeLaunchResolver
            //   去磁盘上看一眼，不能盲拼 -jar。
            List<String> resolved = null;
            final boolean isForge = "forge".equals(this.coreId);
            final boolean isNeoForge = "neoforge".equals(this.coreId);
            if ((isForge || isNeoForge) && this.dir != null) {
                resolved = ForgeLaunchResolver.resolveLaunch(
                        this.dir, isNeoForge, this.mcVersion, "");
            }
            if (resolved != null && !resolved.isEmpty()) {
                args.addAll(resolved);
            } else {
                args.add("-jar");
                // ★★★ 1.6.6 实测修正：**用绝对路径，不用相对文件名**。
                //
                //   参照 JarLaunchActivity（QCL 里唯一验证过能跑 jar 的地方）：
                //   它传的是 {@code jar.getAbsolutePath()}，不是文件名。
                //
                //   原因：{@code launchAPIInstaller} 内部虽然会 {@code chdir(homeDir)}，
                //   但 JVM 解析 {@code -jar} 的相对路径依赖"启动那一刻的工作目录"，
                //   而 chdir 与 JNI 初始化之间有时序竞态 —— 真机表现就是
                //   「日志停在启动检查之后、连退出码都没有」（群友日志正是这个形态）。
                if (this.dir != null) {
                    args.add(new File(this.dir, this.coreFile).getAbsolutePath());
                } else {
                    args.add(this.coreFile);
                }
                // ★ 1.6.6：nogui 的写法按版本分界（实测结论）：
                //   1.13.2 及以前的 MinecraftServer.class 不引用 joptsimple，
                //   只认裸 `nogui`；1.14 起改用 joptsimple 解析，要写 `--nogui`。
                //   写错不会崩，但会打一条「Ignoring unknown option」的警告 ——
                //   而且某些整合服务端把未知参数当致命错误直接退出。
                args.add(noGuiArgument(this.mcVersion));
            }
        }
        return args;
    }

    /**
     * 该 MC 版本对应的「关 GUI」参数写法。
     *
     * <p>★ 分界线实测在 <b>1.14</b>：
     * <pre>
     *   ≤ 1.13.2  →  "nogui"     （裸词，位置参数）
     *   ≥ 1.14    →  "--nogui"   （joptsimple 选项）
     * </pre>
     *
     * <p>代理端（Velocity）没有 GUI 概念，传了会被当未知参数 ——
     * 由调用方（{@code ServerCore.isSupportsNoGui()}）决定要不要加。
     */
    public static String noGuiArgument(String mcVersion) {
        final int[] v = parseMc(mcVersion);
        if (v == null) {
            // 解析不了就按新版本处理：1.14+ 占绝大多数，且 --nogui 在
            // 新版本上一定不报错。
            return "--nogui";
        }
        if (v[0] != 1) {
            return "--nogui";       // 26.x 之类
        }
        return v[1] >= 14 ? "--nogui" : "nogui";
    }

    /** 解析 {@code 1.16.5} → {1,16,5}；失败返回 null。 */
    private static int[] parseMc(String mc) {
        if (mc == null || mc.isEmpty()) {
            return null;
        }
        final String[] parts = mc.split("\\.");
        if (parts.length < 2) {
            return null;
        }
        try {
            final int major = Integer.parseInt(parts[0]);
            final int minor = Integer.parseInt(parts[1]);
            final int patch = parts.length >= 3 ? Integer.parseInt(parts[2]) : 0;
            return new int[]{major, minor, patch};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 调试用：一行描述。 */
    @Override
    public String toString() {
        return String.format(Locale.ROOT, "%s(%s %s, %dMB, port %d)",
                this.displayName, this.coreId, this.mcVersion, this.maxMemoryMb, this.port);
    }

    // ---- 内部工具 ----

    private static Gson newGson() {
        // 保留 null 字段（缺字段时 Gson 用 Java 默认值，这里不额外处理）；
        // 缩进输出方便玩家手改。
        return new GsonBuilder().setPrettyPrinting().serializeNulls().create();
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (IOException ignored) {
            }
        }
    }

    /**
     * ★ 1.6.6：「用户已请求停止」标记的有效窗口 —— 5 分钟。
     *
     * <p>照 Minexa 的实测取值：服务端跑完 stop、落盘、退出可能花十几秒到几十秒，
     * 窗口必须覆盖这段延迟；取 5 分钟既足够宽，又能让「停完很久之后的真实崩溃」
     * 仍然被判成异常。
     */
    public static final long USER_STOP_GRACE_MS = 5L * 60L * 1000L;

    /** 标记「用户点了停止」（写盘，供下次读判断）。 */
    public void markUserStopRequested() {
        this.stopRequestedAtMs = System.currentTimeMillis();
        save();
    }

    /**
     * 上次退出是否属于「用户主动停止」。
     *
     * <p>用来区分「正常关服」与「崩溃」：为 true 时 UI 不该报红字。
     */
    public boolean wasUserStopped() {
        if (this.stopRequestedAtMs <= 0L) {
            return false;
        }
        return System.currentTimeMillis() - this.stopRequestedAtMs <= USER_STOP_GRACE_MS;
    }
}
