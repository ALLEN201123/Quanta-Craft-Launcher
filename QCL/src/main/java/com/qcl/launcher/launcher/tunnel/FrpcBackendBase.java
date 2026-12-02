package com.qcl.launcher.launcher.tunnel;

import android.util.Log;

import java.io.File;

/**
 * ★★★★★ 1.6.6：【frp 系后端公共基类】。
 *
 * <p>三个 frp 系后端（{@link FrpBackend 自建} / {@link SakuraFrpBackend 樱花}
 * / {@link MeFrpBackend 魅frp}）的差异<b>只在「配置从哪来」</b>：
 * <ul>
 *   <li>自建 frps：玩家自己贴 frpc.toml；</li>
 *   <li>樱花 / 魅frp：拿玩家的 API token 去服务商那儿换配置。</li>
 * </ul>
 * 拿到配置之后的运行方式完全一致：写文件 → 交给
 * {@link FrpcProcessManager} 拉起 → 读输出推进状态。
 *
 * <h2>★ 三者共用同一个 frpc 进程</h2>
 * {@link FrpcProcessManager} 是单例语义（一个应用只有一个 frpc 进程），
 * 所以 Frp / SakuraFrp / MeFrp 天生互斥 —— 开一个会自动顶掉另一个。
 * 这是技术限制，不是设计缺陷：frpc 单进程只跑一份配置。
 * 但它们与 STUN、Bore、EasyTier 可以并存（不同通道）。
 */
public abstract class FrpcBackendBase implements TunnelBackend {

    private static final String TAG = "QCL-FrpBackend";

    protected final android.content.Context context;
    protected final FrpcEngineInstaller installer;
    protected final FrpcProcessManager processManager;

    private volatile TunnelState state = TunnelState.idle();
    private volatile TunnelLogListener logListener;
    private volatile boolean stoppingIntentionally;

    protected FrpcBackendBase(android.content.Context context,
                              FrpcEngineInstaller installer,
                              FrpcProcessManager processManager) {
        this.context = context;
        this.installer = installer;
        this.processManager = processManager;
    }

    @Override
    public TunnelState getState() {
        return this.state;
    }

    @Override
    public void attachLog(TunnelLogListener listener) {
        this.logListener = listener;
    }

    protected void log(String msg) {
        final TunnelLogListener l = this.logListener;
        if (l != null) {
            try { l.onLog(msg); } catch (Throwable ignored) {}
        }
        Log.i(TAG, msg);
    }

    protected void setState(TunnelState s) {
        this.state = s;
        Log.i(TAG, getId() + " → " + s);
    }

    /**
     * 准备 frpc 配置，返回配置文件。
     *
     * <p>子类实现：从玩家 profile 里取出自己关心的字段，写成一份 frpc 配置。
     *
     * @return 配置文件（已落盘）
     * @throws Exception 配置不完整时抛，带人话原因
     */
    protected abstract File prepareConfig(TunnelProfile profile) throws Exception;

    /**
     * 从配置文本里推断公网地址（给 RUNNING 状态显示用）。
     *
     * @return 形如 {@code host:port}；推断不出返回 null（会退到日志解析）
     */
    protected abstract String pendingPublicAddress(TunnelProfile profile);

    @Override
    public TunnelResult start(TunnelProfile profile) {
        if (this.state.isRunning() || this.state.isBusy()) {
            return TunnelResult.failure("这条隧道已经在运行了");
        }
        this.stoppingIntentionally = false;

        try {
            // ---- 1) 引擎 ----
            if (!this.installer.isInstalled()) {
                setState(TunnelState.preparing("正在下载 frpc 引擎（首次约 10-20 MB）…"));
                final String engErr = this.installer.ensure(new FrpcEngineInstaller.Progress() {
                    @Override
                    public void onProgress(String stage, long done, long total) {
                        final String text = total > 0 && done > 0
                                ? stage + "  " + (done * 100 / total) + "%"
                                : stage;
                        setState(TunnelState.preparing(text));
                    }
                });
                if (engErr != null) {
                    setState(TunnelState.failed(engErr));
                    return TunnelResult.failure(engErr);
                }
            }

            // ---- 2) 配置 ----
            setState(TunnelState.preparing("准备配置…"));
            final File cfg = prepareConfig(profile);
            if (cfg == null || !cfg.isFile()) {
                final String err = "配置生成失败";
                setState(TunnelState.failed(err));
                return TunnelResult.failure(err);
            }
            log("配置已写入 " + cfg);

            // ---- 3) 起进程 ----
            setState(TunnelState.starting("正在连接服务器…"));
            final String startErr = this.processManager.start(
                    cfg, this.installer.engineDir(),
                    this.logListener,
                    new FrpcProcessManager.StateSink() {
                        @Override
                        public void onState(boolean ready, String failed, Integer exitCode) {
                            if (ready) {
                                final String addr = pendingPublicAddress(profile);
                                setState(TunnelState.running(
                                        addr != null ? addr : "已连接（地址见日志）"));
                                return;
                            }
                            if (exitCode != null) {
                                // 进程退出
                                if (stoppingIntentionally) {
                                    setState(TunnelState.stopped());
                                } else {
                                    final String why = failed != null
                                            ? failed
                                            : diagnose(exitCode, processManager.logSnapshot());
                                    setState(TunnelState.failed(why));
                                }
                                return;
                            }
                            if (failed != null) {
                                setState(TunnelState.failed(failed));
                            }
                        }
                    });
            if (startErr != null) {
                setState(TunnelState.failed(startErr));
                return TunnelResult.failure(startErr);
            }

            // 进程已拉起，但还不算通 —— 等日志里的 ready 关键字
            return TunnelResult.success(null);
        } catch (Throwable t) {
            Log.e(TAG, getId() + " 启动异常", t);
            final String err = String.valueOf(t);
            setState(TunnelState.failed(err));
            return TunnelResult.failure(err);
        }
    }

    @Override
    public void stop() {
        this.stoppingIntentionally = true;
        try {
            this.processManager.stop();
        } catch (Throwable t) {
            Log.w(TAG, "停止出错: " + t);
        }
        setState(TunnelState.stopped());
    }

    /**
     * 进程异常退出时，把最后几行日志整理成一句人话。
     *
     * <p>frpc 的原始报错对玩家没意义（英文 + 术语），这里做一次归类。
     */
    protected static String diagnose(int exitCode, java.util.List<String> logs) {
        final StringBuilder all = new StringBuilder();
        if (logs != null) {
            for (String l : logs) {
                all.append(l).append('\n');
            }
        }
        final String s = all.toString().toLowerCase(java.util.Locale.ROOT);

        if (s.contains("token in login doesn't match")
                || s.contains("authorization failed")) {
            return "认证失败：token 不对，请检查服务商面板里的 token";
        }
        if (s.contains("login to server failed")) {
            return "登录 frps 失败：服务器地址/端口可能填错，或被防火墙挡住";
        }
        if (s.contains("connect to server error")) {
            return "连不上 frps 服务器：检查地址、端口、网络";
        }
        if (s.contains("port already used")) {
            return "远程端口已被占用：换一个远程端口";
        }
        if (s.contains("permission denied")) {
            return "权限被拒：frpc 引擎可能没装好，或 loader 不在可执行目录";
        }
        if (s.contains("no such file")) {
            return "找不到文件：配置文件可能已损坏，重新生成一次";
        }
        return "frpc 退出（code=" + exitCode + "）。最后输出：\n"
                + tail(logs, 6);
    }

    private static String tail(java.util.List<String> logs, int n) {
        if (logs == null || logs.isEmpty()) {
            return "（无输出）";
        }
        final int from = Math.max(0, logs.size() - n);
        final StringBuilder sb = new StringBuilder();
        for (int i = from; i < logs.size(); i++) {
            sb.append("  ").append(logs.get(i)).append('\n');
        }
        return sb.toString().trim();
    }

    /** 配置存放目录：{@code <filesDir>/tunnel/}。 */
    protected File tunnelDir() {
        final File d = new File(this.context.getFilesDir(), "tunnel");
        if (!d.isDirectory() && !d.mkdirs()) {
            Log.w(TAG, "建不了 tunnel 目录: " + d);
        }
        return d;
    }
}
