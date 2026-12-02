package com.qcl.launcher.launcher.tunnel;

/**
 * ★ 1.6.6：隧道运行状态。
 *
 * <p>状态机（与 Minexa 的 TunnelStatus 对齐，便于移植判断逻辑）：
 * <pre>
 *   IDLE ──start()──> PREPARING ──> STARTING ──> RUNNING
 *                        │             │            │
 *                        └──> FAILED <─┘            │
 *                                             stop()│
 *                                                   ▼
 *                                               STOPPED
 * </pre>
 */
public final class TunnelState {

    public enum Status {
        /** 没启动。 */
        IDLE,
        /** 正在下载引擎 / 写配置。 */
        PREPARING,
        /** 进程已拉起，等它报告就绪。 */
        STARTING,
        /** 隧道已通，公网地址可用。 */
        RUNNING,
        /** 玩家主动停止。 */
        STOPPED,
        /** 失败（带原因）。 */
        FAILED
    }

    public final Status status;
    /** 公网地址，形如 {@code tcp://1.2.3.4:25565}；未就绪时为 null。 */
    public final String publicAddress;
    /** 失败原因（给玩家看的人话）。 */
    public final String errorMessage;
    /** 进度文字（PREPARING / STARTING 时显示）。 */
    public final String progressText;

    private TunnelState(Status status, String publicAddress,
                        String errorMessage, String progressText) {
        this.status = status;
        this.publicAddress = publicAddress;
        this.errorMessage = errorMessage;
        this.progressText = progressText;
    }

    public static TunnelState idle() {
        return new TunnelState(Status.IDLE, null, null, null);
    }

    public static TunnelState preparing(String text) {
        return new TunnelState(Status.PREPARING, null, null, text);
    }

    public static TunnelState starting(String text) {
        return new TunnelState(Status.STARTING, null, null, text);
    }

    public static TunnelState running(String address) {
        return new TunnelState(Status.RUNNING, address, null, null);
    }

    public static TunnelState stopped() {
        return new TunnelState(Status.STOPPED, null, null, null);
    }

    public static TunnelState failed(String reason) {
        return new TunnelState(Status.FAILED, null,
                reason == null ? "未知错误" : reason, null);
    }

    public boolean isRunning() {
        return this.status == Status.RUNNING;
    }

    public boolean isBusy() {
        return this.status == Status.PREPARING || this.status == Status.STARTING;
    }

    @Override
    public String toString() {
        return "TunnelState{" + this.status
                + (this.publicAddress != null ? ", " + this.publicAddress : "")
                + (this.errorMessage != null ? ", err=" + this.errorMessage : "")
                + (this.progressText != null ? ", " + this.progressText : "")
                + "}";
    }
}
