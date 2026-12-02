package com.qcl.launcher.launcher.tunnel;

import android.content.Context;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * ★★★★★ 1.6.6：【frpc 进程管理 —— 通过 libfrpcloader.so 启动】。
 *
 * <h2>进程是怎么起来的（关键，别改错）</h2>
 * <pre>
 *   ProcessBuilder(nativeLibraryDir/libfrpcloader.so, &lt;config 路径&gt;)
 *        │
 *        │  env MINESERVE_FRPC_LIB = filesDir/frpc/libfrpc.so
 *        │  env LD_LIBRARY_PATH   = engineDir:nativeLibraryDir
 *        ▼
 *   libfrpcloader.so  (可执行 PIE，在 nativeLibraryDir —— 唯一允许 exec 的位置)
 *        │
 *        │  dlopen($MINESERVE_FRPC_LIB) + dlsym("RunFrpc")
 *        ▼
 *   libfrpc.so 里的 RunFrpc(configPath)   ← 阻塞运行，进程退出即隧道停
 * </pre>
 *
 * <p><b>为什么不直接 exec libfrpc.so</b>：它在 filesDir（数据目录），
 * 而 Android 10+ 的 SELinux 禁止在 {@code app_data_file} 上
 * {@code execute_no_trans}。实测过 —— {@code chmod 755} 成功后 shell 执行
 * 仍报 {@code Permission denied}、退出码 126。
 *
 * <h2>状态推进靠日志</h2>
 * 进程起来 ≠ 隧道通了。要等 frpc 打出
 * {@code login to server success} 才算 RUNNING —— 这一步很重要，
 * 否则玩家会看到一个「显示已启动但连不上」的假状态。
 */
public final class FrpcProcessManager {

    private static final String TAG = "QCL-FrpcProc";

    /** frpc 报告隧道就绪的关键字（不同版本措辞略有差异，多认几个）。 */
    private static final String[] READY_PATTERNS = {
            "login to server success",
            "start proxy success",
            "start error",
    };

    /** 失败关键字。 */
    private static final String[] FAIL_PATTERNS = {
            "login to server failed",
            "connect to server error",
            "authorization failed",
            "token in login doesn't match",
    };

    private final Context context;
    private Process process;
    private OutputStream stdin;
    private volatile boolean running;
    private final List<String> logSnapshot = new ArrayList<>();
    private static final int LOG_MAX = 400;

    /** 状态回调。 */
    public interface StateSink {
        /**
         * @param ready    是否已就绪（收到 ready 关键字）
         * @param failed   失败原因（null 表示没失败）
         * @param exitCode 进程退出码（进程还活着时为 null）
         */
        void onState(boolean ready, String failed, Integer exitCode);
    }

    public FrpcProcessManager(Context context) {
        this.context = context.getApplicationContext();
    }

    public boolean isRunning() {
        return this.running && this.process != null && this.process.isAlive();
    }

    public List<String> logSnapshot() {
        synchronized (this.logSnapshot) {
            return new ArrayList<>(this.logSnapshot);
        }
    }

    /**
     * 启动 frpc。
     *
     * @param configFile 已写好的 frpc 配置文件
     * @param engineDir  引擎目录（放 LD_LIBRARY_PATH）
     * @param logSink    日志
     * @param stateSink  状态
     * @return null 表示进程已拉起；否则是失败原因
     */
    public String start(File configFile, File engineDir,
                        TunnelBackend.TunnelLogListener logSink, StateSink stateSink) {
        if (isRunning()) {
            return "frpc 已在运行";
        }
        if (configFile == null || !configFile.isFile()) {
            return "配置文件不存在: " + configFile;
        }

        // ---- 1) 定位 loader（必须在 nativeLibraryDir，否则不能 exec）----
        final String nativeDir = this.context.getApplicationInfo().nativeLibraryDir;
        final File loader = new File(nativeDir, "libfrpcloader.so");
        if (!loader.isFile()) {
            return "缺少 libfrpcloader.so（nativeLibraryDir=" + nativeDir
                    + "）—— 这个包可能没编进去，请更新 APK";
        }
        if (!loader.canExecute()) {
            // loader 在 lib/ 目录，理论上一定可执行；不可执行说明安装有问题
            Log.w(TAG, "libfrpcloader.so 不可执行，尝试 chmod");
            //noinspection ResultOfMethodCallIgnored
            loader.setExecutable(true, false);
        }

        // ---- 2) 引擎本体（数据目录，只能 dlopen）----
        final FrpcEngineInstaller installer = new FrpcEngineInstaller(this.context);
        if (!installer.isInstalled()) {
            return "frpc 引擎还没下载好";
        }
        final File engine = installer.engineFile();

        // ---- 3) 起进程 ----
        final List<String> cmd = new ArrayList<>();
        cmd.add(loader.getAbsolutePath());
        cmd.add(configFile.getAbsolutePath());

        final ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(configFile.getParentFile() != null
                ? configFile.getParentFile() : this.context.getFilesDir());
        pb.redirectErrorStream(true);   // stderr 合并进 stdout，一条流读完

        final java.util.Map<String, String> env = pb.environment();
        // ★ 这两个是 loader 与引擎的约定，名字不能改（见 frpcloader.c）
        env.put("MINESERVE_FRPC_LIB", engine.getAbsolutePath());
        final String ld = engineDir.getAbsolutePath() + ":" + nativeDir;
        final String oldLd = env.get("LD_LIBRARY_PATH");
        env.put("LD_LIBRARY_PATH", oldLd == null || oldLd.isEmpty() ? ld : (ld + ":" + oldLd));
        env.put("HOME", this.context.getFilesDir().getAbsolutePath());

        try {
            this.process = pb.start();
            this.stdin = this.process.getOutputStream();
            this.running = true;
        } catch (Throwable t) {
            Log.e(TAG, "拉起 frpc 失败", t);
            this.running = false;
            return "拉起 frpc 进程失败：" + t
                    + "\n（若提示 Permission denied，说明 loader 不在可执行目录）";
        }

        synchronized (this.logSnapshot) {
            this.logSnapshot.clear();
        }

        // ---- 4) 读输出，推状态 ----
        new Thread(new Runnable() {
            @Override
            public void run() {
                BufferedReader reader = null;
                boolean readySent = false;
                String failSeen = null;
                try {
                    reader = new BufferedReader(
                            new InputStreamReader(process.getInputStream(), "UTF-8"));
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (line == null) {
                            continue;
                        }
                        appendLog(line);
                        if (logSink != null) {
                            logSink.onLog("[frpc] " + line);
                        }
                        final String low = line.toLowerCase(Locale.ROOT);

                        if (!readySent) {
                            for (String p : READY_PATTERNS) {
                                if (p.equals("start error")) {
                                    continue;   // 这个单独判
                                }
                                if (low.contains(p)) {
                                    readySent = true;
                                    if (stateSink != null) {
                                        stateSink.onState(true, null, null);
                                    }
                                    break;
                                }
                            }
                        }
                        if (failSeen == null) {
                            for (String p : FAIL_PATTERNS) {
                                if (low.contains(p)) {
                                    failSeen = line.trim();
                                    break;
                                }
                            }
                            if (failSeen == null && low.contains("start error")) {
                                failSeen = line.trim();
                            }
                            if (failSeen != null && stateSink != null) {
                                stateSink.onState(false, failSeen, null);
                            }
                        }
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "读 frpc 输出结束: " + t);
                } finally {
                    if (reader != null) {
                        try { reader.close(); } catch (Throwable ignored) {}
                    }
                    int code = -1;
                    try {
                        code = process.waitFor();
                    } catch (Throwable ignored) {}
                    running = false;
                    if (stateSink != null) {
                        // ★ 主动 stop 时不要再报失败，否则玩家点了「停止」还看到红色错误
                        stateSink.onState(false, failSeen, code);
                    }
                    Log.i(TAG, "frpc 进程退出，code=" + code);
                }
            }
        }, "qcl-frpc-reader").start();

        return null;
    }

    private void appendLog(String line) {
        synchronized (this.logSnapshot) {
            this.logSnapshot.add(line);
            while (this.logSnapshot.size() > LOG_MAX) {
                this.logSnapshot.remove(0);
            }
        }
    }

    /** 停止：先尝试优雅（SIGTERM），超时再强杀。 */
    public void stop() {
        final Process p = this.process;
        this.running = false;
        if (p == null) {
            return;
        }
        try {
            // frpc 内部用 signal.Notify 监听 SIGTERM/SIGINT 并 GracefulClose，
            // 所以 destroy()（发 SIGTERM）就够了
            p.destroy();
            // 最多等 3 秒
            final long deadline = System.currentTimeMillis() + 3000L;
            while (p.isAlive() && System.currentTimeMillis() < deadline) {
                try {
                    Thread.sleep(100L);
                } catch (InterruptedException ignored) {
                    break;
                }
            }
            if (p.isAlive()) {
                Log.w(TAG, "frpc 未在 3 秒内退出，强杀");
                p.destroyForcibly();
            }
        } catch (Throwable t) {
            Log.w(TAG, "停止 frpc 出错: " + t);
        } finally {
            this.process = null;
            this.stdin = null;
        }
    }
}
