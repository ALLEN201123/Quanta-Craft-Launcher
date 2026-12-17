package com.qcl.launcher.auth;

import android.content.Context;

import com.qcl.launcher.launcher.setting.InitializeSetting;

import java.util.ArrayList;

/**
 * ★ 1.7.1：正版账号门禁（对齐 MultiMC 做法）。
 *
 * <p>规则：只有当账号列表里存在至少一个**已登录的微软正版账号**（{@code loginType == 3}）
 * 时，才允许出现 / 使用「离线账号」入口。这样离线账号不再是「未验证所有权用户的替代路径」，
 * 而是正版用户在已登录正版账号后可选的一种本地档案。
 *
 * <p>第三方账号（authlib-injector）在 1.7.1 起不提供入口 —— Minecraft 官方 AppID 审核
 * 明确不接受替代认证服务 / borrowed application ID 之类的绕过手段。
 */
public final class AccountGate {

    /** 微软正版账号的 loginType。 */
    public static final int LOGIN_TYPE_MICROSOFT = 3;

    private AccountGate() {
    }

    /** 账号列表里是否存在已登录的微软正版账号。 */
    public static boolean hasGenuineAccount(Context context) {
        return hasGenuineAccount(InitializeSetting.initializeAccounts(context));
    }

    /** 账号列表里是否存在已登录的微软正版账号（给定列表，避免重复读盘）。 */
    public static boolean hasGenuineAccount(ArrayList<Account> accounts) {
        if (accounts == null) {
            return false;
        }
        for (Account a : accounts) {
            if (a != null && a.loginType == LOGIN_TYPE_MICROSOFT) {
                return true;
            }
        }
        return false;
    }
}
