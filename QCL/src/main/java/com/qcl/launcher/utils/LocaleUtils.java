package com.qcl.launcher.utils;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.LocaleList;
import java.util.Locale;

/* loaded from: classes2.dex */
public class LocaleUtils {

    /** 语言码大小写策略：不动（太老 / 认不出）。 */
    private static final int LANG_CASE_SKIP = 0;
    /** 语言码大小写策略：地区码转**大写**（{@code zh_CN}），11w49a ~ 1.11 之前。 */
    private static final int LANG_CASE_UPPER = 1;
    /** 语言码大小写策略：地区码转**小写**（{@code zh_cn}），1.11 起。 */
    private static final int LANG_CASE_LOWER = 2;

    public static boolean isChinese(Context context) {
        int i = context.getSharedPreferences("lang", 0).getInt("lang", 0);
        // ★★★★★ 2026-10-11 修（用户实测「下载页里的模组一个中文也没有」）：
        //   原来这里写的是 `getSystemLocale() == Locale.CHINA` ——
        //   用 **`==` 比较 Locale 对象引用**！而 Locale.CHINA 只是个静态单例，
        //   getSystemLocale() 返回的通常是**另一个实例**（国产 ROM / 模拟器上尤其常见，
        //   形如 zh_CN_#Hans、zh-Hans-CN 等），引用不同 ⇒ **永远返回 false**
        //   ⇒ 判定成"非中文环境" ⇒ 调用方（DownloadResourceAdapter.displayTitleWithEn 等）
        //   直接短路返回英文，**压根不去查那张已加载好的 31062 条翻译表**。
        //   实测证据（logcat）：`slug=sodium title=Sodium isChinese=false trans=ok`
        //   —— 表是 ok 的，却被这个判定挡住了。
        //
        //   现在改成**按语言代码判断**（zh / zh_CN / zh_TW / zh-Hans… 都算中文），
        //   不再依赖对象引用。
        if (i == 2 || i == 3) {
            return true;    // 玩家在设置里显式选了简中 / 繁中
        }
        if (i == 1) {
            return false;   // 玩家显式选了英文
        }
        try {
            Locale sys = getSystemLocale();
            if (sys == null) {
                return false;
            }
            String lang = sys.getLanguage();
            return lang != null && "zh".equalsIgnoreCase(lang);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static String getMinecraftLang(Context context) {
        int i = context.getSharedPreferences("lang", 0).getInt("lang", 0);
        if (i == 1) {
            return "en_us";
        }
        if (i == 2) {
            return "zh_cn";
        }
        if (i == 3) {
            return "zh_tw";
        }
        Locale systemLocale = getSystemLocale();
        return Locale.SIMPLIFIED_CHINESE.getLanguage().equals(systemLocale.getLanguage()) ? "zh_cn" : Locale.TRADITIONAL_CHINESE.getLanguage().equals(systemLocale.getLanguage()) ? "zh_tw" : "en_us";
    }

    /**
     * 按 MC 版本规范语言代码的大小写（对齐 FCL {@code FCLGameLauncher.fixLang}）：
     * 远古/低版本（< 1.11）要求地区码**大写**（{@code zh_CN}），1.11 起改为**小写**（{@code zh_cn}）；
     * 11w49a 以前的版本不动。
     *
     * ★★★★★ 2026-12-10 修：**11w49a / 11w50a / 12w01a 起不来**（对齐 FCL commit 3dc17ff，
     *      对应 FCL issue #2033「1.1 快照的 11w49a~12w01a 无法正常启动」）。
     *
     * <p>旧实现用正则 {@code (\d+)\.(\d+)} 解析版本号，而 {@code 11w49a} 这种**快照号没有点号**
     * ⇒ 匹配失败 ⇒ {@code parseMcVersion} 返回 0.0 ⇒ {@code v <= 0.0} 成立 ⇒ **直接 return lang**，
     * 语言码完全不规范化。于是 {@code options.txt} 里若是小写 {@code zh_cn}（新版本首次启动
     * 由 {@link #getMinecraftLang} 写入的就是小写），这几版 jar 只认大写 {@code zh_CN}
     * ⇒ 读不到语言文件 ⇒ 卡在 Mojang 图标 / 起不来。
     *
     * <p>为什么阈值是 <b>11w49a</b> 而不是 1.1（FCL 的同一处改动）：
     * 按官方版本顺序表，{@code 1.0 → 11w47a → 11w48a → 11w49a → 11w50a → 12w01a → 1.1 → 12w03a…}
     * —— <b>11w49a 是语言系统改制的那一版</b>，也是这几版开始认「语言_地区」双段格式；
     * 而 1.1 正式版反而排在 12w01a 之后，所以「< 1.1 就跳过」的旧闸门把这三版一起误伤了。
     * 12w03a 起本来就在 1.1 之后，旧闸门没拦住，故**受影响区间恰好就是这三版**。
     *
     * @param versionId 版本目录名，如 "1.20.6"、"b1.7.3"、"1.12.2-forge-xx"、"11w49a"、"26.4-fabric-0.20.1"
     */
    public static String normalizeMinecraftLang(String versionId, String lang) {
        if (lang == null) {
            return null;
        }
        String[] parts = lang.split("_", 2);
        if (parts.length != 2) {
            return lang;
        }
        int mode = langCaseMode(versionId);
        if (mode == LANG_CASE_SKIP) {
            return lang;            // 太老 / 认不出：不动（宁可不改，也不瞎改）
        }
        boolean toUpper = mode == LANG_CASE_UPPER;
        return parts[0] + "_" + (toUpper
                ? parts[1].toUpperCase(Locale.ROOT)
                : parts[1].toLowerCase(Locale.ROOT));
    }

    /**
     * 语言码大小写策略（三态）。
     *
     * <p>编码思路：不做「快照 ↔ 正式版」的混合数值比较（两种编号体系尺度不同，混比必错），
     * 而是**按版本族分别判断**——这正是 FCL 用 {@code GameVersionNumber.Type} 隔离跨类型比较的做法。
     *
     * <table border="1">
     * <tr><th>输入</th><th>判定</th><th>返回</th></tr>
     * <tr><td>{@code 1.0} / {@code b1.7.3} / {@code a1.2.6} / {@code inf-20100327} / 认不出</td><td>太老</td><td>SKIP</td></tr>
     * <tr><td>快照 {@code 11w47a}、{@code 11w48a}</td><td>早于 11w49a</td><td>SKIP</td></tr>
     * <tr><td>快照 {@code 11w49a} ~ {@code 15wxx}</td><td>11w49a 之后、1.11 之前</td><td>UPPER</td></tr>
     * <tr><td>快照 {@code 16w32a} 起</td><td>1.11 起</td><td>LOWER</td></tr>
     * <tr><td>正式版 {@code 1.1} ~ {@code 1.10.x}</td><td>1.11 之前</td><td>UPPER</td></tr>
     * <tr><td>正式版 {@code 1.11} 起（含 26.x）</td><td>1.11 之后</td><td>LOWER</td></tr>
     * </table>
     *
     * <p>★ 1.11 的分界点：正式版 1.11 发布于 2016-11-14，其首个快照为 <b>16w32a</b>（2016-08-10），
     * 故此前的快照仍按大写处理。
     */
    private static int langCaseMode(String versionId) {
        if (versionId == null) {
            return LANG_CASE_SKIP;
        }
        String s = versionId.trim();
        // 带路径时只取最后一段（项目铁律：currentVersion 存的是完整路径）
        int slash = Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\'));
        if (slash >= 0 && slash < s.length() - 1) {
            s = s.substring(slash + 1);
        }
        if (s.isEmpty()) {
            return LANG_CASE_SKIP;
        }

        try {
            // ① 快照：11w49a / 12w01a / 16w32a（2 位年 + 'w' + 2 位周 + 字母）
            java.util.regex.Matcher ms = java.util.regex.Pattern
                    .compile("^(\\d{2})w(\\d{2})[a-z]").matcher(s);
            if (ms.find()) {
                int year = Integer.parseInt(ms.group(1));
                int week = Integer.parseInt(ms.group(2));
                if (year < 11 || (year == 11 && week < 49)) {
                    return LANG_CASE_SKIP;        // 11w49a 之前：语言系统尚未改制
                }
                if (year < 16 || (year == 16 && week < 32)) {
                    return LANG_CASE_UPPER;       // 11w49a ~ 16w31a：大写
                }
                return LANG_CASE_LOWER;           // 16w32a 起（1.11 时代）：小写
            }

            // ② 远古：a1.2.6 / b1.7.3 / c0.30_01c / in-20100223 / inf-20100327 / rd-132211
            //   ★ 这一族语言文件格式与 1.1+ 不同，**统一不动**。
            //     历史实现里 b1.7.3 会被 (\d+)\.(\d+) 解析成 1.07 而走大写分支（碰巧无害），
            //     但那是巧合不是设计 —— b1.10 会被解析成 1.10，语义完全不同，必须隔绝。
            if (s.matches("^(a|b|c|i|r)[0-9a-z._-]*$")) {
                return LANG_CASE_SKIP;
            }

            // ③ 正式版：1.11 / 1.20.6 / 26.4（兼容 "1.12.2-forge-xx"、"26.4-fabric-0.20.1" 这类目录名）
            java.util.regex.Matcher mr = java.util.regex.Pattern
                    .compile("^(\\d+)\\.(\\d+)").matcher(s);
            if (mr.find()) {
                int major = Integer.parseInt(mr.group(1));
                int minor = Integer.parseInt(mr.group(2));
                if (major < 1) {
                    return LANG_CASE_SKIP;        // 0.x
                }
                if (major == 1 && minor < 1) {
                    return LANG_CASE_SKIP;        // 1.0 及以前
                }
                if (major == 1 && minor < 11) {
                    return LANG_CASE_UPPER;       // 1.1 ~ 1.10.x
                }
                return LANG_CASE_LOWER;           // 1.11+ / 26.x
            }
        } catch (Throwable ignored) {
        }

        return LANG_CASE_SKIP;   // 认不出的格式：不动
    }

    public static boolean isSimplifiedChinese(Context context) {
        return "zh_cn".equals(getMinecraftLang(context));
    }

    public static Context setLanguage(Context context) {
        return updateResources(context, context.getSharedPreferences("lang", 0).getInt("lang", 0));
    }

    public static void changeLanguage(Context context, int i) {
        SharedPreferences.Editor edit = context.getSharedPreferences("lang", 0).edit();
        edit.putInt("lang", i);
        edit.apply();
    }

    private static Context updateResources(Context context, int i) {
        Locale locale = getLocale(i);
        Configuration configuration = context.getResources().getConfiguration();
        configuration.setLocale(locale);
        configuration.setLocales(new LocaleList(locale));
        return context.createConfigurationContext(configuration);
    }

    private static Locale getLocale(int i) {
        if (i == 1) {
            return Locale.ENGLISH;
        }
        if (i == 2) {
            return Locale.CHINA;
        }
        if (i == 3) {
            return Locale.TAIWAN;
        }
        return getSystemLocale();
    }

    public static Locale getSystemLocale() {
        return LocaleList.getDefault().get(0);
    }
}
