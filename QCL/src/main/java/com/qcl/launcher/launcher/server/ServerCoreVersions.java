package com.qcl.launcher.launcher.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.qcl.launcher.launcher.download.neoforge.NeoForgeVersion;
import com.qcl.launcher.launcher.download.neoforge.NeoForgeVersions;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 各服务端核心的**版本列表拉取**：① 这个核心支持哪些 MC 版本；② 某个 MC 版本下有哪些
 * 构建号 / 加载器版本。
 *
 * <p>为什么要分开问这两个问题：服务端核心的「版本」有两个维度 —— 对 Paper 是
 * 「MC 版本 + build 号」，对 Fabric 是「MC 版本 + loader 版本」，对 Forge 是
 * 「MC 版本 + forge 版本」。UI 得先让用户选 MC 版本，再选具体构建，所以
 * {@link #fetchMcVersions} 与 {@link #fetchCoreVersions} 必须能分别调用。
 *
 * <p>★ **全部实测过（2026-11-20）**，不是照抄文档：
 * <table border="1">
 *   <tr><th>接口</th><th>结果</th></tr>
 *   <tr><td>{@code api.papermc.io/v2/projects/paper}</td><td><b>410 Gone</b> —— 旧的 v2 API 已下线，别再照着老教程写</td></tr>
 *   <tr><td>{@code fill.papermc.io/v3/projects/paper}</td><td>200，版本按 1.21 → 1.20 分组，组内新版在前</td></tr>
 *   <tr><td>{@code api.purpurmc.org/v2/purpur}</td><td>200，versions 是**升序**（1.14.1 → 26.3），要自己反转</td></tr>
 *   <tr><td>{@code meta.fabricmc.net/v2/versions/loader/{mc}}</td><td>200，返回 loader 数组</td></tr>
 *   <tr><td>{@code meta.quiltmc.org/v3/versions/loader/{mc}}</td><td>200，结构同构于 Fabric</td></tr>
 *   <tr><td>{@code bmclapi2.bangbang93.com/forge/minecraft}</td><td>200，MC 版本数组（**顺序是乱的**，要排序）</td></tr>
 *   <tr><td>{@code bmclapi2.bangbang93.com/forge/minecraft/{mc}}</td><td>200，forge 版本数组（含 build 号与 mcversion）</td></tr>
 * </table>
 *
 * <p>★ 线程模型：全部同步阻塞，**调用方自己放到子线程**（QCL 里是 Thread 或 AsyncTask）。
 * 本类不接触 Context / UI，服务端模块可以脱离 Activity 使用。
 */
public final class ServerCoreVersions {

    private static final String BMCLAPI = "https://bmclapi2.bangbang93.com";
    private static final String MOJANG_MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
    private static final String PAPER_FILL = "https://fill.papermc.io/v3";
    private static final String PURPUR_API = "https://api.purpurmc.org/v2";
    private static final String FABRIC_META = "https://meta.fabricmc.net";
    private static final String QUILT_META = "https://meta.quiltmc.org";
    private static final String FORGE_PROMOS = "https://files.minecraftforge.net/net/minecraftforge/forge/promotions_slim.json";

    /**
     * 预发布版本的识别。服务端核心与加载器都只在正式版上给完整支持，默认不进列表。
     *
     * <p>★ 必须同时覆盖 {@code -pre}（Mojang 风格的 {@code 1.21.11-pre5}）、{@code -rc}、
     * {@code snapshot}、以及 {@code -beta}/{@code -alpha}（Fabric/Quilt loader 的风格，
     * 如 {@code 0.20.0-beta.9}）。只按 "-pre" 过滤会漏掉全部 beta loader。
     * 老版本 MC 的 {@code a1.2.3}/{@code b1.7.3} 不含这些词，不会被误伤。
     */
    private static final Pattern PRERELEASE =
            Pattern.compile("(?i)(-pre|-rc|snapshot|-beta|-alpha|beta-|alpha-)");

    private ServerCoreVersions() {
    }

    // ======================================================================
    // MC 版本列表
    // ======================================================================

    /** 该核心支持的全部正式版 MC 版本，**新的在前**。 */
    public static List<String> fetchMcVersions(ServerCore core) throws IOException {
        return fetchMcVersions(core, false, null);
    }

    /** @param includeSnapshots 是否带上快照/预发布版 */
    public static List<String> fetchMcVersions(ServerCore core, boolean includeSnapshots) throws IOException {
        return fetchMcVersions(core, includeSnapshots, null);
    }

    /**
     * @param cancelled 取消标志，可为 null
     */
    public static List<String> fetchMcVersions(ServerCore core, boolean includeSnapshots, AtomicBoolean cancelled)
            throws IOException {
        if (core == null) {
            throw new IllegalArgumentException("core 不能为空");
        }
        switch (core) {
            case VANILLA:
                return fetchMojangVersions(includeSnapshots, cancelled);
            case PAPER:
                return paperMcVersions(PAPER_FILL + "/projects/paper", includeSnapshots, cancelled);
            case PURPUR:
                return purpurMcVersions(includeSnapshots, cancelled);
            case FABRIC:
                return loaderMetaGameVersions(FABRIC_META + "/v2/versions/game", includeSnapshots, cancelled);
            case QUILT:
                return loaderMetaGameVersions(QUILT_META + "/v3/versions/game", includeSnapshots, cancelled);
            case FORGE:
                return forgeMcVersions(cancelled);
            case NEOFORGE:
                // 复用已经实测过的 NeoForge 清单（download/neoforge 里的 NeoForgeVersions），
                // 免得同一个「20.2.x → 1.20.2」的映射规则在工程里出现两份、日后只改一处
                return new ArrayList<>(NeoForgeVersions.getSupportedMcVersions());
            case VELOCITY:
                // 代理端没有「MC 版本」概念，这里返回的是 Velocity 自己的版本（4.x / 3.x）
                return paperMcVersions(PAPER_FILL + "/projects/velocity", includeSnapshots, cancelled);
            default:
                throw new IllegalArgumentException("未实现的核类型：" + core);
        }
    }

    // ======================================================================
    // 构建 / 加载器版本列表
    // ======================================================================

    /**
     * 按**核心 id 字符串**取 MC 版本列表（界面层手里只有 id，没有枚举）。
     *
     * <p>为什么单独起名 {@code fetchMcVersionsById} 而不是重载 {@code fetchMcVersions(String)}：
     * 与 {@code fetchMcVersions(ServerCore)} 并存时，调用方写 {@code fetchMcVersions(null)}
     * 会出现二义性编译错误 —— 这种坑留给下一个人不值得，多写四个字母就能避开。
     *
     * @param coreId 如 {@code "paper"}；无法识别时抛 IOException 并说明可用的 id
     */
    public static List<String> fetchMcVersionsById(String coreId, AtomicBoolean cancelled) throws IOException {
        ServerCore core = ServerCore.fromId(coreId);
        if (core == null) {
            StringBuilder sb = new StringBuilder("未知的核心类型：").append(coreId).append("（可用：");
            ServerCore[] all = ServerCore.values();
            for (int i = 0; i < all.length; i++) {
                if (i > 0) {
                    sb.append("、");
                }
                sb.append(all[i].getId());
            }
            throw new IOException(sb.append("）").toString());
        }
        return fetchMcVersions(core, false, cancelled);
    }

    /** 某个 MC 版本下的核心构建 / 加载器版本，**新的在前**（只含正式版）。 */
    public static List<String> fetchCoreVersions(ServerCore core, String mcVersion) throws IOException {
        return fetchCoreVersions(core, mcVersion, false, null);
    }

    /**
     * @param includeExperimental 是否带上 BETA / ALPHA / 预发布构建
     */
    public static List<String> fetchCoreVersions(ServerCore core, String mcVersion, boolean includeExperimental,
                                                 AtomicBoolean cancelled) throws IOException {
        if (core == null) {
            throw new IllegalArgumentException("core 不能为空");
        }
        if (mcVersion == null || mcVersion.trim().isEmpty()) {
            throw new IllegalArgumentException("mcVersion 不能为空");
        }
        String mc = mcVersion.trim();
        switch (core) {
            case VANILLA:
                // 原版没有「构建号」这一层，MC 版本本身就是唯一版本
                return Collections.singletonList(mc);
            case PAPER:
                return paperBuilds(PAPER_FILL + "/projects/paper", mc, includeExperimental, cancelled);
            case PURPUR:
                return purpurBuilds(mc, includeExperimental, cancelled);
            case FABRIC:
                return loaderVersions(FABRIC_META + "/v2/versions/loader/" + MultiSourceDownload.encode(mc),
                        includeExperimental, cancelled);
            case QUILT:
                return loaderVersions(QUILT_META + "/v3/versions/loader/" + MultiSourceDownload.encode(mc),
                        includeExperimental, cancelled);
            case FORGE:
                return forgeVersions(mc, cancelled);
            case NEOFORGE:
                return neoForgeVersions(mc);
            case VELOCITY:
                return paperBuilds(PAPER_FILL + "/projects/velocity", mc, includeExperimental, cancelled);
            default:
                throw new IllegalArgumentException("未实现的核类型：" + core);
        }
    }

    /** 最新一个构建 / 加载器版本；没有可用版本时抛 IOException（让 UI 显示「该版本没有构建」而不是空列表） */
    public static String latestCoreVersion(ServerCore core, String mcVersion) throws IOException {
        List<String> versions = fetchCoreVersions(core, mcVersion);
        if (versions.isEmpty()) {
            throw new IOException(core.getDisplayName() + " 没有 " + mcVersion + " 的可用构建");
        }
        return versions.get(0);
    }

    // ======================================================================
    // 安装器 / 启动器版本
    // ======================================================================

    /**
     * Fabric / Quilt 安装器 jar 的下载地址（最新一版）。
     *
     * <p>为什么 Quilt 必须走安装器：实测 {@code meta.quiltmc.org/v3/versions/loader/{mc}/{loader}/server/jar}
     * 与 {@code .../server/json} 的 jar 变体都是 404，官方只提供安装器；
     * Fabric 则有 {@code .../server/jar} 这个「服务端启动器」接口（见 {@link #fabricServerLauncherUrl}）。
     */
    public static String fetchInstallerUrl(ServerCore core, AtomicBoolean cancelled) throws IOException {
        if (core == ServerCore.QUILT) {
            return firstInstallerUrl(QUILT_META + "/v3/versions/installer", cancelled);
        }
        if (core == ServerCore.FABRIC) {
            return firstInstallerUrl(FABRIC_META + "/v2/versions/installer", cancelled);
        }
        throw new IllegalArgumentException(core.getDisplayName() + " 不使用安装器");
    }

    /** Fabric 安装器版本号（拼 server/jar 地址时要用） */
    public static String latestFabricInstallerVersion(AtomicBoolean cancelled) throws IOException {
        String json = MultiSourceDownload.fetchText(
                Collections.singletonList(DownloadSource.of("FabricMC 官方", FABRIC_META + "/v2/versions/installer")),
                cancelled);
        JsonArray array = JsonParser.parseString(json).getAsJsonArray();
        for (JsonElement element : array) {
            JsonObject obj = element.getAsJsonObject();
            if (optBoolean(obj, "stable", true)) {
                String version = optString(obj, "version");
                if (!version.isEmpty()) {
                    return version;
                }
            }
        }
        throw new IOException("Fabric 安装器列表为空");
    }

    /**
     * Fabric 服务端启动器 jar。
     *
     * <p>★ 地址是**四段**的：{@code /v2/versions/loader/{mc}/{loader}/{installer}/server/jar}。
     * 三段的 {@code /{mc}/{loader}/server/jar} 实测是 404 —— 这一点跟很多教程写的不一样。
     * 这个 jar 里只有一个 {@code ServerLauncher}（Main-Class 实测为
     * {@code net.fabricmc.installer.ServerLauncher}），**首次启动会自己联网**
     * 拉原版 server.jar 和 loader 库，所以 {@link ServerCore#isNeedsOnlineBootstrap()} 为 true。
     */
    public static String fabricServerLauncherUrl(String mcVersion, String loaderVersion, String installerVersion) {
        return FABRIC_META + "/v2/versions/loader/" + MultiSourceDownload.encode(mcVersion)
                + "/" + MultiSourceDownload.encode(loaderVersion)
                + "/" + MultiSourceDownload.encode(installerVersion)
                + "/server/jar";
    }

    // ======================================================================
    // 内部：原版
    // ======================================================================

    private static List<String> fetchMojangVersions(boolean includeSnapshots, AtomicBoolean cancelled)
            throws IOException {
        List<DownloadSource> sources = new ArrayList<>();
        // 国内先走 BMCLAPI：piston-meta 直连在移动网络下经常几十秒超时
        sources.add(DownloadSource.of("BMCLAPI 镜像", BMCLAPI + "/mc/game/version_manifest_v2.json"));
        sources.add(DownloadSource.of("Mojang 官方", MOJANG_MANIFEST));
        String json = MultiSourceDownload.fetchText(sources, cancelled);
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        JsonArray versions = root.getAsJsonArray("versions");
        List<String> out = new ArrayList<>();
        for (JsonElement element : versions) {
            JsonObject v = element.getAsJsonObject();
            String id = optString(v, "id");
            String type = optString(v, "type");
            if (id.isEmpty()) {
                continue;
            }
            // ★★★ 1.6.6 实测修正：Mojang 清单的 type 有四种 ——
            //   release / snapshot / old_beta / old_alpha。
            //
            //   旧代码是 `"release".equals(type)`：
            //     · includeSnapshots=false 时 → 快照全没；
            //     · **old_beta / old_alpha 永远被丢掉** ⇒ b1.7.3、a1.2.6、c0.30
            //       这些远古版本在界面上永远选不到（用户实测反馈）。
            //
            //   现在：
            //     · 远古版（old_beta / old_alpha）**永远包含** —— 它们本来就没几个，
            //       而且选它们的人就是奔着怀旧去的，不该被过滤；
            //     · 快照按 includeSnapshots 决定。
            final boolean isRelease = "release".equals(type);
            final boolean isAncient = "old_beta".equals(type) || "old_alpha".equals(type);
            final boolean isSnapshot = "snapshot".equals(type);
            if (isRelease || isAncient || (isSnapshot && includeSnapshots)) {
                out.add(id);
            }
        }
        return out;
    }

    // ======================================================================
    // 内部：Paper / Velocity（同一个 fill v3 接口）
    // ======================================================================

    /**
     * fill v3 的 versions 是**分组对象**：{@code {"1.21": ["1.21.11", "1.21.10", ...]}}，
     * 组是主版本、值是具体版本。直接取 values 拍平即可，组本身不用（"1.21" 不是可安装版本）。
     */
    private static List<String> paperMcVersions(String projectUrl, boolean includeSnapshots, AtomicBoolean cancelled)
            throws IOException {
        String json = MultiSourceDownload.fetchText(
                Collections.singletonList(DownloadSource.of("PaperMC Fill v3", projectUrl)), cancelled);
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        JsonObject versions = root.getAsJsonObject("versions");
        List<String> out = new ArrayList<>();
        if (versions == null) {
            return out;
        }
        for (String group : versions.keySet()) {
            JsonArray arr = versions.getAsJsonArray(group);
            for (JsonElement element : arr) {
                String id = element.getAsString();
                if (id.isEmpty() || (!includeSnapshots && PRERELEASE.matcher(id).find())) {
                    continue;
                }
                out.add(id);
            }
        }
        return out;
    }

    /**
     * build 列表。fill v3 的单版本 builds 是**数组，最新在前**（实测 1.21.1 的 builds[0].id=133 是最新）。
     * 每个 build 形如 {@code {"id":133,"channel":"STABLE","downloads":{"server:default":{...}}}}。
     */
    private static List<String> paperBuilds(String projectBase, String mcVersion, boolean includeExperimental,
                                            AtomicBoolean cancelled) throws IOException {
        String url = projectBase + "/versions/" + MultiSourceDownload.encode(mcVersion) + "/builds";
        String json = MultiSourceDownload.fetchText(
                Collections.singletonList(DownloadSource.of("PaperMC Fill v3", url)), cancelled);
        JsonArray builds = JsonParser.parseString(json).getAsJsonArray();
        List<String> out = new ArrayList<>();
        for (JsonElement element : builds) {
            JsonObject build = element.getAsJsonObject();
            String channel = optString(build, "channel");
            if (!includeExperimental && !"STABLE".equalsIgnoreCase(channel)) {
                // ALPHA / BETA 不给普通用户：服务端崩了用户很难判断是核心的问题还是自己的问题
                continue;
            }
            JsonElement id = build.get("id");
            if (id != null && !id.isJsonNull()) {
                out.add(id.getAsString());
            }
        }
        return out;
    }

    // ======================================================================
    // 内部：Purpur
    // ======================================================================

    private static List<String> purpurMcVersions(boolean includeSnapshots, AtomicBoolean cancelled) throws IOException {
        String json = MultiSourceDownload.fetchText(
                Collections.singletonList(DownloadSource.of("PurpurMC 官方", PURPUR_API + "/purpur")), cancelled);
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        JsonArray versions = root.getAsJsonArray("versions");
        List<String> out = new ArrayList<>();
        for (JsonElement element : versions) {
            String id = element.getAsString();
            if (id.isEmpty() || (!includeSnapshots && PRERELEASE.matcher(id).find())) {
                continue;
            }
            out.add(id);
        }
        // Purpur 接口是升序（1.14.1 → 26.3），反转成「新的在前」与其它核心一致
        Collections.reverse(out);
        return out;
    }

    private static List<String> purpurBuilds(String mcVersion, boolean includeExperimental, AtomicBoolean cancelled)
            throws IOException {
        String json = MultiSourceDownload.fetchText(
                Collections.singletonList(DownloadSource.of("PurpurMC 官方",
                        PURPUR_API + "/purpur/" + MultiSourceDownload.encode(mcVersion))), cancelled);
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        JsonObject builds = root.getAsJsonObject("builds");
        List<String> out = new ArrayList<>();
        if (builds == null) {
            return out;
        }
        JsonArray all = builds.getAsJsonArray("all");
        if (all != null) {
            for (JsonElement element : all) {
                out.add(element.getAsString());
            }
        }
        // 同样是升序，反转成「新的在前」
        Collections.reverse(out);
        // ★ 这里**不裁剪**：Purpur 的 builds.all 只列已发布的构建，个别构建 result 可能是
        //   FAILED（下载层拿 build 详情时会拦下并给出原因）。在这里预筛要发 N 次请求，
        //   不值当 —— 让用户看到完整列表、点谁谁失败并说明原因，比"列表里莫名少几个号"好。
        return out;
    }

    // ======================================================================
    // 内部：Fabric / Quilt
    // ======================================================================

    /** game meta：{@code [{"version":"1.21.1","stable":true}, ...]} */
    private static List<String> loaderMetaGameVersions(String url, boolean includeSnapshots, AtomicBoolean cancelled)
            throws IOException {
        String json = MultiSourceDownload.fetchText(
                Collections.singletonList(DownloadSource.of("加载器元数据", url)), cancelled);
        JsonArray array = JsonParser.parseString(json).getAsJsonArray();
        List<String> out = new ArrayList<>();
        for (JsonElement element : array) {
            JsonObject v = element.getAsJsonObject();
            String id = optString(v, "version");
            if (id.isEmpty()) {
                continue;
            }
            if (!includeSnapshots && !optBoolean(v, "stable", true)) {
                continue;
            }
            out.add(id);
        }
        return out;
    }

    /**
     * loader 列表：{@code [{"loader":{"version":"0.16.10","stable":true}, ...}]}。
     *
     * <p>★ 这里**不能按 {@code stable} 字段过滤**（跟 game meta 不一样）：Fabric 的
     * {@code loader.stable} 实测只在**最新的那一个**版本上是 true（1.21.1 的 255 个 loader 里
     * 只有 0.20.1 是 true），它是「当前稳定版」标记而不是「是否预发布」标记。
     * 按它过滤会只剩一条，用户没法回退到旧 loader。预发布只能靠版本号里的
     * {@code -beta}/{@code -alpha}/{@code -rc} 识别 —— Quilt 更是压根没有 stable 字段，
     * 它的 beta 就写在版本号里（如 {@code 0.20.0-beta.9}）。
     *
     * <p>★ 另外两家的接口**都不保证顺序**（Quilt 实测按构建时间乱序：
     * 0.20.0-beta.9 → beta.7 → beta.8 → … → 0.24.0），所以必须自己排序。
     */
    private static List<String> loaderVersions(String url, boolean includeExperimental, AtomicBoolean cancelled)
            throws IOException {
        String json = MultiSourceDownload.fetchText(
                Collections.singletonList(DownloadSource.of("加载器元数据", url)), cancelled);
        JsonArray array = JsonParser.parseString(json).getAsJsonArray();
        List<String> out = new ArrayList<>();
        for (JsonElement element : array) {
            JsonObject entry = element.getAsJsonObject();
            JsonObject loader = entry.getAsJsonObject("loader");
            if (loader == null) {
                continue;
            }
            String version = optString(loader, "version");
            if (version.isEmpty()) {
                continue;
            }
            if (!includeExperimental && PRERELEASE.matcher(version).find()) {
                continue;
            }
            out.add(version);
        }
        out.sort(LOADER_VERSION_DESC);
        return out;
    }

    private static String firstInstallerUrl(String url, AtomicBoolean cancelled) throws IOException {
        String json = MultiSourceDownload.fetchText(
                Collections.singletonList(DownloadSource.of("加载器元数据", url)), cancelled);
        JsonArray array = JsonParser.parseString(json).getAsJsonArray();
        for (JsonElement element : array) {
            JsonObject obj = element.getAsJsonObject();
            String installerUrl = optString(obj, "url");
            if (!installerUrl.isEmpty() && optBoolean(obj, "stable", true)) {
                return installerUrl;
            }
        }
        // 全都不带 stable 字段时退而取第一个可用地址
        for (JsonElement element : array) {
            String installerUrl = optString(element.getAsJsonObject(), "url");
            if (!installerUrl.isEmpty()) {
                return installerUrl;
            }
        }
        throw new IOException("安装器列表为空：" + url);
    }

    // ======================================================================
    // 内部：Forge / NeoForge
    // ======================================================================

    private static List<String> forgeMcVersions(AtomicBoolean cancelled) throws IOException {
        List<DownloadSource> sources = new ArrayList<>();
        sources.add(DownloadSource.of("BMCLAPI 镜像", BMCLAPI + "/forge/minecraft"));
        sources.add(DownloadSource.of("Forge 官方", FORGE_PROMOS));
        String json = MultiSourceDownload.fetchText(sources, cancelled);
        Set<String> unique = new LinkedHashSet<>();
        if (json.trim().startsWith("{")) {
            // promotions_slim.json：键是 "<mc>-latest"/"<mc>-recommended"，值只是推荐版本号，没有全量 MC 列表
            JsonObject promos = JsonParser.parseString(json).getAsJsonObject().getAsJsonObject("promos");
            if (promos != null) {
                for (String key : promos.keySet()) {
                    int dash = key.lastIndexOf('-');
                    if (dash > 0) {
                        unique.add(key.substring(0, dash));
                    }
                }
            }
        } else {
            JsonArray array = JsonParser.parseString(json).getAsJsonArray();
            for (JsonElement element : array) {
                if (element.isJsonPrimitive()) {
                    unique.add(element.getAsString());
                } else {
                    String mc = optString(element.getAsJsonObject(), "mcversion");
                    if (!mc.isEmpty()) {
                        unique.add(mc);
                    }
                }
            }
        }
        List<String> out = new ArrayList<>(unique);
        // BMCLAPI 的数组顺序是乱的（"1.1","1.10","1.10.2",…,"1.2.3"），必须自己按版本号排
        out.sort(MC_VERSION_DESC);
        return out;
    }

    /** forge 版本列表：BMCLAPI 给的是 {@code [{version,build,mcversion}]}，按 build 倒序 */
    private static List<String> forgeVersions(String mcVersion, AtomicBoolean cancelled) throws IOException {
        String url = BMCLAPI + "/forge/minecraft/" + MultiSourceDownload.encode(mcVersion);
        String json = MultiSourceDownload.fetchText(
                Collections.singletonList(DownloadSource.of("BMCLAPI 镜像", url)), cancelled);
        JsonArray array = JsonParser.parseString(json).getAsJsonArray();
        final List<String[]> pairs = new ArrayList<>();
        for (JsonElement element : array) {
            JsonObject obj = element.getAsJsonObject();
            String version = optString(obj, "version");
            if (version.isEmpty()) {
                continue;
            }
            String build = obj.has("build") && !obj.get("build").isJsonNull()
                    ? obj.get("build").getAsString() : "0";
            pairs.add(new String[]{version, build});
        }
        pairs.sort((a, b) -> {
            try {
                return Long.compare(Long.parseLong(b[1]), Long.parseLong(a[1]));
            } catch (NumberFormatException e) {
                return b[0].compareTo(a[0]);
            }
        });
        List<String> out = new ArrayList<>(pairs.size());
        for (String[] pair : pairs) {
            out.add(pair[0]);
        }
        return out;
    }

    private static List<String> neoForgeVersions(String mcVersion) {
        List<String> out = new ArrayList<>();
        for (NeoForgeVersion version : NeoForgeVersions.fetchForMc(mcVersion)) {
            String v = version.getVersion();
            if (!v.isEmpty()) {
                out.add(v);
            }
        }
        return out;
    }

    // ======================================================================
    // 工具
    // ======================================================================

    /** MC 版本倒序比较：按点分段数值比较（1.21.10 > 1.21.9），带字母的段排在纯数字之后 */
    static final Comparator<String> MC_VERSION_DESC = new Comparator<String>() {
        @Override
        public int compare(String a, String b) {
            String[] pa = a.split("\\.");
            String[] pb = b.split("\\.");
            int n = Math.min(pa.length, pb.length);
            for (int i = 0; i < n; i++) {
                int cmp = compareSegment(pa[i], pb[i]);
                if (cmp != 0) {
                    return -cmp;
                }
            }
            return Integer.compare(pb.length, pa.length);
        }

        private int compareSegment(String a, String b) {
            Long na = toNumber(a);
            Long nb = toNumber(b);
            if (na != null && nb != null) {
                return Long.compare(na, nb);
            }
            if (na != null) {
                return 1;
            }
            if (nb != null) {
                return -1;
            }
            return a.compareToIgnoreCase(b);
        }

        private Long toNumber(String s) {
            Matcher m = Pattern.compile("^(\\d+)").matcher(s);
            if (!m.find()) {
                return null;
            }
            try {
                return Long.parseLong(m.group(1));
            } catch (NumberFormatException e) {
                return null;
            }
        }
    };

    /**
     * 加载器版本倒序比较（Fabric / Quilt 用）。
     *
     * <p>版本号形如 {@code 0.20.1}、{@code 0.27.0}、{@code 0.20.0-beta.9}，段间既有点又有连字符，
     * 且两家的接口顺序都不可信（Quilt 实测乱序），所以统一按「数字段优先、数字相同正式版在前」排。
     * 不用 {@code ComparableVersion} 之类的第三方库：工程里没有，也不值得为这一个比较加依赖。
     */
    static final Comparator<String> LOADER_VERSION_DESC = new Comparator<String>() {
        @Override
        public int compare(String a, String b) {
            String[] pa = a.split("[.\\-+]");
            String[] pb = b.split("[.\\-+]");
            int n = Math.min(pa.length, pb.length);
            for (int i = 0; i < n; i++) {
                int cmp = compareSegment(pa[i], pb[i]);
                if (cmp != 0) {
                    return -cmp;
                }
            }
            return Integer.compare(pb.length, pa.length);
        }

        private int compareSegment(String a, String b) {
            boolean na = a.matches("\\d+");
            boolean nb = b.matches("\\d+");
            if (na && nb) {
                try {
                    return Long.compare(Long.parseLong(a), Long.parseLong(b));
                } catch (NumberFormatException e) {
                    return a.compareTo(b);
                }
            }
            // 纯数字段 > 带字母段：0.20.1 排在 0.20.0-beta.9 前面
            if (na != nb) {
                return na ? 1 : -1;
            }
            return a.compareToIgnoreCase(b);
        }
    };

    static String optString(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) {
            return "";
        }
        try {
            return obj.get(key).getAsString();
        } catch (RuntimeException e) {
            return "";
        }
    }

    static boolean optBoolean(JsonObject obj, String key, boolean fallback) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) {
            return fallback;
        }
        try {
            return obj.get(key).getAsBoolean();
        } catch (RuntimeException e) {
            return fallback;
        }
    }
}
