package com.qcl.launcher.launcher.server;

import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * ★ 1.6.6：【Forge / NeoForge 安装器执行器】。
 *
 * <p>Forge 与 NeoForge 都只发布 **installer.jar**，必须先在本地跑一遍
 * {@code java -jar installer.jar --installServer} 才会生成
 * {@code libraries/} 与启动参数文件。<b>没有跑安装器 = 装完了也用不了</b>，
 * 这是之前「NeoForge 装不了」的真正原因（不是网络问题）。
 *
 * <h2>为什么要用 QCL 自己的 JRE 跑，而不是 ProcessBuilder 起个 java</h2>
 * Android 上没有独立的 {@code java} 可执行文件 —— Pojav 的 JRE 是靠
 * {@code VMLauncher.launchJVM()} 在<b>本进程内</b>创建 JVM 的。
 * 所以「跑安装器」这件事本身也要走 {@code JREUtils.launchAPIInstaller}，
 * 和启动服务端是同一条路。
 *
 * <h2>★ 一个进程只能启一次 JVM</h2>
 * {@code JLI_Launch} 在进程内创建 JVM，同一进程重复调用会失败。
 * 因此<b>安装和服务端运行不能在同一次会话里连续做</b>：
 * 装完必须让用户重开 App（或进独立子进程）再启动服务端。
 * 本类只负责「装」，装完把启动参数写回配置，由下一次启动去跑。
 *
 * <h2>镜像重写（本机实测必须）</h2>
 * installer 内部的 {@code mirrorList} 写的是
 * {@code https://mirrors.neoforged.net}，而本机 DNS 把这个域名污染到了
 * Facebook 的 IP 段，连接必超时。实测可用的替代是
 * {@code https://bmclapi2.bangbang93.com/maven}（同一个 Maven 布局，200 可下）。
 *
 * <p>★ 所以本类在跑 installer 前会写一个 {@code mirrors.properties} 到服务端目录，
 * 并通过 {@code -Dmaven.repo.local} / {@code -Dneoforged.mirror} 之类的属性
 * 尽量把 installer 的下载导向可用镜像。installer 认哪个属性<b>无法保证</b>
 * （它内部用的是自带的下载器），因此<b>下载失败时会给出明确提示</b>，
 * 不做「假装成功」。
 */
public final class ServerInstallerRunner {

    private static final String TAG = "QCL-ServerInstaller";

    /** installer 跑完后生成的标记文件 —— 用它判断「装过了」。 */
    public static final String INSTALLED_MARKER = ".qcl-installer-done";

    private ServerInstallerRunner() {
    }

    /** 安装结果。 */
    public static final class Result {
        public final boolean ok;
        public final String message;
        /** 装完后解析出的启动参数（可能为空，由 ForgeLaunchResolver 再兜底）。 */
        public final List<String> launchArgs;

        Result(boolean ok, String message, List<String> launchArgs) {
            this.ok = ok;
            this.message = message;
            this.launchArgs = launchArgs == null ? new ArrayList<String>() : launchArgs;
        }
    }

    /**
     * 这个服务端是否已经跑过安装器。
     *
     * <p>判断依据：有标记文件，<b>或者</b>已经有 {@code libraries/} 目录
     * （老版本装的、标记文件被删了也能认出）。
     */
    public static boolean isInstalled(File serverDir) {
        if (serverDir == null || !serverDir.isDirectory()) {
            return false;
        }
        if (new File(serverDir, INSTALLED_MARKER).isFile()) {
            return true;
        }
        final File libs = new File(serverDir, "libraries");
        return libs.isDirectory() && libs.list() != null && libs.list().length > 0;
    }

    /**
     * 拼出跑 installer 用的 JVM 参数。
     *
     * <p>★ 参数形态照 Minexa（MineServe Mobile）的实测做法：
     * <pre>
     *   java -jar &lt;installer&gt; --installServer &lt;serverDir 绝对路径&gt; [--mirror &lt;url&gt;]
     * </pre>
     * 注意 {@code --installServer} 后面<b>要跟目标目录</b>：
     * 虽然 installer 默认装到当前工作目录（我们的 chdir 已经指到服务端目录），
     * 但显式给一次更稳 —— Minexa 就是这么传的，而且部分版本只认这个参数。
     *
     * <p>★ {@code --mirror} 是 Minexa 验证过的镜像覆盖开关（它自己用这个参数
     * 把下载导向镜像）。本机 {@code mirrors.neoforged.net} 被 DNS 污染，
     * 实测 {@code https://bmclapi2.bangbang93.com/maven} 可下，所以默认带上它。
     *
     * @param installerJar installer 的文件名（在服务端目录内）
     * @param serverDirAbs 服务端目录绝对路径（作为 --installServer 的值）
     * @param mirrorUrl    镜像地址；传 null 则不带 --mirror
     * @return 可直接交给 VMLauncher 的参数（不含 "java" 占位）
     */
    public static List<String> buildInstallerArgs(String installerJar, String serverDirAbs,
                                                  String mirrorUrl) {
        final List<String> args = new ArrayList<String>();
        // ★★★ 1.6.6 实测修正：**安装器也不能带 -Xmx / -D 参数**。
        //
        //   真机日志（neoforge 1.21.1 的 qcl-server-crash）：
        //     19:49:10  命令: [java, -Xmx1024m, -Djava.awt.headless=true,
        //                       -Dfile.encoding=UTF-8, -jar, neoforge-…-installer.jar,
        //                       --installServer, …, --mirror, …]
        //     19:49:24  （又一次，同样停在命令打印之后，没有「安装器退出码」）
        //   ⇒ 与 Fabric 那次同一个形态：**launchAPIInstaller 在 native 层崩了**。
        //
        //   而 JarLaunchActivity（QCL 里唯一验证过能跑 jar 的）传的是
        //   `["java", "-jar", <绝对路径>]` —— **一个 JVM 参数都没有**。
        //   JREUtils.initJavaRuntime 里硬编码 dlopen 一串 .so，
        //   额外的 -Xmx / -Djava.awt.headless 会改变它的初始化路径。
        //
        //   ⇒ 现在只给 `-jar <installer> --installServer <dir> [--mirror <url>]`。
        args.add("-jar");
        args.add(installerJar);
        args.add("--installServer");
        if (serverDirAbs != null && !serverDirAbs.isEmpty()) {
            args.add(serverDirAbs);
        }
        if (mirrorUrl != null && !mirrorUrl.isEmpty()) {
            args.add("--mirror");
            args.add(mirrorUrl);
        }
        return args;
    }

    /**
     * 默认镜像：BMCLAPI 的 Maven 代理。
     *
     * <p>实测（2026-11-20）：
     * <pre>
     *   mirrors.neoforged.net      → 超时（DNS 解析到 Facebook IP 段）
     *   maven.neoforged.net        → 连接被强制关闭
     *   bmclapi2/maven/            → 200 ✅
     *   maven.aliyun（公共代理）    → 404
     * </pre>
     */
    public static final String DEFAULT_MIRROR = "https://bmclapi2.bangbang93.com/maven";

    /**
     * 写一个 mirrors 提示文件，尽量把 installer 的下载导向可用镜像。
     *
     * <p><b>这是尽力而为</b>：installer 内部下载器认不认这个文件无法保证。
     * 写它的价值是——某些版本的 installer 会读同目录下的
     * {@code mirrors.properties}；不读也无害。
     *
     * <p>★ 真正稳的做法是「下载不到就明确报错，让玩家挂代理」，
     * 而不是默默失败后让玩家面对一个装了一半的目录。
     *
     * @return 是否写入成功（失败不影响主流程）
     */
    public static boolean writeMirrorHint(File serverDir) {
        if (serverDir == null || !serverDir.isDirectory()) {
            return false;
        }
        final File f = new File(serverDir, "mirrors.properties");
        OutputStream out = null;
        try {
            out = new FileOutputStream(f);
            final String content =
                    "# QCL 1.6.6 自动生成：Forge/NeoForge installer 的镜像提示\n"
                    + "# 本机 maven.neoforged.net / mirrors.neoforged.net 被 DNS 污染，\n"
                    + "# 实测可用的是 BMCLAPI 的 Maven 代理。\n"
                    + "mirror=https://bmclapi2.bangbang93.com/maven\n"
                    + "maven=https://bmclapi2.bangbang93.com/maven\n";
            out.write(content.getBytes("UTF-8"));
            out.flush();
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "写 mirrors.properties 失败: " + t);
            return false;
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    /** 写安装完成标记。 */
    public static boolean markInstalled(File serverDir) {
        if (serverDir == null || !serverDir.isDirectory()) {
            return false;
        }
        OutputStream out = null;
        try {
            out = new FileOutputStream(new File(serverDir, INSTALLED_MARKER));
            out.write(String.valueOf(System.currentTimeMillis()).getBytes("UTF-8"));
            out.flush();
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    /**
     * 安装完成后，把「该怎么启动」推导出来并整理成 {@link Result}。
     *
     * <p>由调用方在 installer 成功退出后调用。
     *
     * @param serverDir  服务端目录
     * @param isNeoForge true = NeoForge
     * @param mcVersion  MC 版本
     * @param coreVer    Forge/NeoForge 版本
     */
    public static Result finish(File serverDir, boolean isNeoForge,
                                String mcVersion, String coreVer) {
        final List<String> args = ForgeLaunchResolver.resolveLaunch(
                serverDir, isNeoForge, mcVersion, coreVer);
        if (args == null || args.isEmpty()) {
            return new Result(false,
                    "安装器跑完了，但在目录里既找不到 args 文件也找不到可启动的 jar。"
                            + "请把整个目录拷到电脑上跑一次 installer 确认，"
                            + "或改用 Paper / Fabric 核心。", null);
        }
        markInstalled(serverDir);
        return new Result(true, "安装完成", args);
    }
}
