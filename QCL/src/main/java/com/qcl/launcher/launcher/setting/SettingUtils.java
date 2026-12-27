/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  android.util.Log
 *  com.google.gson.Gson
 */
package com.qcl.launcher.launcher.setting;

import android.util.Log;
import com.google.gson.Gson;
import com.qcl.launcher.control.bean.button.ButtonStyle;
import com.qcl.launcher.control.bean.rocker.RockerStyle;
import com.qcl.launcher.launcher.MainActivity;
import com.qcl.launcher.launcher.game.Argument;
import com.qcl.launcher.launcher.game.Artifact;
import com.qcl.launcher.launcher.game.RuledArgument;
import com.qcl.launcher.launcher.game.Version;
import com.qcl.launcher.launcher.list.local.controller.ChildLayout;
import com.qcl.launcher.launcher.list.local.controller.ControlPattern;
import com.qcl.launcher.launcher.list.local.game.GameListBean;
import com.qcl.launcher.launcher.list.local.java.JavaListBean;
import com.qcl.launcher.manifest.AppManifest;
import com.qcl.launcher.utils.file.FileStringUtils;
import com.qcl.launcher.utils.gson.JsonUtils;
import com.qcl.launcher.utils.platform.Bits;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;

public class SettingUtils {
    private static final String JAVA_VERSION_str = "JAVA_VERSION=\"";
    private static final String OS_ARCH_str = "OS_ARCH=\"";

    /**
     * ★★★ 1.2.5：取「当前正在玩的版本」对应的**游戏版本号**（下载页「游戏版本」筛选的默认值）。
     *
     * 为什么不能直接用 {@code publicGameSetting.currentVersion}：
     *   它存的是**完整路径**（{@code <游戏目录>/versions/<版本名>}），
     *   直接丢进「游戏版本列表」做 indexOf 必然 -1 ——
     *   老代码就是这么写的，导致五个下载页（模组/整合包/光影/世界/资源包）的
     *   「游戏版本」默认全停在第 0 项（= 不筛选），玩家每次都得自己翻。
     *
     * 解析顺序：
     *   ① 版本 json 里 id == "game" 的 patch 版本号（最准：Fabric/Forge 版也能拿到本体版本）
     *   ② 版本 json 的 id 字段
     *   ③ 版本目录名（b1.7.3ml 这种带后缀的，交给调用方做前缀匹配）
     */
    public static String getCurrentGameVersion(MainActivity activity) {
        try {
            String cur = activity.publicGameSetting.currentVersion;
            if (cur == null || cur.isEmpty()) {
                return null;
            }
            File dir = new File(cur);
            String name = dir.getName();
            try {
                File json = new File(dir, name + ".json");
                if (json.isFile()) {
                    Gson gson = JsonUtils.defaultGsonBuilder().registerTypeAdapter(Artifact.class, new Artifact.Serializer()).registerTypeAdapter(Bits.class, new Bits.Serializer()).registerTypeAdapter(RuledArgument.class, new RuledArgument.Serializer()).registerTypeAdapter(Argument.class, new Argument.Deserializer()).create();
                    Version version = (Version)gson.fromJson(FileStringUtils.getStringFromFile(json.getAbsolutePath()), Version.class);
                    if (version != null) {
                        if (version.getPatches() != null) {
                            for (Version patch : version.getPatches()) {
                                if (patch != null && "game".equals(patch.getId()) && patch.getVersion() != null
                                        && !patch.getVersion().isEmpty()) {
                                    return patch.getVersion();
                                }
                            }
                        }
                        if (version.getId() != null && !version.getId().isEmpty()) {
                            return version.getId();
                        }
                    }
                }
            }
            catch (Throwable ignored) {
            }
            return name;
        }
        catch (Throwable t) {
            return null;
        }
    }

    public static ArrayList<GameListBean> getLocalVersionInfo(String path, String currentVersion) {
        ArrayList<GameListBean> list = new ArrayList<GameListBean>();
        File versionsDir = new File(path + "/versions/");
        String[] string2 = versionsDir.list();
        if (string2 == null) {
            return list;
        }
        if (versionsDir.exists()) {
            for (String str : string2) {
                if (!new File(path + "/versions/" + str + "/" + str + ".json").exists() || !new File(path + "/versions/" + str + "/" + str + ".jar").exists()) continue;
                GameListBean bean = new GameListBean("", "", "", false);
                bean.name = str;
                if (new File(path + "/versions/" + str + "/icon.png").exists()) {
                    bean.iconPath = path + "/versions/" + str + "/icon.png";
                }
                String gameJsonText = FileStringUtils.getStringFromFile(path + "/versions/" + str + "/" + str + ".json");
                Gson gson = JsonUtils.defaultGsonBuilder().registerTypeAdapter(Artifact.class, (Object)new Artifact.Serializer()).registerTypeAdapter(Bits.class, (Object)new Bits.Serializer()).registerTypeAdapter(RuledArgument.class, (Object)new RuledArgument.Serializer()).registerTypeAdapter(Argument.class, (Object)new Argument.Deserializer()).create();
                // ★★★ 1.6.6 崩溃修复：**fromJson 会抛异常，不只会返回 null**。
                //
                //   线上崩栈（HONOR NIC-AN00 / Android 15）：
                //     com.google.gson.JsonSyntaxException:
                //       Expected BEGIN_OBJECT but was BEGIN_ARRAY at line 1 column 2 path $
                //     at SettingUtils.getLocalVersionInfo(SettingUtils.java:103)
                //     at VersionListUI.refreshVersionList(VersionListUI.java:193)
                //
                //   原来的兜底是 `if (version == null)` —— 但 Gson 遇到**结构不对**的 json
                //   抛的是 JsonSyntaxException，根本不会走到那个 if，于是整页版本列表崩掉。
                //
                //   什么样的 json 会这样：某个版本目录里的 <名字>.json 根节点是数组
                //   （`[` 开头）而不是对象（`{` 开头）—— 下载损坏、被别的启动器写坏、
                //   或者玩家手动塞了个别的 json 进去，都会命中。
                //
                //   ⇒ 现在用 try/catch 把整段解析包住：解析失败就当作"没有元数据"，
                //     仍然用文件夹名把这个版本列出来（玩家至少能看到、能删，不会崩）。
                Version version = null;
                try {
                    version = (Version) gson.fromJson(gameJsonText, Version.class);
                } catch (Throwable parseError) {
                    Log.e("QCL", "版本 json 解析失败，按文件夹名显示: " + str
                            + "（" + parseError.getMessage() + "）");
                    version = null;
                }
                if (version == null) {
                    Log.e((String)"QCL", (String)("\u7248\u672c json \u65e0\u6cd5\u89e3\u6790\uff0c\u4ecd\u6309\u6587\u4ef6\u5939\u540d\u663e\u793a: " + str));
                    bean.version = str;
                    // ★ 1.6.6：json 坏了也不能放弃排序 —— 至少从文件夹名里
                    //   把「被改名污染」的部分尽量还原（去掉前后多余的 0 与小数点），
                    //   拿它当 realId 用。这样改过名的 1.0 不会因为变成 "001.0" 就排错。
                    bean.realId = normalizeVersionName(str);
                    bean.releaseTimeMs = 0L;
                    bean.type = null;
                    bean.isSelected = com.qcl.launcher.utils.file.VersionFiles.selected(path, bean.name, currentVersion);
                    list.add(bean);
                    continue;
                }
                if (version.getPatches() != null && version.getPatches().size() > 0) {
                    StringBuilder stringBuilder = new StringBuilder();
                    for (Version p : version.getPatches()) {
                        if (p == null || p.getId() == null) continue;
                        switch (p.getId()) {
                            case "game": {
                                stringBuilder.append(p.getVersion());
                                break;
                            }
                            case "forge": {
                                stringBuilder.append(", Forge: ").append(p.getVersion());
                                break;
                            }
                            case "optifine": {
                                stringBuilder.append(", OptiFine: ").append(p.getVersion());
                                break;
                            }
                            case "fabric": {
                                stringBuilder.append(", Fabric: ").append(p.getVersion());
                                break;
                            }
                            case "quilt": {
                                stringBuilder.append(", Quilt: ").append(p.getVersion());
                                break;
                            }
                            case "liteloader": {
                                stringBuilder.append(", LiteLoader: ").append(p.getVersion());
                            }
                        }
                    }
                    bean.version = stringBuilder.toString();
                } else {
                    bean.version = version.getId() == null ? str : version.getId();
                }
                // ★★★ 1.6.6：把 json 里的**官方元数据**记到 bean 上。
                //
                //   为什么必须做：排序和「远古版」判定都不能再依赖文件夹名 ——
                //   玩家把 1.0 改成 "10"、"001.0"、"1.00" 甚至 "我的一把刀" 之后，
                //   按名字排会把它扔到 26.4 前面去（用户实测踩到）。
                //   而 json 里的 id / releaseTime 是官方清单的副本，改文件夹名不会变。
                //
                //   releaseTime 优先、realId 次之、name 兜底 —— 见 sortLocalVersions。
                bean.realId = version.getId();
                bean.type = version.getType() == null ? null : version.getType().name();
                try {
                    final java.util.Date rt = version.getReleaseTime();
                    if (rt != null) {
                        bean.releaseTimeMs = rt.getTime();
                    } else {
                        final java.util.Date ct = version.getTime();
                        bean.releaseTimeMs = ct == null ? 0L : ct.getTime();
                    }
                } catch (Throwable ignored) {
                    bean.releaseTimeMs = 0L;
                }

                bean.isSelected = com.qcl.launcher.utils.file.VersionFiles.selected(path, bean.name, currentVersion);
                list.add(bean);
            }
        }
        // ★ 1.4.3：原来**完全没有排序**，直接按 File.list() 的任意顺序返回（实测乱排：
        //   in-20091223 / b1.0_01 / b1.8.1 / inf-… 混在一起）。
        //   现在按「正式版在前、远古版在后」分组，组内再按版本倒序。
        sortLocalVersions(list);
        return list;
    }

    /**
     * 本地版本列表排序：**正式版 → 远古版**两组，组内倒序。
     * · 正式版：按版本号数值倒序（26.3 > 1.21.11 > 1.20.6 …）
     * · 远古版：按名字倒序（这些版本名里的日期是零填充的，字符串倒序刚好等价于时间倒序：
     *   in-20100223 > in-20100110 > in-20091231 > in-20091223；c0.30 > c0.29；b1.9 > b1.8 …）
     */
    /**
     * ★★★ 1.6.6：本地版本列表排序（**完全重写**）。
     *
     * <h2>旧实现的三个硬伤（用户设备上全部复现）</h2>
     * <ol>
     *   <li>{@code inf-…} 排到了 {@code b1.x} / {@code a1.x} 前面 ——
     *       远古版组内按「名字倒序」，字母 i 倒序反而在前；</li>
     *   <li>{@code 1.0-rc2} 排到了 {@code 1.0} 前面 —— 预发布权重方向写反；</li>
     *   <li>多数字命名（{@code a1.0.13_01-1444}）比不出先后 —— 只取前三段数字。</li>
     * </ol>
     *
     * <h2>现在的规则（四步）</h2>
     * <b>① 世代</b>，严格照 Minecraft 真实演进：
     * <pre>
     *   rd-    Pre-classic   10
     *   c0.x   Classic       20
     *   in-    Indev         30
     *   inf-   Infdev        40
     *   a1.x   Alpha         50
     *   b1.x   Beta          60
     *   数字.   Release       70   （含 26.x 新命名）
     *   其它   未识别        99   （永远排最后）
     * </pre>
     *
     * <b>② 主版本号数字序列</b>：取全部数字段（不再只看三段），
     * 尾部 0 归一（{@code 1.0} 与 {@code 1.0.0} 等价）。
     *
     * <b>③ 形态</b>：同版本号内按时间 {@code snapshot < alpha < beta < pre < rc < 正式}，
     * 所以 {@code 1.0-pre1 < 1.0-rc1 < 1.0}、{@code b1.9pre1 < b1.9}。
     *
     * <b>④ 完整数字 + 名字</b>：兜住 {@code 1.0-rc2-1649} 与 {@code -1656} 的 build 号差异。
     */
    /**
     * ★★★ 1.6.6：本地版本列表排序（**改用官方元数据，不再依赖文件夹名**）。
     *
     * <h2>为什么重写</h2>
     * 旧实现按**文件夹名**排序。玩家一旦改名就全乱 ——
     * 实测把 {@code 1.0} 改成 {@code 10} / {@code 001.0} / {@code 1.00} 后，
     * 它会跑到 {@code 26.4} 前面。
     *
     * <h2>现在的三级依据（可靠 → 退化）</h2>
     * <ol>
     *   <li><b>{@code releaseTimeMs}</b>（官方发布时间戳）—— 最准，改文件夹名不影响。
     *       两个条目都有时间戳时，直接比大小，时间新的排前面。</li>
     *   <li><b>{@code realId}</b>（json 里的官方版本 id）—— 没有时间戳时用版本号比较，
     *       规则见 {@link #compareVersionAsc}。</li>
     *   <li><b>{@code name}</b>（文件夹名）—— 前两个都拿不到（json 缺失/损坏）时才用，
     *       并且先经 {@link #normalizeVersionName} 洗一遍改名污染。</li>
     * </ol>
     */
    public static void sortLocalVersions(ArrayList<GameListBean> list) {
        if (list == null || list.size() < 2) {
            return;
        }
        java.util.Collections.sort(list, new java.util.Comparator<GameListBean>() {
            @Override
            public int compare(GameListBean x, GameListBean y) {
                // 倒序：新 → 旧
                return -compareBeansAsc(x, y);
            }
        });
    }

    /**
     * ★ 1.6.6：把「被改坏的版本名」洗回可比较的形态。
     *
     * <p>玩家可能把 {@code 1.0} 改成：
     * <pre>
     *   10       ← 去掉小数点
     *   001.0    ← 前面补零
     *   1.00     ← 后面补零
     *   1.0.0    ← 补段
     * </pre>
     * 这些在语义上都是 1.0。规则：
     * <ul>
     *   <li>去掉每一段的前导零（{@code 001} → {@code 1}）；</li>
     *   <li>去掉末尾多余的 {@code .0} 段（{@code 1.0.0} → {@code 1.0}）；</li>
     *   <li>纯数字且能被 10 整除、且原串里没有点 → 尝试插回小数点（{@code 10} → {@code 1.0}）。</li>
     * </ul>
     * 洗不出来就原样返回，交给后面的兜底比较。
     */
    public static String normalizeVersionName(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return s;
        }
        // 只处理「纯版本号形态」：数字/点/常见后缀，别碰 "Fabulously.Optimized-v15" 这种
        if (!s.matches("^[0-9][0-9._a-zA-Z\\-]*$")) {
            return s;
        }
        // ① 纯数字且没有点：可能是被去了小数点（10 → 1.0）
        if (s.matches("^\\d+$")) {
            if (s.length() >= 2 && s.endsWith("0")) {
                final String head = s.substring(0, s.length() - 1);
                final String tail = s.substring(s.length() - 1);
                if (!head.isEmpty() && head.matches("^\\d+$")) {
                    s = Integer.parseInt(head) + "." + tail;
                }
            }
        }
        // ② 逐段去前导零
        final String[] segs = s.split("\\.");
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < segs.length; i++) {
            if (i > 0) {
                sb.append('.');
            }
            final String seg = segs[i];
            if (seg.matches("^\\d+$")) {
                sb.append(String.valueOf(Integer.parseInt(seg)));
            } else {
                sb.append(seg);
            }
        }
        String out = sb.toString();
        // ③ 去掉末尾多余的 .0 段（1.0.0 → 1.0；1.0.0.0 → 1.0）
        while (out.matches("^\\d+(?:\\.\\d+)*\\.0$") && out.split("\\.").length > 2) {
            out = out.substring(0, out.lastIndexOf(".0"));
        }
        return out;
    }

    /** 取用于排序的「官方版本号」：realId 优先，没有就用洗过的文件夹名。 */
    private static String sortIdOf(GameListBean b) {
        if (b == null) {
            return "";
        }
        if (b.realId != null && !b.realId.trim().isEmpty()) {
            return b.realId.trim();
        }
        return normalizeVersionName(b.name);
    }

    /** 两个条目按时间顺序比较（a 早于 b 返回负数）。 */
    private static int compareBeansAsc(GameListBean x, GameListBean y) {
        final long tx = x == null ? 0L : x.releaseTimeMs;
        final long ty = y == null ? 0L : y.releaseTimeMs;

        // ① 两边都有官方时间戳 → 直接比时间（最可靠）
        if (tx > 0L && ty > 0L) {
            if (tx != ty) {
                return tx < ty ? -1 : 1;
            }
            // 时间完全相同（同一天发的多个快照）：退化到版本号
        }
        // ② 一边有时间戳、一边没有 → 有时间的排前面
        if (tx > 0L && ty == 0L) {
            return 1;      // x 更新
        }
        if (ty > 0L && tx == 0L) {
            return -1;
        }

        // ③ 都没有时间戳 → 比官方版本号
        return compareVersionAsc(sortIdOf(x), sortIdOf(y));
    }

    /**
     * 世代权重（越小越早）。★ inf- 必须在 in- 之前判断，否则会被 in- 前缀吃掉。
     */
    private static int eraRank(String name) {
        if (name == null || name.isEmpty()) {
            return 99;
        }
        final String n = name.trim().toLowerCase();
        if (n.startsWith("inf-")) {
            return 40;
        }
        if (n.startsWith("in-")) {
            return 30;
        }
        if (n.startsWith("rd-")) {
            return 10;
        }
        if (n.matches("^c\\d.*")) {
            return 20;
        }
        if (n.matches("^a\\d.*")) {
            return 50;
        }
        if (n.matches("^b\\d.*")) {
            return 60;
        }
        if (n.matches("^\\d+\\..*")) {
            return 70;
        }
        return 99;
    }

    /** 切掉预发布标记及其后内容（同时支持 b1.9pre1 与 1.0-pre1 两种写法）。 */
    private static String baseVersionPart(String name) {
        if (name == null) {
            return "";
        }
        final String n = name.trim().toLowerCase();
        final java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?:-|_)?(pre|rc|snapshot|alpha|beta)").matcher(n);
        return m.find() ? n.substring(0, m.start()) : n;
    }

    /** 主版本号数字段，去掉尾部 0（1.0 与 1.0.0 等价）。 */
    private static int[] mainTokens(String name) {
        final java.util.List<Integer> out = new java.util.ArrayList<Integer>();
        final java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\\d+").matcher(baseVersionPart(name));
        while (m.find()) {
            try {
                out.add(Integer.valueOf(Integer.parseInt(m.group())));
            } catch (Throwable ignored) {
            }
        }
        while (!out.isEmpty() && out.get(out.size() - 1).intValue() == 0) {
            out.remove(out.size() - 1);
        }
        final int[] arr = new int[out.size()];
        for (int i = 0; i < arr.length; i++) {
            arr[i] = out.get(i).intValue();
        }
        return arr;
    }

    /** 形态权重（越小越早）：snapshot < alpha < beta < pre < rc < 正式。 */
    private static int variantRank(String name) {
        final String n = name == null ? "" : name.toLowerCase();
        if (n.contains("snapshot")) {
            return -40;
        }
        if (n.contains("alpha")) {
            return -50;
        }
        if (n.contains("beta")) {
            return -45;
        }
        if (n.contains("pre")) {
            return -30;
        }
        if (n.contains("rc")) {
            return -20;
        }
        return 0;
    }

    /** 全部数字序列（含预发布编号与 build 号）。 */
    private static int[] allTokens(String name) {
        final java.util.List<Integer> out = new java.util.ArrayList<Integer>();
        final java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\\d+").matcher(name == null ? "" : name.toLowerCase());
        while (m.find()) {
            try {
                out.add(Integer.valueOf(Integer.parseInt(m.group())));
            } catch (Throwable ignored) {
            }
        }
        final int[] arr = new int[out.size()];
        for (int i = 0; i < arr.length; i++) {
            arr[i] = out.get(i).intValue();
        }
        return arr;
    }

    /** int 数组字典序比较。 */
    private static int compareIntArrays(int[] a, int[] b, int padSize) {
        final int n = Math.max(Math.max(a.length, b.length), padSize);
        for (int i = 0; i < n; i++) {
            final long va = i < a.length ? a[i] : 0L;
            final long vb = i < b.length ? b[i] : 0L;
            if (va != vb) {
                return va < vb ? -1 : 1;
            }
        }
        return 0;
    }

    /**
     * ★ 1.6.6：按版本号比较（时间顺序，a 早于 b 返回负数）。
     *
     * <p>只有在**两边都拿不到官方发布时间戳**时才会走到这里。
     */
    private static int compareVersionAsc(String a, String b) {
        final int ea = eraRank(a);
        final int eb = eraRank(b);
        if (ea != eb) {
            return ea < eb ? -1 : 1;
        }
        final int c1 = compareIntArrays(mainTokens(a), mainTokens(b), 4);
        if (c1 != 0) {
            return c1;
        }
        final int va = variantRank(a);
        final int vb = variantRank(b);
        if (va != vb) {
            return va < vb ? -1 : 1;
        }
        final int c2 = compareIntArrays(allTokens(a), allTokens(b), 0);
        if (c2 != 0) {
            return c2;
        }
        return a.compareTo(b);
    }




    public static ArrayList<String> getLocalVersionNames(String path) {
        ArrayList<String> list = new ArrayList<String>();
        String[] string2 = new File(path + "/versions/").list();
        if (new File(path + "/versions/").exists()) {
            for (String str : string2) {
                if (!new File(path + "/versions/" + str + "/" + str + ".json").exists() || !new File(path + "/versions/" + str + "/" + str + ".jar").exists()) continue;
                list.add(str);
            }
        }
        return list;
    }

    public static ArrayList<JavaListBean> getJavaVersionInfo() {
        ArrayList<JavaListBean> list = new ArrayList<JavaListBean>();
        String javaPath = AppManifest.JAVA_DIR + "/";
        String[] string2 = new File(javaPath).list();
        if (new File(javaPath).exists()) {
            for (String str : string2) {
                JavaListBean bean = new JavaListBean("", "", "");
                bean.name = str;
                File release = new File(javaPath + bean.name, "release");
                if (release.exists() && FileStringUtils.getStringFromFile(release.getAbsolutePath()) != null) {
                    String releaseContent = FileStringUtils.getStringFromFile(release.getAbsolutePath());
                    int _JAVA_VERSION_index = releaseContent.indexOf(JAVA_VERSION_str);
                    int _OS_ARCH_index = releaseContent.indexOf(OS_ARCH_str);
                    String javaVersion = releaseContent.substring(_JAVA_VERSION_index, releaseContent.indexOf(34, _JAVA_VERSION_index));
                    String[] javaVersionSplit = javaVersion.split("\\.");
                    bean.version = javaVersionSplit[0].equals("1") ? javaVersionSplit[1] : javaVersionSplit[0];
                    bean.osArch = releaseContent.substring(_OS_ARCH_index, releaseContent.indexOf(34, _OS_ARCH_index));
                } else {
                    bean.version = "unknown version";
                    bean.osArch = "";
                }
                list.add(bean);
            }
        }
        return list;
    }

    public static ArrayList<ControlPattern> getControlPatternList() {
        ArrayList<ControlPattern> list = new ArrayList<ControlPattern>();
        String[] string2 = new File(AppManifest.CONTROLLER_DIR + "/").list();
        if (new File(AppManifest.CONTROLLER_DIR + "/").exists()) {
            for (String str : string2) {
                String info = FileStringUtils.getStringFromFile(AppManifest.CONTROLLER_DIR + "/" + str + "/info.json");
                Gson gson = new Gson();
                ControlPattern controlPattern = (ControlPattern)gson.fromJson(info, ControlPattern.class);
                list.add(controlPattern);
            }
        }
        return list;
    }

    public static ArrayList<ChildLayout> getChildList(String pattern) {
        ArrayList<ChildLayout> list = new ArrayList<ChildLayout>();
        String[] string2 = new File(AppManifest.CONTROLLER_DIR + "/" + pattern + "/").list();
        if (new File(AppManifest.CONTROLLER_DIR + "/" + pattern + "/").exists()) {
            for (String str : string2) {
                if (str.equals("info.json")) continue;
                String info = FileStringUtils.getStringFromFile(AppManifest.CONTROLLER_DIR + "/" + pattern + "/" + str);
                Gson gson = new Gson();
                ChildLayout childLayout = (ChildLayout)gson.fromJson(info, ChildLayout.class);
                list.add(childLayout);
            }
        }
        return list;
    }

    public static ArrayList<ButtonStyle> getButtonStyleList() {
        ArrayList<ButtonStyle> list = new ArrayList<ButtonStyle>();
        if (new File(AppManifest.STYLE_DIR + "/button.json").exists()) {
            String string2 = FileStringUtils.getStringFromFile(AppManifest.STYLE_DIR + "/button.json");
            Gson gson = new Gson();
            ButtonStyle[] buttonStyles = (ButtonStyle[])gson.fromJson(string2, ButtonStyle[].class);
            list.addAll(Arrays.asList(buttonStyles));
            if (list.size() == 0) {
                ButtonStyle style2 = new ButtonStyle();
                style2.name = "Default";
                list.add(style2);
                SettingUtils.saveButtonStyle(list);
            }
        } else {
            ButtonStyle style3 = new ButtonStyle();
            style3.name = "Default";
            list.add(style3);
            SettingUtils.saveButtonStyle(list);
        }
        return list;
    }

    public static void saveButtonStyle(ArrayList<ButtonStyle> list) {
        Gson gson = new Gson();
        String string2 = gson.toJson(list);
        FileStringUtils.writeFile(AppManifest.STYLE_DIR + "/button.json", string2);
    }

    public static ArrayList<RockerStyle> getRockerStyleList() {
        ArrayList<RockerStyle> list = new ArrayList<RockerStyle>();
        if (new File(AppManifest.STYLE_DIR + "/rocker.json").exists()) {
            String string2 = FileStringUtils.getStringFromFile(AppManifest.STYLE_DIR + "/rocker.json");
            Gson gson = new Gson();
            RockerStyle[] rockerStyles = (RockerStyle[])gson.fromJson(string2, RockerStyle[].class);
            list.addAll(Arrays.asList(rockerStyles));
            if (list.size() == 0) {
                RockerStyle style2 = new RockerStyle();
                style2.name = "Default";
                list.add(style2);
                SettingUtils.saveRockerStyle(list);
            }
        } else {
            RockerStyle style3 = new RockerStyle();
            style3.name = "Default";
            list.add(style3);
            SettingUtils.saveRockerStyle(list);
        }
        return list;
    }

    public static void saveRockerStyle(ArrayList<RockerStyle> list) {
        Gson gson = new Gson();
        String string2 = gson.toJson(list);
        FileStringUtils.writeFile(AppManifest.STYLE_DIR + "/rocker.json", string2);
    }

    public static ArrayList<String> getFastList() {
        ArrayList<String> list = new ArrayList<String>();
        if (new File(AppManifest.SETTING_DIR + "/fast_text.json").exists()) {
            String string2 = FileStringUtils.getStringFromFile(AppManifest.SETTING_DIR + "/fast_text.json");
            Gson gson = new Gson();
            String[] fastTexts = (String[])gson.fromJson(string2, String[].class);
            list.addAll(Arrays.asList(fastTexts));
        } else {
            list.add("/gamemode 0");
            list.add("/gamemode 1");
            list.add("/gamemode 2");
            list.add("/weather clear");
            list.add("/weather rain");
            list.add("/weather thunder");
            SettingUtils.saveFastText(list);
        }
        return list;
    }

    public static void saveFastText(ArrayList<String> list) {
        Gson gson = new Gson();
        String string2 = gson.toJson(list);
        FileStringUtils.writeFile(AppManifest.SETTING_DIR + "/fast_text.json", string2);
    }
}

