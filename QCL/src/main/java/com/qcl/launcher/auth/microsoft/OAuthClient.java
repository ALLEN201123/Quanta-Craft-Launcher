package com.qcl.launcher.auth.microsoft;

import android.content.Context;

import com.qcl.launcher.R;
import com.qcl.launcher.launcher.QCLApplication;

/**
 * ★ 1.7.1：微软 OAuth client_id 的运行时读取点。
 *
 * <p>值由 {@code QCL/build.gradle} 的 {@code resValue("string","oauth_api_key", ...)} 在构建期注入
 * （来自环境变量 {@code OAUTH_API_KEY} 或 {@code local.properties} 的 {@code oauth.api.key}，
 * 照 FCL 的做法）。源码里不再硬编码 client_id。
 */
public final class OAuthClient {

    private OAuthClient() {
    }

    /** 当前构建注入的 OAuth client_id；读不到时返回空串（调用方按未配置处理）。 */
    public static String clientId() {
        try {
            Context c = QCLApplication.getContext();
            if (c == null) {
                return "";
            }
            String v = c.getString(R.string.oauth_api_key);
            return v == null ? "" : v.trim();
        } catch (Throwable ignored) {
            return "";
        }
    }
}
