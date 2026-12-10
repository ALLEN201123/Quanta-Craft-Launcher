package com.qcl.launcher.utils;

import java.lang.reflect.Method;

/**
 * 设备端自测：直接调用真实的 {@link LocaleUtils#normalizeMinecraftLang}，
 * 把结果打到 logcat。用于验证 11w49a 修复在真实运行环境（非 JVM 模拟）里成立。
 *
 * <p>★ 这是测试用例，不进 APK 的正式逻辑；由 QCLSelfTest 通过反射调用。
 */
public final class LangSelfTest {

    private static final String TAG = "QCLSelfTest";

    /** (版本, 输入 lang, 期望输出, 说明) */
    private static final String[][] CASES = {
        // ── 本次修复目标 ──
        {"11w49a", "zh_cn", "zh_CN", "目标：11w49a 必须转大写"},
        {"11w50a", "zh_cn", "zh_CN", "目标：11w50a"},
        {"12w01a", "zh_cn", "zh_CN", "目标：12w01a"},
        // ── 闸门边界 ──
        {"11w48a", "zh_cn", "zh_cn", "11w49a 之前不动"},
        {"11w47a", "zh_CN", "zh_CN", "11w49a 之前不动"},
        {"12w03a", "zh_cn", "zh_CN", "1.1 之后 1.11 之前"},
        {"16w31a", "zh_cn", "zh_CN", "1.11 前"},
        {"16w32a", "zh_CN", "zh_cn", "1.11 首个快照"},
        // ── 回归：不能退化 ──
        {"1.0", "zh_cn", "zh_cn", "1.0 不动"},
        {"1.1", "zh_cn", "zh_CN", "1.1（2026-10-21 修过）"},
        {"1.7.10", "zh_cn", "zh_CN", "1.7.10"},
        {"1.10.2", "zh_cn", "zh_CN", "1.10.2"},
        {"1.11", "zh_CN", "zh_cn", "1.11 起小写"},
        {"1.12.2", "zh_CN", "zh_cn", "1.12.2"},
        {"1.20.6", "zh_CN", "zh_cn", "1.20.6"},
        {"26.3", "zh_CN", "zh_cn", "26.3"},
        {"26.4", "zh_CN", "zh_cn", "26.4"},
        {"26.4-fabric-0.20.1", "zh_CN", "zh_cn", "26.4 + 加载器后缀"},
        // ── 远古族不动 ──
        {"b1.7.3", "zh_cn", "zh_cn", "beta 不动"},
        {"b1.10", "zh_cn", "zh_cn", "beta 1.10 不得当成 release 1.10"},
        {"a1.2.6", "zh_cn", "zh_cn", "alpha 不动"},
        {"inf-20100327", "zh_cn", "zh_cn", "infdev 不动"},
        {"in-20100223", "zh_cn", "zh_cn", "indev 不动"},
        {"c0.30_01c", "zh_cn", "zh_cn", "classic 不动"},
        // ── 异常输入 ──
        {"", "zh_cn", "zh_cn", "空版本"},
        {"自定义整合包", "zh_cn", "zh_cn", "认不出的名字"},
        // ── 完整路径 ──
        {"/storage/emulated/0/QCL/.minecraft/versions/11w49a", "zh_cn", "zh_CN", "完整路径 + 目标版本"},
        {"/storage/emulated/0/QCL/.minecraft/versions/26.4", "zh_CN", "zh_cn", "完整路径 + 26.4"},
    };

    private LangSelfTest() {
    }

    /** 跑全部用例，返回失败数；明细写 logcat。 */
    public static int run() {
        int fail = 0;
        android.util.Log.i(TAG, "===== normalizeMinecraftLang 自测开始，共 " + CASES.length + " 例 =====");
        for (String[] c : CASES) {
            String ver = c[0];
            String in = c[1];
            String exp = c[2];
            String note = c[3];
            String got;
            try {
                got = LocaleUtils.normalizeMinecraftLang(ver, in);
            } catch (Throwable t) {
                got = "<异常:" + t.getClass().getSimpleName() + ">";
            }
            boolean ok = exp.equals(got);
            if (!ok) {
                fail++;
            }
            android.util.Log.i(TAG, String.format("%s  ver=%-50s in=%-6s exp=%-6s got=%-6s  %s",
                    ok ? "OK  " : "FAIL", ver.length() > 50 ? ver.substring(ver.length() - 50) : ver,
                    in, exp, got, note));
        }
        android.util.Log.i(TAG, "===== 自测结束：失败 " + fail + " / " + CASES.length + " =====");
        return fail;
    }

    /** 供外部通过反射调用（避免给正式代码增加调用点）。 */
    public static int runViaReflection() {
        try {
            Class<?> cls = Class.forName("com.qcl.launcher.utils.LangSelfTest");
            Method m = cls.getMethod("run");
            Object r = m.invoke(null);
            return r instanceof Integer ? (Integer) r : -1;
        } catch (Throwable t) {
            android.util.Log.e(TAG, "反射调用失败", t);
            return -1;
        }
    }
}
