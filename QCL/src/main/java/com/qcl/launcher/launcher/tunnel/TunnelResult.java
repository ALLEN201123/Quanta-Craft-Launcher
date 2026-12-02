package com.qcl.launcher.launcher.tunnel;

/**
 * ★ 1.6.6：隧道启动结果。
 */
public final class TunnelResult {

    public final boolean ok;
    /** 公网地址（成功时）。 */
    public final String publicAddress;
    /** 失败原因（失败时，给人看）。 */
    public final String error;

    private TunnelResult(boolean ok, String publicAddress, String error) {
        this.ok = ok;
        this.publicAddress = publicAddress;
        this.error = error;
    }

    public static TunnelResult success(String address) {
        return new TunnelResult(true, address, null);
    }

    public static TunnelResult failure(String reason) {
        return new TunnelResult(false, null, reason == null ? "未知错误" : reason);
    }
}
