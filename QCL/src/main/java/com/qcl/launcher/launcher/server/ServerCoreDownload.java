package com.qcl.launcher.launcher.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 给定 **(核心类型, MC 版本 [, 构建号/加载器版本])**，解析出**可下载的产物**：
 * 文件该叫什么、有哪些源、期望哈希是多少。
 *
 * <p>为什么单独一层而不是直接拼 URL：八种核心的产物形态根本不一样，
 * <ul>
 *   <li>原版 → 要先查 version json 才知道 jar 的 sha1 与地址（地址里带 sha1 本身）；</li>
 *   <li>Paper/Velocity → 要先查 build 列表，下载地址里含 build 号且带 sha256；</li>
 *   <li>Purpur → 地址只含 build 号，校验值要给 md5；</li>
 *   <li>Fabric → 是**服务端启动器**（首次启动自己联网补库），地址四段式；</li>
 *   <li>Quilt/Forge/NeoForge → 给的是**安装器**，还要用户自己再跑一遍才算装好。</li>
 * </ul>
 * 这些差异如果散在 UI 里，改一处漏三处。收在 {@link #resolve} 里，UI 只拿到一个
 * {@link Artifact}，照它显示文件名、照它下载、照它的 {@link Artifact#getKind()}
 * 决定「下载完还要不要跑安装器」。
 *
 * <p>★ 所有 URL 都是 **2026-11-20 实测**过的（见每个方法上的注释）；唯一例外是
 * Forge 老版本的 maven 目录规则，那里用「两种候选路径按序回退」处理而不是靠猜
 * —— 见 {@link #forgeInstallerSources}。
 *
 * <p>★ 线程模型：同步阻塞，调用方放子线程。
 */
public final class ServerCoreDownload {

    private static final String BMCLAPI = "https://bmclapi2.bangbang93.com";
    private static final String MOJANG_MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
    private static final String PAPER_FILL = "https://fill.papermc.io/v3";
    private static final String PURPUR_API = "https://api.purpurmc.org/v2";
    private static final String FABRIC_META = "https://meta.fabricmc.net";
    private static final String FORGE_MAVEN = "https://maven.minecraftforge.net";
    private static final String NEOFORGE_MAVEN = "https://maven.neoforged.net/releases";

    /**
     * Forge 在 MC 1.7.10 / 1.8.9 / 1.9.4 上，maven 目录名与文件名多带一段 {@code -<mc>}
     * （实测：{@code 1.7.10-10.13.4.1614-1.7.10/forge-1.7.10-10.13.4.1614-1.7.10-installer.jar} → 200，
     * 去掉后缀 → 404；而 1.6.1 / 1.10.2 / 1.11.2 / 1.20.1 都是**不带**后缀 → 200）。
     * 这是 Forge 历史上那几次「同一构建号跨 MC 版本」留下的坑，规则不统一，只能按 MC 版本硬编码。
     */
    private static final Set<String> FORGE_SUFFIX_MC = new HashSet<>(Arrays.asList("1.7.10", "1.8.9", "1.9.4"));

    /** 产物形态 */
    public enum ArtifactKind {
        /** 直接能跑的服务端 jar（原版 / Paper / Purpur / Velocity） */
        SERVER_JAR,
        /** 服务端启动器：首次启动自己联网补库（Fabric） */
        SERVER_LAUNCHER,
        /** 安装器：下载完还要跑一遍才得到可启动的服务端目录（Quilt / Forge / NeoForge） */
        INSTALLER
    }

    /** 解析结果：一份产物的全部信息。不可变。 */
    public static final class Artifact {
        private final ServerCore core;
        private final ArtifactKind kind;
        private final String mcVersion;
        /** 核心自身的构建号 / 加载器版本 / 安装器版本；原版为空串 */
        private final String coreVersion;
        private final String fileName;
        private final List<DownloadSource> sources;
        private final String sha256;
        private final String sha1;
        private final String md5;
        private final long size;
        private final String note;

        Artifact(ServerCore core, ArtifactKind kind, String mcVersion, String coreVersion, String fileName,
                 List<DownloadSource> sources, String sha256, String sha1, String md5, long size, String note) {
            this.core = core;
            this.kind = kind;
            this.mcVersion = mcVersion;
            this.coreVersion = coreVersion;
            this.fileName = fileName;
            this.sources = Collections.unmodifiableList(new ArrayList<>(sources));
            this.sha256 = sha256 == null ? "" : sha256;
            this.sha1 = sha1 == null ? "" : sha1;
            this.md5 = md5 == null ? "" : md5;
            this.size = size;
            this.note = note == null ? "" : note;
        }

        public ServerCore getCore() {
            return core;
        }

        public ArtifactKind getKind() {
            return kind;
        }

        public String getMcVersion() {
            return mcVersion;
        }

        /** 构建号 / 加载器版本 / 安装器版本；原版返回空串 */
        public String getCoreVersion() {
            return coreVersion;
        }

        public String getFileName() {
            return fileName;
        }

        public List<DownloadSource> getSources() {
            return sources;
        }

        public String getSha256() {
            return sha256;
        }

        public String getSha1() {
            return sha1;
        }

        public String getMd5() {
            return md5;
        }

        /** 服务端给的字节数；未知时 -1 */
        public long getSize() {
            return size;
        }

        /** 给人看的补充说明（例如「下载后需运行安装器」） */
        public String getNote() {
            return note;
        }

        /** 下载完是否还要跑安装器/启动器 */
        public boolean needsInstallerRun() {
            return kind == ArtifactKind.INSTALLER;
        }

        /** 界面标题用 */
        public String getTitle() {
            StringBuilder sb = new StringBuilder(core.getDisplayName());
            if (!mcVersion.isEmpty()) {
                sb.append(' ').append(mcVersion);
            }
            if (!coreVersion.isEmpty()) {
                sb.append(" #").append(coreVersion);
            }
            return sb.toString();
        }

        @Override
        public String toString() {
            return getTitle() + " → " + fileName + " (" + kind + ", " + sources.size() + " 个源)";
        }
    }

    private ServerCoreDownload() {
    }

    // ======================================================================
    // 解析
    // ======================================================================

    /** 解析「该 MC 版本下的最新构建」。 */
    public static Artifact resolveLatest(ServerCore core, String mcVersion, AtomicBoolean cancelled)
            throws IOException {
        String latest = ServerCoreVersions.latestCoreVersion(core, mcVersion);
        return resolve(core, mcVersion, latest, cancelled);
    }

    /**
     * 解析指定构建。
     *
     * @param coreVersion 构建号/加载器版本；传 null 或空串表示取最新
     */
    public static Artifact resolve(ServerCore core, String mcVersion, String coreVersion, AtomicBoolean cancelled)
            throws IOException {
        if (core == null) {
            throw new IllegalArgumentException("core 不能为空");
        }
        String mc = mcVersion == null ? "" : mcVersion.trim();
        String ver = coreVersion == null ? "" : coreVersion.trim();
        switch (core) {
            case VANILLA:
                return resolveVanilla(mc, cancelled);
            case PAPER:
                return resolvePaper(mc, ver, false, cancelled);
            case VELOCITY:
                return resolvePaper(mc, ver, true, cancelled);
            case PURPUR:
                return resolvePurpur(mc, ver, cancelled);
            case FABRIC:
                return resolveFabric(mc, ver, cancelled);
            case QUILT:
                return resolveQuilt(mc, cancelled);
            case FORGE:
                return resolveForge(mc, ver, cancelled);
            case NEOFORGE:
                return resolveNeoForge(mc, ver, cancelled);
            default:
                throw new IllegalArgumentException("未实现的核类型：" + core);
        }
    }

    /**
     * 一步到位：解析并下载到 {@code dir}。**返回实际落盘的文件**。
     *
     * <p>下载层统一在这里挂校验：zip 魔数（挡 HTML 错误页/空文件）+ 官方哈希（有就给）。
     * 校验失败会换下一个源重试；全失败抛 {@link MultiSourceDownload.DownloadException}，
     * 其 message 已列出每个源的原因，可直接展示。
     */
    public static File download(Artifact artifact, File dir, MultiSourceDownload.ProgressListener listener,
                                AtomicBoolean cancelled) throws IOException {
        if (artifact == null) {
            throw new IllegalArgumentException("artifact 不能为空");
        }
        if (dir == null) {
            throw new IllegalArgumentException("dir 不能为空");
        }
        if (!dir.exists() && !dir.mkdirs() && !dir.exists()) {
            throw new IOException("无法创建目录：" + dir);
        }
        File target = new File(dir, artifact.getFileName());
        MultiSourceDownload.ContentValidator validator = MultiSourceDownload.all(
                MultiSourceDownload.zipMagic(),
                MultiSourceDownload.minSize(1024L),
                artifact.getSha256().isEmpty() ? null : MultiSourceDownload.sha256(artifact.getSha256()),
                artifact.getSha1().isEmpty() ? null : MultiSourceDownload.sha1(artifact.getSha1()));
        return MultiSourceDownload.download(artifact.getSources(), target, validator, listener, cancelled);
    }

    // ======================================================================
    // 原版
    // ======================================================================

    /**
     * 原版：先查 version_manifest 拿到该版本的 json 地址，再查 json 里的 {@code downloads.server}。
     *
     * <p>★ 实测（1.21.1）：manifest 在 piston-meta，version json 在
     * {@code piston-meta.mojang.com/v1/packages/<sha1>/1.21.1.json}，jar 在
     * {@code piston-data.mojang.com/v1/objects/<sha1>/server.jar}，且**文件名就是 sha1**。
     * BMCLAPI 两段都镜像（{@code /mc/game/version_manifest_v2.json} 与 {@code /v1/objects/<sha1>/server.jar}），
     * 国内优先镜像、官方兜底。
     */
    private static Artifact resolveVanilla(String mcVersion, AtomicBoolean cancelled) throws IOException {
        if (mcVersion.isEmpty()) {
            throw new IllegalArgumentException("原版需要指定 MC 版本");
        }
        List<DownloadSource> manifestSources = asList(
                DownloadSource.of("BMCLAPI 镜像", BMCLAPI + "/mc/game/version_manifest_v2.json"),
                DownloadSource.of("Mojang 官方", MOJANG_MANIFEST));
        String manifest = MultiSourceDownload.fetchText(manifestSources, cancelled);
        String versionJsonUrl = null;
        JsonArray versions = JsonParser.parseString(manifest).getAsJsonObject().getAsJsonArray("versions");
        for (JsonElement element : versions) {
            JsonObject v = element.getAsJsonObject();
            if (mcVersion.equals(ServerCoreVersions.optString(v, "id"))) {
                versionJsonUrl = ServerCoreVersions.optString(v, "url");
                break;
            }
        }
        if (versionJsonUrl == null || versionJsonUrl.isEmpty()) {
            throw new IOException("Mojang 版本清单里没有 " + mcVersion);
        }
        // BMCLAPI 镜像 version json：把域名前缀换掉即可（实测 /v1/packages/<sha1>/<ver>.json 200）
        List<DownloadSource> jsonSources = new ArrayList<>();
        jsonSources.add(DownloadSource.of("BMCLAPI 镜像", versionJsonUrl.replace("https://piston-meta.mojang.com", BMCLAPI)));
        jsonSources.add(DownloadSource.of("Mojang 官方", versionJsonUrl));

        String versionJson = MultiSourceDownload.fetchText(jsonSources, cancelled);
        JsonObject downloads = JsonParser.parseString(versionJson).getAsJsonObject().getAsJsonObject("downloads");
        if (downloads == null || !downloads.has("server")) {
            throw new IOException(mcVersion + " 没有官方服务端下载（早期版本可能需要手工构建）");
        }
        JsonObject server = downloads.getAsJsonObject("server");
        String url = ServerCoreVersions.optString(server, "url");
        String sha1 = ServerCoreVersions.optString(server, "sha1");
        long size = server.has("size") ? server.get("size").getAsLong() : -1L;
        if (url.isEmpty()) {
            throw new IOException(mcVersion + " 的服务端下载地址为空");
        }

        List<DownloadSource> sources = new ArrayList<>();
        sources.add(DownloadSource.of("BMCLAPI 镜像", url.replace("https://piston-data.mojang.com", BMCLAPI)));
        sources.add(DownloadSource.of("Mojang 官方", url));
        return new Artifact(ServerCore.VANILLA, ArtifactKind.SERVER_JAR, mcVersion, "", "server.jar",
                sources, "", sha1, "", size, "");
    }

    // ======================================================================
    // Paper / Velocity
    // ======================================================================

    /**
     * Paper 与 Velocity 共用 PaperMC 的 fill v3 接口（实测都是 200），
     * 差别只在 project 名，所以合成一个方法。
     *
     * <p>★ 旧的 {@code api.papermc.io/v2} 已经 **410 Gone**（实测），网上多数教程还停在 v2，
     * 别再照抄。
     */
    private static Artifact resolvePaper(String mcVersion, String build, boolean velocity, AtomicBoolean cancelled)
            throws IOException {
        if (mcVersion.isEmpty()) {
            throw new IllegalArgumentException("需要指定版本");
        }
        String project = velocity ? "velocity" : "paper";
        String buildsUrl = PAPER_FILL + "/projects/" + project + "/versions/" + MultiSourceDownload.encode(mcVersion)
                + "/builds";
        String json = MultiSourceDownload.fetchText(
                asList(DownloadSource.of("PaperMC Fill v3", buildsUrl)), cancelled);
        JsonArray builds = JsonParser.parseString(json).getAsJsonArray();
        JsonObject chosen = null;
        for (JsonElement element : builds) {
            JsonObject obj = element.getAsJsonObject();
            String id = ServerCoreVersions.optString(obj, "id");
            if (build != null && !build.isEmpty()) {
                if (build.equals(id)) {
                    chosen = obj;
                    break;
                }
            } else if (!obj.has("channel") || "STABLE".equalsIgnoreCase(ServerCoreVersions.optString(obj, "channel"))) {
                // 不指定构建就取最新的 STABLE（数组本身最新在前）
                chosen = obj;
                break;
            }
        }
        if (chosen == null && build != null && !build.isEmpty()) {
            throw new IOException("找不到 " + project + " " + mcVersion + " 的构建 #" + build);
        }
        if (chosen == null) {
            throw new IOException(project + " " + mcVersion + " 没有 STABLE 构建");
        }
        JsonObject downloads = chosen.getAsJsonObject("downloads");
        if (downloads == null || !downloads.has("server:default")) {
            throw new IOException(project + " " + mcVersion + " 的构建没有服务端下载项");
        }
        JsonObject server = downloads.getAsJsonObject("server:default");
        String url = ServerCoreVersions.optString(server, "url");
        String name = ServerCoreVersions.optString(server, "name");
        String sha256 = "";
        JsonObject checksums = server.getAsJsonObject("checksums");
        if (checksums != null) {
            sha256 = ServerCoreVersions.optString(checksums, "sha256");
        }
        long size = server.has("size") ? server.get("size").getAsLong() : -1L;
        String id = ServerCoreVersions.optString(chosen, "id");
        if (name.isEmpty()) {
            name = project + "-" + mcVersion + "-" + id + ".jar";
        }
        // fill-data 是 S3 类存储，没有已知的第三方镜像；只给官方一个源，失败原因会原样展示
        List<DownloadSource> sources = asList(DownloadSource.of("PaperMC 官方", url));
        return new Artifact(velocity ? ServerCore.VELOCITY : ServerCore.PAPER, ArtifactKind.SERVER_JAR,
                mcVersion, id, name, sources, sha256, "", "", size,
                velocity ? "代理端：客户端通过它连后端服务器，不生成世界" : "");
    }

    // ======================================================================
    // Purpur
    // ======================================================================

    /**
     * ★ 实测：{@code api.purpurmc.org/v2/purpur/<mc>/<build>/download} 直接给 jar（200, octet-stream），
     * build 详情里有 {@code md5} 字段可用于校验。{@code /latest/download} 也通，但我们要能固定构建号，
     * 所以用显式 build 地址。
     */
    private static Artifact resolvePurpur(String mcVersion, String build, AtomicBoolean cancelled)
            throws IOException {
        if (mcVersion.isEmpty()) {
            throw new IllegalArgumentException("Purpur 需要指定 MC 版本");
        }
        String buildId = build;
        if (buildId == null || buildId.isEmpty()) {
            String json = MultiSourceDownload.fetchText(
                    asList(DownloadSource.of("PurpurMC 官方", PURPUR_API + "/purpur/" + MultiSourceDownload.encode(mcVersion))),
                    cancelled);
            JsonObject builds = JsonParser.parseString(json).getAsJsonObject().getAsJsonObject("builds");
            if (builds == null || !builds.has("latest")) {
                throw new IOException("Purpur " + mcVersion + " 没有构建");
            }
            buildId = ServerCoreVersions.optString(builds, "latest");
        }
        // 查一次 build 详情拿 md5（顺带确认这个 build 是 SUCCESS 的）
        String detailUrl = PURPUR_API + "/purpur/" + MultiSourceDownload.encode(mcVersion) + "/"
                + MultiSourceDownload.encode(buildId);
        String detail = MultiSourceDownload.fetchText(
                asList(DownloadSource.of("PurpurMC 官方", detailUrl)), cancelled);
        JsonObject detailObj = JsonParser.parseString(detail).getAsJsonObject();
        String result = ServerCoreVersions.optString(detailObj, "result");
        if (!result.isEmpty() && !"SUCCESS".equalsIgnoreCase(result)) {
            throw new IOException("Purpur " + mcVersion + " 构建 #" + buildId + " 状态为 " + result + "，不可用");
        }
        String md5 = ServerCoreVersions.optString(detailObj, "md5");
        String downloadUrl = detailUrl + "/download";
        return new Artifact(ServerCore.PURPUR, ArtifactKind.SERVER_JAR, mcVersion, buildId,
                "purpur-" + mcVersion + "-" + buildId + ".jar",
                asList(DownloadSource.of("PurpurMC 官方", downloadUrl)),
                "", "", md5, -1L, "");
    }

    // ======================================================================
    // Fabric
    // ======================================================================

    /**
     * Fabric：产物是**服务端启动器 jar**（{@code .../server/jar}，实测 200 / 181 KB，
     * Main-Class = {@code net.fabricmc.installer.ServerLauncher}），不是完整服务端。
     *
     * <p>★ 地址是**四段**：{@code /v2/versions/loader/{mc}/{loader}/{installer}/server/jar}。
     * 三段的写法实测 404 —— 这点跟不少教程不一致，别再写三段。
     *
     * <p>★ 为什么 kind 是 SERVER_LAUNCHER 而不是 INSTALLER：这个 jar 用
     * {@code java -jar fabric-server-launch.jar nogui} 就能起服，它内部自己下载原版
     * server.jar 与 loader 库（所以服务端目录第一次启动必须联网）。用户不需要先跑安装器。
     */
    private static Artifact resolveFabric(String mcVersion, String loader, AtomicBoolean cancelled) throws IOException {
        if (mcVersion.isEmpty()) {
            throw new IllegalArgumentException("Fabric 需要指定 MC 版本");
        }
        String loaderVersion = loader;
        if (loaderVersion == null || loaderVersion.isEmpty()) {
            loaderVersion = ServerCoreVersions.latestCoreVersion(ServerCore.FABRIC, mcVersion);
        }
        String installerVersion = ServerCoreVersions.latestFabricInstallerVersion(cancelled);
        String url = ServerCoreVersions.fabricServerLauncherUrl(mcVersion, loaderVersion, installerVersion);
        List<DownloadSource> sources = new ArrayList<>();
        // BMCLAPI 的 fabric-meta 镜像只镜像了 v2/versions/{game,loader}，server/jar 实测 404，
        // 所以这里不放它 —— 放进去只会多一条无意义的失败记录。
        sources.add(DownloadSource.of("FabricMC 官方", url));
        return new Artifact(ServerCore.FABRIC, ArtifactKind.SERVER_LAUNCHER, mcVersion, loaderVersion,
                "fabric-server-launch.jar", sources, "", "", "", -1L,
                "启动器 jar：首次启动会自动下载原版服务端与 Loader 库，需要联网");
    }

    // ======================================================================
    // Quilt
    // ======================================================================

    /**
     * Quilt：{@code .../loader/{mc}/{loader}/server/jar} 实测 **404**，官方不提供服务端启动器 jar；
     * 只有 {@code .../server/json}（一个启动 profile，不含可执行 jar）。
     * 所以产物只能是 {@code quilt-installer}，由运行时那层去跑
     * {@code java -jar quilt-installer.jar install server <mc> <loader> ...}。
     */
    private static Artifact resolveQuilt(String mcVersion, AtomicBoolean cancelled) throws IOException {
        if (mcVersion.isEmpty()) {
            throw new IllegalArgumentException("Quilt 需要指定 MC 版本");
        }
        String loaderVersion = ServerCoreVersions.latestCoreVersion(ServerCore.QUILT, mcVersion);
        String url = ServerCoreVersions.fetchInstallerUrl(ServerCore.QUILT, cancelled);
        return new Artifact(ServerCore.QUILT, ArtifactKind.INSTALLER, mcVersion, loaderVersion,
                "quilt-installer.jar", asList(DownloadSource.of("QuiltMC 官方", url)),
                "", "", "", -1L,
                "官方无服务端启动器 jar（server/jar 为 404），需运行安装器生成服务端目录");
    }

    // ======================================================================
    // Forge
    // ======================================================================

    /**
     * Forge：installer jar。
     *
     * <p>★ **1.5.1 及更早没有 installer**：实测 1.4.2 / 1.4.6 / 1.4.7 / 1.5.1 在官方 maven 上
     * 两种目录写法都是 404，那些年代只发布 {@code -universal.zip}（要手工丢进原版服务端 jar）。
     * 从 1.5.2 起才有 {@code -installer.jar}（1.5.2/1.6.1/1.6.4 实测 200）。
     * 所以这里**明确报错**而不是给一个必然 404 的地址 —— 用户看到的应该是
     * 「这个 MC 版本的 Forge 没有安装器」，而不是四个来源挨个超时后的天书。
     *
     * <p>★ 目录名规则不统一（见 {@link #FORGE_SUFFIX_MC}）。为了不赌，这里把
     * 「按规则算出来的路径」放第一、「另一种写法」放第二，靠
     * {@link MultiSourceDownload} 的 404 换源兜住 —— 一次额外的请求比猜错整个装不上好。
     *
     * <p>★ 官方 maven 与 BMCLAPI 镜像都有这两个候选，四个组合按「镜像优先」排列：
     * 国内直连 {@code maven.minecraftforge.net} 常常几十秒才通。
     */
    private static Artifact resolveForge(String mcVersion, String forgeVersion, AtomicBoolean cancelled)
            throws IOException {
        if (mcVersion.isEmpty()) {
            throw new IllegalArgumentException("Forge 需要指定 MC 版本");
        }
        if (!forgeHasInstaller(mcVersion)) {
            throw new IOException("Forge 在 MC " + mcVersion + " 上只有 universal.zip，没有安装器；"
                    + "请改用 1.5.2 或更新的 MC 版本");
        }
        String ver = forgeVersion;
        if (ver == null || ver.isEmpty()) {
            ver = ServerCoreVersions.latestCoreVersion(ServerCore.FORGE, mcVersion);
        }
        List<DownloadSource> sources = forgeInstallerSources(mcVersion, ver);
        return new Artifact(ServerCore.FORGE, ArtifactKind.INSTALLER, mcVersion, ver,
                "forge-" + mcVersion + "-" + ver + "-installer.jar", sources, "", "", "", -1L,
                "需运行安装器（--installServer）生成 libraries 与启动参数");
    }

    /**
     * 该 (核心, MC 版本) 组合能不能拿到可用的安装/启动产物。
     *
     * <p>目前只有 Forge 会出现 false：1.5.1 及更早只发布 universal.zip（没有安装器）。
     * 其它核心都返回 true（真正的可用性要靠实际请求才知道，这里只做「已知不可用」的快速判定）。
     */
    public static boolean supportsInstall(ServerCore core, String mcVersion) {
        if (core == ServerCore.FORGE) {
            return forgeHasInstaller(mcVersion == null ? "" : mcVersion.trim());
        }
        return true;
    }

    /**
     * 该 MC 版本有没有 Forge 安装器。分界线 1.5.2（实测：1.5.1 及更早两种写法全 404，
     * 1.5.2 起 200）。
     */
    static boolean forgeHasInstaller(String mcVersion) {
        String[] parts = mcVersion.split("\\.");
        if (parts.length < 2) {
            return true;
        }
        try {
            int major = Integer.parseInt(parts[0]);
            int minor = Integer.parseInt(parts[1]);
            if (major != 1) {
                return true;
            }
            if (minor != 5) {
                return minor >= 6;
            }
            // 1.5.x：只有 1.5.2 有安装器
            return parts.length >= 3 && "2".equals(parts[2]);
        } catch (NumberFormatException e) {
            return true;
        }
    }

    /** 生成 Forge 安装器的候选源列表：BMCLAPI 镜像在前、官方在后，每种各两个目录写法。 */
    static List<DownloadSource> forgeInstallerSources(String mcVersion, String forgeVersion) {
        List<String> paths = forgeMavenPaths(mcVersion, forgeVersion);
        List<DownloadSource> sources = new ArrayList<>();
        for (String path : paths) {
            sources.add(DownloadSource.of("BMCLAPI 镜像", BMCLAPI + "/maven/" + path));
        }
        for (String path : paths) {
            sources.add(DownloadSource.of("Forge 官方", FORGE_MAVEN + "/" + path));
        }
        return sources;
    }

    /** 相对 maven 根目录的两种候选路径（首选在前）。 */
    static List<String> forgeMavenPaths(String mcVersion, String forgeVersion) {
        String plain = "net/minecraftforge/forge/" + mcVersion + "-" + forgeVersion + "/"
                + "forge-" + mcVersion + "-" + forgeVersion;
        String suffixed = "net/minecraftforge/forge/" + mcVersion + "-" + forgeVersion + "-" + mcVersion + "/"
                + "forge-" + mcVersion + "-" + forgeVersion + "-" + mcVersion;
        List<String> paths = new ArrayList<>(2);
        if (FORGE_SUFFIX_MC.contains(mcVersion)) {
            paths.add(suffixed + "-installer.jar");
            paths.add(plain + "-installer.jar");
        } else {
            paths.add(plain + "-installer.jar");
            paths.add(suffixed + "-installer.jar");
        }
        return paths;
    }

    // ======================================================================
    // NeoForge
    // ======================================================================

    /**
     * NeoForge 的 artifactId 在 1.20.1 上还叫 {@code forge}（版本号也还用 Forge 的 47.1.x），
     * 从 20.2 起才改成 {@code neoforge}。实测：
     * <ul>
     *   <li>{@code /maven/net/neoforged/forge/1.20.1-47.1.105/forge-1.20.1-47.1.105-installer.jar} → 200</li>
     *   <li>{@code /maven/net/neoforged/neoforge/47.1.105/neoforge-47.1.105-installer.jar} → 404</li>
     *   <li>{@code /maven/net/neoforged/neoforge/21.1.72/neoforge-21.1.72-installer.jar} → 200</li>
     * </ul>
     * 官方 maven 在本机常连不上（实测超时），所以 BMCLAPI 的两个候选排前面。
     */
    private static Artifact resolveNeoForge(String mcVersion, String neoVersion, AtomicBoolean cancelled)
            throws IOException {
        if (mcVersion.isEmpty()) {
            throw new IllegalArgumentException("NeoForge 需要指定 MC 版本");
        }
        String ver = neoVersion;
        if (ver == null || ver.isEmpty()) {
            ver = ServerCoreVersions.latestCoreVersion(ServerCore.NEOFORGE, mcVersion);
        }
        List<String> paths = neoForgeMavenPaths(mcVersion, ver);
        List<DownloadSource> sources = new ArrayList<>();
        for (String path : paths) {
            sources.add(DownloadSource.of("BMCLAPI 镜像", BMCLAPI + "/maven/" + path));
        }
        for (String path : paths) {
            sources.add(DownloadSource.of("NeoForged 官方", NEOFORGE_MAVEN + "/" + path));
        }
        return new Artifact(ServerCore.NEOFORGE, ArtifactKind.INSTALLER, mcVersion, ver,
                "neoforge-" + ver + "-installer.jar", sources, "", "", "", -1L,
                "需运行安装器（--installServer）生成 libraries 与启动参数");
    }

    /** NeoForge 安装器的候选 maven 路径。1.20.1 的 47.1.x 走 forge 坐标，其余走 neoforge 坐标。 */
    static List<String> neoForgeMavenPaths(String mcVersion, String neoVersion) {
        List<String> paths = new ArrayList<>(2);
        boolean legacyCoordinates = neoVersion.startsWith("47.");
        String legacy = "net/neoforged/forge/" + mcVersion + "-" + neoVersion + "/"
                + "forge-" + mcVersion + "-" + neoVersion + "-installer.jar";
        String modern = "net/neoforged/neoforge/" + neoVersion + "/neoforge-" + neoVersion + "-installer.jar";
        if (legacyCoordinates) {
            paths.add(legacy);
            paths.add(modern);
        } else {
            paths.add(modern);
            paths.add(legacy);
        }
        return paths;
    }

    // ======================================================================
    // 工具
    // ======================================================================

    private static List<DownloadSource> asList(DownloadSource... sources) {
        List<DownloadSource> list = new ArrayList<>(sources.length);
        Collections.addAll(list, sources);
        return list;
    }

    /** 供 UI 显示的一句摘要：产物形态 + 是否还要跑安装器 */
    public static String describeKind(ArtifactKind kind) {
        switch (kind) {
            case SERVER_JAR:
                return "服务端 jar，下载即可启动";
            case SERVER_LAUNCHER:
                return "服务端启动器，首次启动自动补库";
            case INSTALLER:
                return "安装器，需先运行安装";
            default:
                return String.valueOf(kind).toLowerCase(Locale.ROOT);
        }
    }
}
