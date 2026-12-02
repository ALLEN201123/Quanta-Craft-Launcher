package com.qcl.launcher.launcher.mod;

import android.os.AsyncTask;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.qcl.launcher.launcher.MainActivity;
import com.qcl.launcher.manifest.AppManifest;
import com.qcl.launcher.launcher.download.PatchMerger;
import com.qcl.launcher.launcher.download.game.LegacyArchiveInstallTask;
import com.qcl.launcher.launcher.download.game.LegacyVersionArchive;
import com.qcl.launcher.launcher.download.game.VersionManifest;
import com.qcl.launcher.launcher.game.Argument;
import com.qcl.launcher.launcher.game.Artifact;
import com.qcl.launcher.launcher.game.Library;
import com.qcl.launcher.launcher.game.RuledArgument;
import com.qcl.launcher.launcher.game.Version;
import com.qcl.launcher.launcher.list.install.DownloadTaskListAdapter;
import com.qcl.launcher.launcher.list.install.DownloadTaskListBean;
import com.qcl.launcher.launcher.mod.qclpack.QclModpackProvider;
import com.qcl.launcher.launcher.setting.game.PrivateGameSetting;
import com.qcl.launcher.launcher.uis.game.download.DownloadUrlSource;
import com.qcl.launcher.task.DownloadTask;
import com.qcl.launcher.utils.file.FileStringUtils;
import com.qcl.launcher.utils.gson.GsonUtils;
import com.qcl.launcher.utils.gson.JsonUtils;
import com.qcl.launcher.utils.io.DownloadUtil;
import com.qcl.launcher.utils.io.NetworkUtils;
import com.qcl.launcher.utils.io.ZipTools;
import com.qcl.launcher.utils.platform.Bits;

import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;

/**
 * ★ 1.5.0：所有整合包安装任务的公共基类。
 *
 * 【为什么要这个类】
 * QCL 里原先只有 {@code MultiMCModpackInstallTask} 是真实实现（已实机验证），
 * Curse / Modrinth / MCBBS / HMCL 四个提供器的 InstallTask 都是 18 行空壳
 * （构造函数空、doInBackground 直接 return null），而且 UI 里还有一道
 * 「不是 MultiMC 就弹不支持」的拦截 —— 所以除 MultiMC 外，导入任何格式都装不出东西。
 *
 * QCL 没有 fclcore 那套组件（GameBuilder / DefaultDependencyManager /
 * DefaultGameRepository / ModpackInstallTask / MinecraftInstanceTask / Unzipper /
 * CompressingUtils），所以不能照抄 FCL 的 Task 框架写法。这里照
 * {@code MultiMCModpackInstallTask} 那种「AsyncTask 内联、一步做完」的模式，
 * 把解包、写配置、准备本体、装加载器、下 mod 全部串在 {@link #install()} 里。
 *
 * 【与 MultiMCModpackInstallTask 的关系 —— 为什么有一份重复实现】
 * MultiMC 那个类已经实机验证过，**绝对不许破坏它现有行为**，所以它保持原样、
 * 不去继承本类。本类里的通用方法（进度行上报 / 解包 / 基础版本准备 / 关文件校验等）
 * 因此是它的**一份有意为之的拷贝**。重复是刻意的：宁可多一份代码，
 * 也不去动那个已经跑通的类。改这里的时候要注意与 MultiMC 那份保持同样的语义。
 *
 * 【按 zip 内容判别，而不是只信 manifest 类型】
 * {@link #detectPackFormat(ZipFile)} 只看包里的文件，用来给「manifest 解析失败」
 * 的兜底路径（{@link GenericModpackInstallTask}）选对解包目标目录。
 */
public abstract class BaseModpackInstallTask extends AsyncTask<Object, Integer, Exception> {

    // ==================== 格式常量（按 zip 内容判别用） ====================

    public static final String FORMAT_MULTIMC = "multimc";
    public static final String FORMAT_CURSE = "curse";
    public static final String FORMAT_MODRINTH = "modrinth";
    public static final String FORMAT_MCBBS = "mcbbs";
    public static final String FORMAT_HMCL = "hmcl";
    public static final String FORMAT_UNKNOWN = "unknown";

    // ==================== 进度与结果回调 ====================

    /**
     * 整合包安装需要一个能拿到游戏目录的入口。
     * 任务的部分构造签名要保持与原提供器一致（提供器里 new 的时候没有 Activity），
     * 所以由 UI 在触发安装前先 setActivity(...)。
     */
    protected static MainActivity sActivity;

    public static void setActivity(MainActivity activity) {
        sActivity = activity;
    }

    /** UI 侧接进度与结果用；不设也能跑，只是没有回调。 */
    public interface ProgressListener {
        void onProgress(int percent);

        void onFinished(Exception error);
    }

    protected ProgressListener listener;

    public void setListener(ProgressListener listener) {
        this.listener = listener;
    }

    /** 解包时的相对路径过滤器（整合包格式各有各的排除规则） */
    public interface PathFilter {
        boolean accept(String relativePath);
    }

    @Override
    protected void onProgressUpdate(Integer... values) {
        super.onProgressUpdate(values);
        if (listener != null && values != null && values.length > 0 && values[0] != null) {
            listener.onProgress(values[0]);
        }
    }

    @Override
    protected void onPostExecute(Exception error) {
        super.onPostExecute(error);
        if (listener != null) {
            listener.onFinished(error);
        }
    }

    // ==================== 基础字段 ====================

    protected final MainActivity activity;
    protected final File zipFile;
    protected final Modpack modpack;
    protected final String name;

    /** 进度列表出口（可为 null：只有百分比条时） */
    protected final DownloadTaskListAdapter adapter;

    protected BaseModpackInstallTask(MainActivity activity, File zipFile, Modpack modpack,
                                    String name, DownloadTaskListAdapter adapter) {
        this.activity = activity;
        this.zipFile = zipFile;
        this.modpack = modpack;
        this.name = name;
        this.adapter = adapter;
    }

    /** 子类实现真正的安装步骤。 */
    protected abstract void install() throws Exception;

    @Override
    protected Exception doInBackground(Object... objArr) {
        if (activity == null) {
            return new IOException("整合包安装缺少 Activity（BaseModpackInstallTask.setActivity 没有被调用）");
        }
        try {
            install();
            return null;
        } catch (Exception e) {
            e.printStackTrace();
            return e;
        }
    }

    // ==================== 进度行上报（与 MultiMCModpackInstallTask 同语义） ====================

    /** 往进度列表里加一行 */
    protected DownloadTaskListBean addRow(String rowName) {
        DownloadTaskListBean bean = new DownloadTaskListBean(rowName, "", "", "");
        if (adapter != null) {
            activity.runOnUiThread(() -> {
                if (!isCancelled()) adapter.addDownloadTask(bean);
            });
        }
        return bean;
    }

    protected void rowProgress(DownloadTaskListBean bean, int percent) {
        if (bean == null) return;
        bean.progress = percent;
        if (adapter != null) {
            activity.runOnUiThread(() -> {
                if (!isCancelled()) adapter.onProgress(bean);
            });
        }
    }

    protected void rowDone(DownloadTaskListBean bean) {
        if (bean == null) return;
        bean.progress = 100;
        if (adapter != null) {
            activity.runOnUiThread(() -> {
                if (!isCancelled()) adapter.onComplete(bean);
            });
        }
    }

    /** 整包总进度（0-100），没有进度列表时退回给 ProgressListener */
    protected void reportOverall(int percent) {
        publishProgress(percent);
    }

    // ==================== 公共工具 ====================

    /**
     * ★ 解析整合包清单必须用这个 Gson，不能用裸的 new Gson()。
     * Library.name 字段类型是 Artifact，裸 Gson 会抛
     * IllegalStateException: Expected BEGIN_OBJECT but was STRING。
     */
    protected static Gson gson() {
        return JsonUtils.defaultGsonBuilder()
                .registerTypeAdapter(Artifact.class, new Artifact.Serializer())
                .registerTypeAdapter(Bits.class, new Bits.Serializer())
                .registerTypeAdapter(RuledArgument.class, new RuledArgument.Serializer())
                .registerTypeAdapter(Argument.class, new Argument.Deserializer())
                .create();
    }

    protected Charset encoding() throws IOException {
        if (modpack != null && modpack.getEncoding() != null) {
            return modpack.getEncoding();
        }
        return ZipTools.findSuitableEncoding(zipFile.toPath());
    }

    protected ZipFile openZip() throws IOException {
        return ZipTools.openZipFile(zipFile.toPath(), encoding());
    }

    /** 游戏目录（.minecraft 根） */
    protected File gameDir() {
        return new File(activity.launcherSetting.gameFileDirectory);
    }

    /**
     * ★★★【2026-10-06 修复 · 用户实测"整合包 mod 一个都没生效"】
     *
     * <p>版本的「**运行目录**」—— 必须按**该版本自己的版本隔离设置**决定，照 FCL 的
     * {@code DefaultGameRepository.getRunDirectory(version)}：
     * <ul>
     *   <li>{@code gameDirSetting.type == 0} → 游戏根目录（未开隔离）</li>
     *   <li>{@code gameDirSetting.type == 1} → **版本目录** {@code versions/&lt;name&gt;/}（开了隔离）</li>
     *   <li>其它 → 玩家自定义的路径 {@code path}</li>
     * </ul>
     *
     * <p><b>为什么必须这样</b>：整合包安装（overrides 解包、manifest 里的 mods 下载）之前一律
     * 写死到 {@link #gameDir()}（游戏根目录）。但对**开了版本隔离**的版本，游戏只读
     * {@code versions/&lt;name&gt;/} —— 实测现象：
     * {@code .minecraft/mods} 里躺着 49 个 mod，而 {@code versions/&lt;name&gt;/mods} 是空的，
     * 游戏启动日志只有 "Loading 4 mods"（全是加载器自带的），玩家看到的就是"一堆模组没装上"。
     *
     * <p>取设置的方式与 {@code FabricAPIInstallTask} 一致：优先读该版本目录下的 {@code qcl.cfg}，
     * 读不到再退回全局私有设置。
     */
    protected File runDir() {
        try {
            String root = activity.launcherSetting.gameFileDirectory;
            String vdir = root + File.separator + "versions" + File.separator + name;
            // ★★★ 照 GameManagerUI.getGameDir（全局游戏设置里的「版本隔离」）：
            //   版本目录下的 qcl.cfg 若存在且「强制开启」或「开启」→ 用版本自己的设置；
            //   否则一律用全局 AppManifest.SETTING_DIR/private_game_setting.json。
            String settingPath = vdir + File.separator + "qcl.cfg";
            boolean useVersionCfg = new File(settingPath).exists()
                    && GsonUtils.getPrivateGameSettingFromFile(settingPath) != null
                    && (GsonUtils.getPrivateGameSettingFromFile(settingPath).forceEnable
                        || GsonUtils.getPrivateGameSettingFromFile(settingPath).enable);
            String finalSettingPath = useVersionCfg
                    ? settingPath
                    : AppManifest.SETTING_DIR + "/private_game_setting.json";
            PrivateGameSetting s = GsonUtils.getPrivateGameSettingFromFile(finalSettingPath);
            if (s != null && s.gameDirSetting != null) {
                File d = new File(PrivateGameSetting.getGameDir(root, vdir, s.gameDirSetting));
                //noinspection ResultOfMethodCallIgnored
                d.mkdirs();
                return d;
            }
        } catch (Throwable t) {
            android.util.Log.w("ModpackInstall", "读取版本隔离设置失败，退回游戏根目录", t);
        }
        return gameDir();
    }

    protected File versionDir(String versionName) {
        return new File(gameDir(), "versions" + File.separator + versionName);
    }

    protected File gameVersionDir(String gameVersion) {
        return new File(gameDir(), "versions" + File.separator + gameVersion);
    }

    protected static void writeStream(InputStream in, File target) throws IOException {
        byte[] buffer = new byte[8192];
        try (OutputStream out = new FileOutputStream(target)) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            out.flush();
        }
    }

    protected static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        return new String(out.toByteArray(), "UTF-8");
    }

    protected static String sha1Hex(File file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] buffer = new byte[8192];
            try (InputStream in = new FileInputStream(file)) {
                int read;
                while ((read = in.read(buffer)) != -1) {
                    digest.update(buffer, 0, read);
                }
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : digest.digest()) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IOException("SHA-1 计算失败: " + file, e);
        }
    }

    protected DownloadTask.DownloadFeedback noopFeedback() {
        return new DownloadTask.DownloadFeedback() {
            @Override
            public void updateProgress(long curr, long max) {
            }

            @Override
            public void updateSpeed(String speed) {
            }
        };
    }

    /**
     * ★★★★★ 2026-10-11 新增：**带进度上报**的反馈 —— 让整合包安装时每个文件那一行
     * 的进度条真的动起来。
     *
     * <p>用户实测（原话）：「我下载的整合包的那些进度条根本不动」。
     *
     * <p>根因：原来 {@link #downloadOne(String, File)} 把 `noopFeedback()` 传给
     * {@code DownloadUtil.downloadFile} —— 那是个**什么都不做**的反馈，
     * 于是单个文件的**字节级下载进度从来没上报过**；
     * 而整包那行只在"每下完一个文件"时跳一次，小文件秒下完 ⇒ 看着就是完全不动。
     *
     * <p>这里换成真实反馈：把已下载/总大小换算成百分比回写该行。
     * ★ 做了节流：百分比没变就不上报（避免小文件疯狂刷 UI 导致卡顿）。
     *
     * @param row 该文件对应的进度行；为 null 时退化为空反馈
     */
    protected DownloadTask.DownloadFeedback rowFeedback(final DownloadTaskListBean row) {
        if (row == null) {
            return noopFeedback();
        }
        return new DownloadTask.DownloadFeedback() {
            private int lastPercent = -1;

            @Override
            public void updateProgress(long curr, long max) {
                if (max <= 0) {
                    return;
                }
                int percent = (int) (100L * curr / max);
                if (percent < 0) {
                    percent = 0;
                } else if (percent > 100) {
                    percent = 100;
                }
                if (percent == lastPercent) {
                    return;   // 节流：没变化就不刷
                }
                lastPercent = percent;
                rowProgress(row, percent);
            }

            @Override
            public void updateSpeed(String speed) {
            }
        };
    }

    // ==================== zip 遍历 / 解包 ====================

    protected boolean existsDirectory(ZipFile zip, String path) {
        String prefix = path + "/";
        Enumeration<ZipArchiveEntry> entries = zip.getEntries();
        while (entries.hasMoreElements()) {
            if (entries.nextElement().getName().replace('\\', '/').startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    protected int countEntries(ZipFile zip, String subDirectory) {
        int count = 0;
        String prefix = subDirectory == null ? "" : subDirectory.replace('\\', '/');
        Enumeration<ZipArchiveEntry> entries = zip.getEntries();
        while (entries.hasMoreElements()) {
            ZipArchiveEntry entry = entries.nextElement();
            if (!entry.isDirectory() && entry.getName().replace('\\', '/').startsWith(prefix)) {
                count++;
            }
        }
        return count;
    }

    protected ZipArchiveEntry findEntryBySuffix(ZipFile zip, String suffix) {
        Enumeration<ZipArchiveEntry> entries = zip.getEntries();
        while (entries.hasMoreElements()) {
            ZipArchiveEntry entry = entries.nextElement();
            if (entry.isDirectory()) {
                continue;
            }
            if (entry.getName().replace('\\', '/').endsWith(suffix)) {
                return entry;
            }
        }
        return null;
    }

    /** 读 zip 里某个条目的文本（不存在返回 null） */
    protected String readTextEntry(ZipFile zip, String entryName) {
        try {
            ZipArchiveEntry entry = zip.getEntry(entryName);
            if (entry == null) {
                entry = findEntryBySuffix(zip, "/" + entryName);
            }
            if (entry == null) {
                return null;
            }
            try (InputStream in = zip.getInputStream(entry)) {
                return readAll(in);
            }
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 把 zip 里的 subDirectory（相对路径，调用方保证不成前缀歧义）整棵解到 dest。
     *
     * @param subDirectory 形如 "overrides/" 或 "minecraft/"；传 "" 表示整个 zip
     * @param filter       相对路径过滤器，null 表示全收
     * @return 每个落盘文件的 SHA-1 清单（相对路径），照 FCL 的 overrides 语义
     */
    protected List<ModpackConfiguration.FileInformation> extractDirectory(
            ZipFile zip, String subDirectory, File dest, DownloadTaskListBean row, PathFilter filter)
            throws IOException {
        List<ModpackConfiguration.FileInformation> overrides =
                new ArrayList<ModpackConfiguration.FileInformation>();
        String prefix = subDirectory == null ? "" : subDirectory.replace('\\', '/');
        while (prefix.startsWith("/")) prefix = prefix.substring(1);
        if (!prefix.isEmpty() && !prefix.endsWith("/")) prefix += "/";

        //noinspection ResultOfMethodCallIgnored
        dest.mkdirs();

        int total = countEntries(zip, prefix);
        int done = 0;

        Enumeration<ZipArchiveEntry> entries = zip.getEntries();
        while (entries.hasMoreElements()) {
            ZipArchiveEntry entry = entries.nextElement();
            if (entry.isDirectory()) {
                continue;
            }
            String entryName = entry.getName().replace('\\', '/');
            if (!entryName.startsWith(prefix)) {
                continue;
            }
            String relative = entryName.substring(prefix.length());
            if (relative.isEmpty()) {
                continue;
            }
            if (filter != null && !filter.accept(relative)) {
                continue;
            }
            File target = new File(dest, relative);
            File parent = target.getParentFile();
            if (parent != null) {
                //noinspection ResultOfMethodCallExpected
                parent.mkdirs();
            }
            // ★★★ 1.5.0 用户要求「整合包安装列出的文件只显示一条、看不到正在下载什么」：
            //   原来整个解包过程只对应**一个** row（"解包整合包"），几千个文件全挤在那一行里
            //   ⇒ 玩家只看到一行、看不到当前在处理哪个文件。
            //   ⇒ 现在每个文件**单独一行**，并在写入过程中滚动到最新行（行已由
            //     InstallPackageUI 的 AdapterDataObserver 自动滚动）。
            DownloadTaskListBean fileRow = addRow("  " + relative);
            try (InputStream in = zip.getInputStream(entry)) {
                writeStream(in, target);
            }
            overrides.add(new ModpackConfiguration.FileInformation(relative, sha1Hex(target)));
            rowDone(fileRow);
            done++;
            if (total > 0) {
                rowProgress(row, (int) (100.0 * done / total));
                reportOverall(2 + (int) (60.0 * done / total));
            }
        }
        return overrides;
    }

    /**
     * ★ 在 zip 里找任意层级下的目录前缀（例如 "overrides" → "MyPack/overrides/"）。
     * 有些整合包会在最外层再套一个目录，顶层找不到时必须往下找一层。
     */
    protected String findDirectoryPrefix(ZipFile zip, String directoryName) {
        String needle = "/" + directoryName + "/";
        Enumeration<ZipArchiveEntry> entries = zip.getEntries();
        while (entries.hasMoreElements()) {
            String n = entries.nextElement().getName().replace('\\', '/');
            if (n.startsWith(directoryName + "/")) {
                return directoryName + "/";
            }
            int idx = n.indexOf(needle);
            if (idx >= 0) {
                return n.substring(0, idx + 1 + directoryName.length() + 1);
            }
        }
        return null;
    }

    /** 在 zip 里挑出实际存在的目录前缀（带尾部斜杠），用于「按内容判别 overrides 目录」 */
    protected List<String> resolveExistingPrefixes(ZipFile zip, String... candidates) {
        List<String> result = new ArrayList<String>();
        for (String candidate : candidates) {
            if (candidate == null) continue;
            String name = candidate.replace('\\', '/');
            while (name.startsWith("/")) name = name.substring(1);
            while (name.endsWith("/")) name = name.substring(0, name.length() - 1);
            if (name.isEmpty()) continue;
            String prefix;
            if (existsDirectory(zip, name)) {
                prefix = name + "/";
            } else {
                // 有些包外面多套一层目录：MyPack/overrides/…
                prefix = findDirectoryPrefix(zip, name);
            }
            if (prefix != null && !result.contains(prefix)) {
                result.add(prefix);
            }
        }
        return result;
    }

    /** 把多个前缀目录依次解到同一个 dest，返回合并后的 overrides 清单 */
    protected List<ModpackConfiguration.FileInformation> extractPrefixes(
            ZipFile zip, List<String> prefixes, File dest, DownloadTaskListBean row, PathFilter filter)
            throws IOException {
        List<ModpackConfiguration.FileInformation> all =
                new ArrayList<ModpackConfiguration.FileInformation>();
        for (String prefix : prefixes) {
            all.addAll(extractDirectory(zip, prefix, dest, row, filter));
        }
        return all;
    }

    // ==================== 按 zip 内容判别格式 ====================

    public static String detectPackFormat(ZipFile zip) {
        if (zip.getEntry("modrinth.index.json") != null) return FORMAT_MODRINTH;
        if (zip.getEntry("mcbbs.packmeta") != null) return FORMAT_MCBBS;
        if (zip.getEntry("manifest.json") != null) {
            String text = null;
            try (InputStream in = zip.getInputStream(zip.getEntry("manifest.json"))) {
                text = readAll(in);
            } catch (Throwable ignored) {
            }
            // Curse 与 MCBBS 都用 manifest.json，MCBBS 独有 addons / launchInfo / fileApi
            if (text != null && (text.contains("\"addons\"") || text.contains("\"launchInfo\"")
                    || text.contains("\"fileApi\""))) {
                return FORMAT_MCBBS;
            }
            return FORMAT_CURSE;
        }
        if (zip.getEntry("minecraft/pack.json") != null
                || findEntryBySuffixStatic(zip, "minecraft/pack.json") != null) {
            return FORMAT_HMCL;
        }
        if (zip.getEntry("instance.cfg") != null
                || findEntryBySuffixStatic(zip, "instance.cfg") != null) {
            return FORMAT_MULTIMC;
        }
        return FORMAT_UNKNOWN;
    }

    private static ZipArchiveEntry findEntryBySuffixStatic(ZipFile zip, String suffix) {
        Enumeration<ZipArchiveEntry> entries = zip.getEntries();
        while (entries.hasMoreElements()) {
            ZipArchiveEntry entry = entries.nextElement();
            if (entry.isDirectory()) {
                continue;
            }
            if (entry.getName().replace('\\', '/').endsWith(suffix)) {
                return entry;
            }
        }
        return null;
    }

    // ==================== 基础游戏版本（本体） ====================

    /**
     * ★ 保证 versions/&lt;整合包名&gt;/ 下有可用的 &lt;name&gt;.jar 与 &lt;name&gt;.json。
     *
     * 与 MultiMCModpackInstallTask.ensureGameInstalled 相比多了一条更省事的路径：
     *   ① 本地已经装了 gameVersion 这个原版版本 → 直接把它的 jar 与 json **复制**过来
     *      （json 里的 id / jar 改成整合包名，本体自包含，启动器按
     *       versions/&lt;name&gt;/&lt;name&gt;.jar 找 jar，见 LaunchVersion.fromDirectory）
     *   ② 本地没有 → 照 MultiMC 的老路：BMCL 版本清单拿 jar 地址 → 下载 →
     *      兜底走 betacraft 归档清单 + buildLegacyJson
     */
    protected void ensureBaseVersionInstalled(File versionDir, String gameVersion) throws Exception {
        File jar = new File(versionDir, name + ".jar");
        File json = new File(versionDir, name + ".json");
        if (jar.isFile() && jar.length() > 0 && json.isFile()) {
            return;   // 已经齐了
        }
        //noinspection ResultOfMethodCallIgnored
        versionDir.mkdirs();

        if (gameVersion != null && !gameVersion.isEmpty()) {
            File baseDir = gameVersionDir(gameVersion);
            File baseJson = new File(baseDir, gameVersion + ".json");
            File baseJar = new File(baseDir, gameVersion + ".jar");
            if (baseJson.isFile() && baseJar.isFile() && baseJar.length() > 0) {
                if (!jar.isFile() || jar.length() == 0) {
                    com.qcl.launcher.utils.file.FileUtils.copyFile(baseJar.getAbsolutePath(), jar.getAbsolutePath());
                }
                try {
                    JsonObject obj = new JsonParser()
                            .parse(FileStringUtils.getStringFromFile(baseJson.getAbsolutePath()))
                            .getAsJsonObject();
                    obj.addProperty("id", name);
                    obj.addProperty("jar", name);
                    FileStringUtils.writeFile(json.getAbsolutePath(), obj.toString());
                    android.util.Log.i("ModpackInstall", "已从本地版本 " + gameVersion
                            + " 复制基础版本到 versions/" + name);
                    return;
                } catch (Throwable t) {
                    android.util.Log.w("ModpackInstall", "复制本地版本 json 失败，改走远程下载", t);
                }
            }
        }

        downloadBaseVersionRemote(versionDir, gameVersion);
    }

    /**
     * 照 MultiMCModpackInstallTask.ensureGameInstalled：本机没有原版时远程下本体。
     * 优先 BMCL（国内直连、远古版本也在），失败再走 betacraft 归档清单。
     */
    protected void downloadBaseVersionRemote(File versionDir, String gameVersion) throws Exception {
        if (gameVersion == null || gameVersion.isEmpty()) {
            throw new IOException("整合包里没写游戏版本，启动器不知道该下载哪个本体。");
        }
        File jar = new File(versionDir, name + ".jar");
        File jsonFile = new File(versionDir, name + ".json");
        //noinspection ResultOfMethodCallIgnored
        versionDir.mkdirs();

        String jarUrl = null;

        // ---- 1) BMCL 版本清单 ----
        try {
            int source = DownloadUrlSource.getSource(activity.launcherSetting.downloadUrlSource);
            String versionJsonUrl = DownloadUrlSource.getSubUrl(source, DownloadUrlSource.VERSION_JSON)
                    + "/version/" + gameVersion + "/json";
            String rawJson = NetworkUtils.doGet(NetworkUtils.toURL(versionJsonUrl));
            if (rawJson != null && !rawJson.isEmpty()) {
                JsonObject obj = new JsonParser().parse(rawJson).getAsJsonObject();
                JsonObject dl = obj.has("downloads") ? obj.getAsJsonObject("downloads") : null;
                if (dl != null && dl.has("client")) {
                    JsonObject client = dl.getAsJsonObject("client");
                    if (client.has("url")) {
                        jarUrl = DownloadUrlSource.replaceSubUrl(client.get("url").getAsString(), source,
                                DownloadUrlSource.VERSION_JAR);
                        // 版本 json 落盘，但 id / jar 要改成整合包名
                        obj.addProperty("id", name);
                        obj.addProperty("jar", name);
                        FileStringUtils.writeFile(jsonFile.getAbsolutePath(), obj.toString());
                    }
                }
            }
        } catch (Exception ignored) {
            // 拿不到就走下面的归档兜底
        }

        // ---- 2) 兜底：betacraft 归档清单 ----
        if (jarUrl == null) {
            VersionManifest.Version target = null;
            for (VersionManifest.Version v : LegacyVersionArchive.entries(activity)) {
                if (gameVersion.equals(v.id)) {
                    target = v;
                    break;
                }
            }
            if (target == null) {
                throw new IOException("这个整合包需要游戏本体 " + gameVersion + "，"
                        + "但启动器没有它的下载地址（BMCL 与归档清单里都没有）。"
                        + "请先在「下载 → 游戏」里把 " + gameVersion + " 装好，再来装整合包。");
            }
            jarUrl = LegacyArchiveInstallTask.resolveJarUrl(target.url);
            FileStringUtils.writeFile(jsonFile.getAbsolutePath(),
                    LegacyArchiveInstallTask.buildLegacyJson(activity, name, jarUrl));
        }

        DownloadTaskListBean row = addRow("下载游戏本体 " + gameVersion);
        final String finalJarUrl = jarUrl;
        boolean ok = DownloadUtil.downloadFile(jarUrl, jar.getAbsolutePath(), null,
                new DownloadTask.DownloadFeedback() {
                    @Override
                    public void updateProgress(long curr, long max) {
                        if (max <= 0) return;
                        row.progress = (int) (100 * curr / max);
                        if (adapter != null) {
                            activity.runOnUiThread(() -> {
                                if (!isCancelled()) adapter.onProgress(row);
                            });
                        }
                    }

                    @Override
                    public void updateSpeed(String speed) {
                    }
                });
        if (!ok) {
            //noinspection ResultOfMethodCallIgnored
            jar.delete();
            rowDone(row);
            throw new IOException("下载游戏本体失败：" + gameVersion + "\n" + finalJarUrl);
        }
        rowDone(row);
    }

    // ==================== 加载器（best-effort） ====================

    /**
     * 把整合包声明的加载器自动装好。
     *
     * <h2>★ 1.6.6 重写：Forge / NeoForge 不再跳过</h2>
     * 旧实现只处理 Fabric / Quilt（它们有 {@code profile/json} 接口，取回来就是一份
     * 「带库地址的 patch」），Forge / NeoForge / LiteLoader 直接
     * {@code continue} 跳过 —— 只在 logcat 留一句「请到下载页单独装一次」。
     *
     * 实测后果（用户反馈）：<b>CurseForge 的 Forge 整合包装完跟原版没区别</b>，
     * 因为 Forge 根本没装上。
     *
     * <h2>两条不同的安装路线（这是当初跳过的真正原因）</h2>
     * <ul>
     *   <li><b>Fabric / Quilt</b>：有现成的 profile json →
     *       下载库 + {@link PatchMerger} 合进版本 json 即可（纯数据操作）；</li>
     *   <li><b>Forge / NeoForge</b>：没有这种接口，必须
     *       <b>下载官方 installer 并运行它</b> —— 它会自己写出版本 json，
     *       还要跑 processor 生成 patch 过的 client jar。
     *       这里复用 QCL 服务端那套已经验证过的 {@code launchAPIInstaller}
     *       （见 {@code ServerHostActivity.startInstall}），
     *       它是 QCL 里唯一实际跑通过 jar 的路径。</li>
     * </ul>
     *
     * <p>★ 仍然是 <b>best-effort</b>：任何一步失败只记日志、不阻断整合包导入。
     * 但失败会<b>明确记录原因</b>（不再是一句「暂未自动安装」）。
     */
    protected void installLoaderBestEffort(File versionDir, String gameVersion, List<String> loaderIds) {
        if (loaderIds == null || loaderIds.isEmpty()) return;
        File jsonFile = new File(versionDir, name + ".json");

        for (String loaderId : loaderIds) {
            if (loaderId == null || loaderId.trim().isEmpty()) continue;
            String id = loaderId.trim();
            String lower = id.toLowerCase(Locale.ROOT);

            // ---- Fabric / Quilt：走 profile json 合并（原有逻辑，已验证） ----
            String metaUrl = null;
            String patchId = null;
            String patchVersion = null;
            if (lower.startsWith("fabric-")) {
                patchId = "fabric";
                patchVersion = id.substring("fabric-".length());
                metaUrl = "https://meta.fabricmc.net/v2/versions/loader/" + gameVersion
                        + "/" + patchVersion + "/profile/json";
            } else if (lower.startsWith("quilt-")) {
                patchId = "quilt";
                patchVersion = id.substring("quilt-".length());
                metaUrl = "https://meta.quiltmc.org/v3/versions/loader/" + gameVersion
                        + "/" + patchVersion + "/profile/json";
            }

            if (metaUrl != null) {
                DownloadTaskListBean row = addRow("安装加载器 " + id);
                if (!jsonFile.isFile()) {
                    android.util.Log.w("ModpackInstall", "版本 json 不存在，跳过 " + id);
                    rowDone(row);
                    continue;
                }
                try {
                    mergeLoaderProfile(jsonFile, metaUrl, patchId, patchVersion, row);
                } catch (Throwable t) {
                    android.util.Log.w("ModpackInstall",
                            "自动安装加载器 " + id + " 失败（已跳过，不阻断导入）", t);
                }
                rowDone(row);
                continue;
            }

            // ---- Forge / NeoForge：下载官方 installer 并运行 ----
            //
            //   ★ 先判 neoforge 再判 forge：`"neoforge-21.1.267"` 不以 `"forge-"` 开头，
            //     理论上不会误判，但把更长的前缀放前面是更稳的写法（以后再有人加
            //     "cleanroom-forge-" 之类也不会踩）。
            //   ★ 兼容三种写法（实测各 manifest 都用过）：
            //       "forge-47.2.20"       正常
            //       "forge"               只有家族名，没版本 → 取该 MC 版本的最新
            //       "neoforge-21.1.267"   正常
            final String forgeFamily;
            String forgeVersion;
            if (lower.startsWith("neoforge")) {
                forgeFamily = "neoforge";
                forgeVersion = id.length() > "neoforge".length()
                        ? id.substring("neoforge".length()).replaceFirst("^-", "") : "";
            } else if (lower.startsWith("forge")) {
                forgeFamily = "forge";
                forgeVersion = id.length() > "forge".length()
                        ? id.substring("forge".length()).replaceFirst("^-", "") : "";
            } else {
                // LiteLoader / Cleanroom / 其它：确实没有自动安装实现
                android.util.Log.i("ModpackInstall", "加载器 " + id
                        + " 暂不支持自动安装，请在「下载」页单独装一次");
                continue;
            }

            // 版本号缺失时去上游查该 MC 版本的最新 loader
            if (forgeVersion == null || forgeVersion.trim().isEmpty()) {
                forgeVersion = latestForgeVersion(forgeFamily, gameVersion);
                if (forgeVersion == null || forgeVersion.isEmpty()) {
                    android.util.Log.w("ModpackInstall", "查不到 " + forgeFamily
                            + " 对应 MC " + gameVersion + " 的版本号，跳过");
                    continue;
                }
            }

            DownloadTaskListBean row = addRow("安装加载器 " + id);
            try {
                installForgeFamily(versionDir, gameVersion, forgeFamily, forgeVersion, row);
            } catch (Throwable t) {
                android.util.Log.w("ModpackInstall",
                        "自动安装 " + forgeFamily + " " + forgeVersion
                                + " 失败（已跳过，不阻断导入）：" + t, t);
            }
            rowDone(row);
        }
    }

    /**
     * 下载并运行 Forge / NeoForge 官方 installer。
     *
     * <p>installer 会自己把版本 json 写到 {@code versions/<versionId>/}，
     * 所以这里不需要再合并任何东西 —— 只要确认它确实落地了。
     *
     * @param family  {@code "forge"} 或 {@code "neoforge"}
     * @param ver     loader 版本号（如 {@code 47.2.20} / {@code 21.1.267}）
     */
    private void installForgeFamily(File versionDir, String gameVersion,
                                    String family, String ver, DownloadTaskListBean row)
            throws Exception {
        // ① installer 的下载地址 —— ★ **BMCLAPI 镜像优先**
        //
        //   实测（本机 2026-11-22）：
        //     Forge 官方 maven       → 200（可用）
        //     NeoForge 官方 maven    → 连不上（DNS 被污染到 Meta/Twitter 的 IP）
        //     bmclapi2/maven/forge   → 200  5.97 MB
        //     bmclapi2/maven/neoforge→ 200  6.99 MB
        //   ⇒ 国内环境必须优先走 bmclapi2，官方地址留作后备。
        final String[] urls;
        final String fileName;
        if ("forge".equals(family)) {
            // Forge installer 的 maven 路径：net/minecraftforge/forge/<mc>-<ver>/forge-<mc>-<ver>-installer.jar
            final String art = gameVersion + "-" + ver;
            final String rel = "net/minecraftforge/forge/"
                    + art + "/forge-" + art + "-installer.jar";
            urls = new String[]{
                    "https://bmclapi2.bangbang93.com/maven/" + rel,
                    "https://maven.minecraftforge.net/" + rel,
                    "https://bmclapi.bangbang93.com/maven/" + rel,
            };
            fileName = "forge-" + art + "-installer.jar";
        } else {
            // NeoForge installer：neoforged/neoforge/<ver>/neoforge-<ver>-installer.jar
            final String rel = "net/neoforged/neoforge/"
                    + ver + "/neoforge-" + ver + "-installer.jar";
            // ★ NeoForge 官方 maven 在国内基本连不上，镜像放第一，官方放最后
            urls = new String[]{
                    "https://bmclapi2.bangbang93.com/maven/" + rel,
                    "https://bmclapi.bangbang93.com/maven/" + rel,
                    "https://maven.neoforged.net/releases/" + rel,
            };
            fileName = "neoforge-" + ver + "-installer.jar";
        }

        // ② 下到版本目录里（多源依次尝试）
        final File installer = new File(versionDir, fileName);
        if (!installer.isFile() || installer.length() <= 0) {
            String lastErr = null;
            for (String u : urls) {
                try {
                    android.util.Log.i("ModpackInstall", "下载 installer: " + u);
                    downloadOne(u, installer, row);
                    if (installer.isFile() && installer.length() > 0) {
                        break;
                    }
                } catch (Throwable t) {
                    lastErr = String.valueOf(t);
                    android.util.Log.w("ModpackInstall", "installer 源失败: " + u + " → " + t);
                    // 清掉可能写了一半的文件
                    if (installer.isFile() && installer.length() <= 0) {
                        //noinspection ResultOfMethodCallIgnored
                        installer.delete();
                    }
                }
            }
            if ((!installer.isFile() || installer.length() <= 0) && lastErr != null) {
                throw new IOException("installer 全部下载源都失败（最后错误：" + lastErr + "）");
            }
        }
        if (!installer.isFile() || installer.length() <= 0) {
            throw new IOException("installer 下载失败（所有源都返回空）");
        }

        // ③ 跑它：--installClient <gameDir>
        final String javaHome = resolveJavaHomeForInstall();
        if (javaHome == null) {
            throw new IOException("找不到可用的 JRE，无法运行 installer");
        }
        final ArrayList<String> args = new ArrayList<>();
        args.add("java");                       // JREUtils 会丢掉第 0 个
        args.add("-jar");
        args.add(installer.getAbsolutePath());
        args.add("--installClient");
        args.add(activity.launcherSetting.gameFileDirectory);

        android.util.Log.i("ModpackInstall", "运行 " + family + " installer: " + args);
        final int code = net.kdt.pojavlaunch.utils.JREUtils.launchAPIInstaller(
                activity, javaHome, args, versionDir.getAbsolutePath());

        if (code != 0) {
            throw new IOException("installer 退出码 " + code + "（非 0 = 失败）");
        }

        // ★★★ 1.6.6 关键一步：**把 installer 的产物并进整合包的版本目录**。
        //
        //   Forge / NeoForge 的 installer 不会往「你给的目录」里写版本 json ——
        //   它固定新建 <gameDir>/versions/<mc>-forge-<ver>/（NeoForge 是
        //   <mc>-neoforge-<ver>/），json/jar 全在那个新目录里。
        //   而整合包自己的版本目录叫 <整合包名>/。
        //
        //   ⇒ 如果不合并，玩家看到的还是原版：整合包目录里的 json 没被改过。
        //     （这正是「整合包装完跟原版一样」的直接原因。）
        //
        //   做法：找到 installer 刚建出来的那个目录，把它里面的 json 读出来，
        //   以「patch」的形式合进整合包的版本 json（与 Fabric 那种 profile 合并同构）。
        final File installerOut = findInstallerOutputDir(family, gameVersion, ver, versionDir);
        if (installerOut != null) {
            final File srcJson = findVersionJson(installerOut);
            if (srcJson != null) {
                final File dstJson = new File(versionDir, name + ".json");
                if (!dstJson.isFile()) {
                    throw new IOException("整合包版本 json 不存在: " + dstJson);
                }
                try {
                    final String patchText = FileStringUtils.getStringFromFile(
                            srcJson.getAbsolutePath());
                    Version patch = gson().fromJson(patchText, Version.class);
                    if (patch == null) {
                        throw new IOException("installer 产物 json 无法解析: " + srcJson);
                    }
                    // 库要先补齐（installer 的 json 里带了自己的库清单）
                    downloadLibrariesBestEffort(patch, row);

                    // ★★★ 关键设计：**保留 installer 的目录当"父版本"，整合包版本继承它**。
                    //
                    //   为什么不用 PatchMerger 合并：
                    //     installer 产出的是**完整版本 json**（自带 mainClass / libraries /
                    //     arguments / jar），当成 patch 合进去会让 patches 数组里
                    //     多出一整个版本，运行时被重复加载。
                    //
                    //   为什么也不直接覆盖整合包的 json：
                    //     那样会丢掉整合包自己的 inheritsFrom 与私有配置
                    //     （assets 目录、游戏参数等），而且 installer 的 json
                    //     里 jar 指向的是 "1.20.1-forge-47.2.20.jar"，
                    //     整合包目录里并没有这个 jar。
                    //
                    //   ⇒ 正确做法（也是 FCL 的做法）：
                    //     ① 把 installer 建的那个目录**留下来**，重命名成整合包能引用的名字；
                    //     ② 整合包的版本 json 只把 inheritsFrom 指过去。
                    //     启动器解析时会自动把父版本的 libraries / mainClass /
                    //     arguments 全继承下来，Forge 就生效了。
                    //
                    //   ★ 为什么改名而不是留着原名：原名含 MC 版本号，玩家在版本列表里
                    //     会看到两个条目（一个原版一个 forge），容易点错。
                    //     改成 "<整合包名>-forge" 一眼能看出是内部父版本。
                    final String parentId = name + "-" + family;
                    final File parentDir = new File(
                            new File(activity.launcherSetting.gameFileDirectory, "versions"),
                            parentId);
                    // 目标父目录若已存在先清掉（重装场景）
                    if (parentDir.isDirectory()) {
                        deleteRecursively(parentDir);
                    }
                    if (!installerOut.renameTo(parentDir)) {
                        // 跨设备重命名会失败 → 退回复制
                        copyDirRecursively(installerOut, parentDir);
                        deleteRecursively(installerOut);
                    }
                    // 父目录里的 json 也要改名成 <parentId>.json（版本加载按目录名找）
                    final File parentJsonOld = findVersionJson(parentDir);
                    if (parentJsonOld != null
                            && !parentJsonOld.getName().equals(parentId + ".json")) {
                        final File parentJsonNew = new File(parentDir, parentId + ".json");
                        //noinspection ResultOfMethodCallIgnored
                        parentJsonOld.renameTo(parentJsonNew);
                    }
                    // 父 json 里的 id 也要对上，否则启动器找不到
                    final File parentJson = new File(parentDir, parentId + ".json");
                    if (parentJson.isFile()) {
                        try {
                            Version pv = gson().fromJson(
                                    FileStringUtils.getStringFromFile(parentJson.getAbsolutePath()),
                                    Version.class);
                            if (pv != null) {
                                pv.setId(parentId);
                                java.io.Writer pw = java.nio.file.Files
                                        .newBufferedWriter(parentJson.toPath());
                                try {
                                    gson().toJson(pv, pw);
                                } finally {
                                    pw.close();
                                }
                            }
                        } catch (Throwable t) {
                            android.util.Log.w("ModpackInstall",
                                    "改父版本 id 失败（不致命）: " + t);
                        }
                    }

                    // ② 整合包 json：只改 inheritsFrom，其余原样保留
                    Version packVer = gson().fromJson(
                            FileStringUtils.getStringFromFile(dstJson.getAbsolutePath()),
                            Version.class);
                    if (packVer == null) {
                        throw new IOException("整合包版本 json 无法解析: " + dstJson);
                    }
                    packVer.setId(name);
                    packVer.setInheritsFrom(parentId);
                    java.io.Writer w = java.nio.file.Files.newBufferedWriter(dstJson.toPath());
                    try {
                        gson().toJson(packVer, w);
                    } finally {
                        w.close();      // ★ 必须 close，否则 json 会被截断（历史坑）
                    }
                    android.util.Log.i("ModpackInstall",
                            "已把 " + family + " " + ver + " 装为父版本 " + parentId
                                    + "，整合包版本 " + name + " 继承它");
                } finally {
                    // 只清 installer 的临时目录（重命名失败时可能还在）
                    if (installerOut.exists()) {
                        try { deleteRecursively(installerOut); } catch (Throwable ignored) {}
                    }
                }
                return;
            }
        }
        // 找不到产物目录时不能静默 —— 说明 Forge 实际没装上
        throw new IOException(family + " installer 跑完了但找不到它写的版本目录"
                + "（期望形如 versions/" + gameVersion + "-" + family + "-" + ver + "）");
    }

    /**
     * 找 installer 新建出来的版本目录。
     *
     * <p>Forge 1.13+ 的目录名是 {@code <mc>-forge-<ver>}；
     * 旧版（1.7.10 等）是 {@code <mc>-forge<ver>}（没有连字符）。
     * NeoForge 是 {@code <mc>-neoforge-<ver>}（2.x）或 {@code neoforge-<ver>}（1.x）。
     */
    private File findInstallerOutputDir(String family, String mc, String ver, File exclude) {
        final File versionsRoot = new File(activity.launcherSetting.gameFileDirectory, "versions");
        final String[] cands = {
                mc + "-" + family + "-" + ver,
                mc + "-" + family + ver,
                family + "-" + ver,
                "neoforge-" + ver,
        };
        for (String c : cands) {
            final File d = new File(versionsRoot, c);
            if (d.isDirectory() && !d.equals(exclude)) {
                return d;
            }
        }
        // 兜底：扫 versions/ 下名字里同时含 mc 与 ver 的目录
        final File[] all = versionsRoot.listFiles();
        if (all != null) {
            for (File d : all) {
                if (d == null || !d.isDirectory() || d.equals(exclude)) continue;
                final String n = d.getName();
                if (n.contains(family) && n.contains(ver) && n.contains(mc)) {
                    return d;
                }
            }
        }
        return null;
    }

    /** 在目录里找一个版本 json（优先 <目录名>.json）。 */
    private static File findVersionJson(File dir) {
        if (dir == null || !dir.isDirectory()) return null;
        final File named = new File(dir, dir.getName() + ".json");
        if (named.isFile()) return named;
        final File[] fs = dir.listFiles();
        if (fs != null) {
            for (File f : fs) {
                if (f != null && f.isFile() && f.getName().endsWith(".json")) {
                    return f;
                }
            }
        }
        return null;
    }

    /** 递归删除（合并完清掉 installer 的临时目录）。 */
    private static boolean deleteRecursively(File f) {
        if (f == null || !f.exists()) return true;
        if (f.isDirectory()) {
            final File[] kids = f.listFiles();
            if (kids != null) {
                for (File k : kids) {
                    if (k != null) deleteRecursively(k);
                }
            }
        }
        return f.delete() || !f.exists();
    }

    /**
     * 给 installer 找一个能用的 JRE。
     *
     * <p>与服务端那边同样的口径：优先 {@code JRE21 / JRE17 / JRE25}，
     * 校验 {@code lib/server/libjvm.so}（或 jre8 的 {@code lib/<arch>/server/}）存在。
     */
    private String resolveJavaHomeForInstall() {
        try {
            final File javaDir = new File(com.qcl.launcher.manifest.AppManifest.JAVA_DIR);
            if (!javaDir.isDirectory()) return null;
            final File[] subs = javaDir.listFiles();
            if (subs == null) return null;
            // 先按优先名找
            for (String want : new String[]{"JRE21", "JRE17", "JRE25", "default"}) {
                final File d = new File(javaDir, want);
                if (isUsableJreForInstall(d)) return d.getAbsolutePath();
            }
            for (File d : subs) {
                if (d != null && isUsableJreForInstall(d)) return d.getAbsolutePath();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** JRE 是否可用：必须能找到 libjvm.so（两种布局都认）。 */
    private static boolean isUsableJreForInstall(File dir) {
        if (dir == null || !dir.isDirectory()) return false;
        final File lib = new File(dir, "lib");
        if (!lib.isDirectory()) return false;
        if (new File(lib, "server/libjvm.so").isFile()) return true;
        final File[] archs = lib.listFiles();
        if (archs != null) {
            for (File a : archs) {
                if (a != null && a.isDirectory()
                        && new File(a, "server/libjvm.so").isFile()) return true;
            }
        }
        return false;
    }


    private void mergeLoaderProfile(File jsonFile, String metaUrl, String patchId, String patchVersion,
                                    DownloadTaskListBean row) throws Exception {
        String text = NetworkUtils.doGet(NetworkUtils.toURL(metaUrl));
        if (text == null || text.trim().isEmpty()) {
            throw new IOException("加载器元数据为空: " + metaUrl);
        }
        Version patch = gson().fromJson(text, Version.class);
        if (patch == null || patch.getMainClass() == null) {
            throw new IOException("加载器元数据无法解析: " + metaUrl);
        }
        // 先把 patch 声明的库补齐（best-effort）
        downloadLibrariesBestEffort(patch, row);

        patch.setId(patchId).setVersion(patchVersion).setPriority(30000);
        Version base = gson().fromJson(
                FileStringUtils.getStringFromFile(jsonFile.getAbsolutePath()), Version.class);
        if (base == null) {
            throw new IOException("版本 json 无法解析: " + jsonFile);
        }
        Version merged = PatchMerger.mergePatch(base, patch);
        // ★★★【2026-10-06 修复 · 用户实测"下载整合包装完就崩"】
        //   `Files.newBufferedWriter(...)` 必须**显式 close**！
        //   Gson.toJson(obj, Writer) 只负责往里写、**不会 flush/close 我们传进去的流**；
        //   带着未 flush 的缓冲直接丢弃 → 版本 json 被截断在缓冲区边界
        //   （实测坏文件正好 98304 字节 = 96KB），下次解析就抛
        //   JsonSyntaxException / EOFException: End of input … → "装完整合包刷新版本列表就崩"。
        java.io.Writer w = Files.newBufferedWriter(jsonFile.toPath());
        try {
            gson().toJson(merged, w);
        } finally {
            w.close();
        }
        android.util.Log.i("ModpackInstall", "已把加载器 " + patchId + " " + patchVersion + " 合进版本 json");
    }

    /**
     * 把某个版本 json 里声明的库补下到全局 libraries/（best-effort，单个失败不阻断）。
     * HMCL 整合包的 minecraft/pack.json 以及 Fabric/Quilt 的 profile patch 都靠这一步。
     */
    protected void downloadLibrariesBestEffort(Version version, DownloadTaskListBean row) {
        if (version == null || version.getLibraries() == null || version.getLibraries().isEmpty()) {
            return;
        }
        List<Library> libraries = version.getLibraries();
        int total = libraries.size();
        int done = 0;
        int source = DownloadUrlSource.getSource(activity.launcherSetting.downloadUrlSource);
        for (Library library : libraries) {
            done++;
            try {
                String relative = library.getPath();
                if (relative != null && !relative.isEmpty()) {
                    File target = new File(gameDir(), "libraries" + File.separator + relative);
                    if (!target.isFile() || target.length() == 0) {
                        String url = null;
                        try {
                            if (library.hasDownloadURL()) {
                                url = library.getDownload().getUrl();
                            }
                        } catch (Throwable ignored) {
                        }
                        if (url == null || url.isEmpty()) {
                            url = DownloadUrlSource.getSubUrl(source, DownloadUrlSource.LIBRARIES)
                                    + "/" + relative;
                        } else {
                            url = DownloadUrlSource.replaceSubUrl(url, source, DownloadUrlSource.LIBRARIES);
                        }
                        if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) {
                            // ★ 2026-10-09 用户要求：「整合包的所有文件下载也要展示给玩家看，
                            //   包括下载进度」——原来几百个库文件（含全部依赖 jar）**全挤在一行**里，
                            //   玩家根本看不出下了什么 ⇒ 现在**每个文件单独一行**（照 FCL 的逐文件任务列表）。
                            DownloadTaskListBean fileRow = addRow("下载 " + target.getName());
                            try {
                                downloadOne(url, target);
                            } finally {
                                rowDone(fileRow);
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                android.util.Log.w("ModpackInstall", "库下载失败（已跳过）", t);
            }
            if (total > 0) {
                rowProgress(row, (int) (100.0 * done / total));
            }
        }
    }

    /** 把版本 json 里的库补下（读文件版） */
    protected void downloadVersionJsonLibraries(File jsonFile, DownloadTaskListBean row) {
        try {
            Version version = gson().fromJson(
                    FileStringUtils.getStringFromFile(jsonFile.getAbsolutePath()), Version.class);
            downloadLibrariesBestEffort(version, row);
        } catch (Throwable t) {
            android.util.Log.w("ModpackInstall", "版本 json 的库解析失败（已跳过）", t);
        }
    }

    // ==================== 写整合包配置 / 关文件校验 ====================

    /** 写 versions/&lt;name&gt;/&lt;name&gt;.json.modpack（与 MultiMC 同一约定） */
    protected void writeModpackConfig(File versionDir, String type, String pkgName, String pkgVersion,
                                      List<ModpackConfiguration.FileInformation> overrides) throws IOException {
        File configFile = new File(versionDir, name + ".json.modpack");
        ModpackManifest manifest = modpack == null ? null : modpack.getManifest();
        ModpackConfiguration<ModpackManifest> configuration =
                new ModpackConfiguration<ModpackManifest>(manifest, type,
                        pkgName == null ? name : pkgName, pkgVersion, overrides);
        // ★【2026-10-06】同样必须显式 close：Gson 不会 flush 它收到的 Writer
        java.io.Writer cw = Files.newBufferedWriter(configFile.toPath());
        try {
            gson().toJson(configuration, cw);
        } finally {
            cw.close();
        }
    }

    /** 把这个版本的「不检查游戏文件」打开（只作用于这一个版本） */
    protected void disableFileCheck(File versionDir) {
        try {
            File cfg = new File(versionDir, "qcl.cfg");
            PrivateGameSetting setting =
                    GsonUtils.getPrivateGameSettingFromFile(cfg.getAbsolutePath());
            if (setting == null) {
                PrivateGameSetting t = activity.privateGameSetting;
                if (t == null) return;
                Gson g = new Gson();
                setting = g.fromJson(g.toJson(t), PrivateGameSetting.class);
                if (setting == null) return;
            }
            setting.notCheckMinecraft = true;
            FileStringUtils.writeFile(cfg.getAbsolutePath(), new Gson().toJson(setting));
            android.util.Log.i("ModpackInstall", "已自动关闭这个版本的文件校验");
        } catch (Throwable t) {
            android.util.Log.w("ModpackInstall", "自动关闭文件校验失败", t);
        }
    }

    // ==================== 远程 mod（best-effort，失败不阻断） ====================

    /** 下载单个远程文件；任何失败都只记日志，返回是否成功 */
    protected boolean downloadOne(String url, File target) {
        return downloadOne(url, target, null);
    }

    // ==================== ★★★★★ 从整合包自身嗅探 MC 版本 ====================
    //
    // 用户实测（原话）：
    //   「我下载整合包，他就要求我下一个原版游戏；而且我下一个 26.3 的整合包，
    //     他都根本检测不到。你能不能改一下判断逻辑？
    //     如果整合包完全脱离了版本名称，你这又该如何检测版本？」
    //
    // 背景：FCL 之所以不用嗅探，是因为它只吃"清单里必然带 minecraft.version"的包，
    // 而且读不到会直接抛 `CurseForge Manifest.gameVersion cannot be blank.`（拒绝安装）。
    // QCL 的策略是"尽力装"，所以清单缺版本时不能摆烂去下原版，
    // 而应该**从整合包自身把版本挖出来**。
    //
    // 这里把嗅探放在基类 ⇒ Curse / Modrinth / MultiMC / MCBBS / QCL / 通用 六种格式
    // 都能用；各子类只要把"可能含版本号的名字/路径"喂进来即可（见 candidateNameTexts）。

    /**
     * ★ 2026-10-11 新增：子类重写，返回**可能含有 MC 版本号**的字符串
     * （文件名、路径、目录名…）。基类会逐个嗅探。
     *
     * @return 可为 null / 空
     */
    protected java.util.List<String> candidateNameTexts() {
        return null;
    }

    /**
     * ★ 2026-10-11 新增：从整合包自身嗅探 MC 版本（供各格式的 resolveGameVersion 兜底调用）。
     *
     * <p>算法放在公共工具 {@link ModpackVersionSniffer}（因为 MultiMC 那条继承树用不到本基类）。
     * 取"出现次数最多"的版本号（单个 mod 可能写着兼容版本，多数派更准），
     * 同票时取版本号更大的；嗅探不到返回 null。
     */
    protected String sniffGameVersion() {
        try {
            return ModpackVersionSniffer.sniff(candidateNameTexts());
        } catch (Throwable ignored) {
            return null;
        }
    }


    /**
     * ★ 2026-10-11：带进度行的下载重载 —— 见 {@link #rowFeedback(DownloadTaskListBean)}。
     *
     * @param row 该文件的进度行（可为 null ⇒ 不显示逐字节进度）
     */
    protected boolean downloadOne(String url, File target, DownloadTaskListBean row) {
        if (url == null || url.isEmpty()) return false;
        try {
            File parent = target.getParentFile();
            if (parent != null) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
            return DownloadUtil.downloadFile(url, target.getAbsolutePath(), null, rowFeedback(row));
        } catch (Throwable t) {
            android.util.Log.w("ModpackInstall", "远程文件下载失败（已跳过）: " + url, t);
            return false;
        }
    }

    // ==================== 各格式共用的安装步骤 ====================

    /**
     * Curse / Modrinth / MCBBS（以及未知格式）共用的部分：overrides 解到**游戏目录**。
     *
     * @param overrideCandidates 候选 overrides 目录名（按 zip 内容挑实际存在的）
     */
    protected List<ModpackConfiguration.FileInformation> installOverridesToGameDir(
            List<String> overrideCandidates, DownloadTaskListBean row) throws IOException {
        try (ZipFile zip = openZip()) {
            List<String> prefixes = resolveExistingPrefixes(zip, overrideCandidates.toArray(new String[0]));
            if (prefixes.isEmpty()) {
                android.util.Log.i("ModpackInstall", "整合包里没有 overrides 目录，跳过");
                return new ArrayList<ModpackConfiguration.FileInformation>();
            }
            // ★【2026-10-06】按**版本隔离设置**决定解到哪（原来是写死的 gameDir()）
            return extractPrefixes(zip, prefixes, runDir(), row, null);
        }
    }

    /**
     * HMCL 风格整合包（zip 里有 minecraft/pack.json）的完整安装。
     *
     * 照 FCL 的 QclModpackInstallTask：minecraft/ 的内容解到**版本目录**（排除 pack.json）。
     * 但 FCL 用 LibraryAnalyzer + installLibraryAsync 逐个补库，QCL 没有那套，
     * 所以这里改成「把 pack.json 当 patch 合进基础版本 json」+ 从合并后的 json 补库
     * —— 与 GameInstallDialog 装 Forge / Fabric 走的是同一条 PatchMerger 路径。
     *
     * 这个方法既是 {@code QclModpackInstallTask} 的实现，也是
     * {@link GenericModpackInstallTask} 在「manifest 解析失败但 zip 内容像 HMCL」时的兜底。
     */
    protected void installHmclZip() throws Exception {
        File versionDir = versionDir(name);
        //noinspection ResultOfMethodCallIgnored
        versionDir.mkdirs();

        // ---- ① 读 minecraft/pack.json（它本身就是一份版本 json）----
        String packJson;
        try (ZipFile zip = openZip()) {
            packJson = readTextEntry(zip, "minecraft/pack.json");
        }
        if (packJson == null || packJson.trim().isEmpty()) {
            throw new IOException("这个整合包里没有 minecraft/pack.json，不是有效的 HMCL 整合包。");
        }
        final String gameVersion = resolveHmclGameVersion(packJson);

        // ---- ② minecraft/ 的内容解到**版本目录**（排除 pack.json）----
        DownloadTaskListBean row = addRow("解包 minecraft/ 到版本目录");
        List<ModpackConfiguration.FileInformation> overrides;
        try (ZipFile zip = openZip()) {
            String minecraftPrefix = existsDirectory(zip, "minecraft")
                    ? "minecraft/" : findDirectoryPrefix(zip, "minecraft");
            if (minecraftPrefix == null) {
                minecraftPrefix = "minecraft/";   // 找不到就当空目录解，至少不崩
            }
            overrides = extractDirectory(zip, minecraftPrefix, versionDir, row,
                    relative -> !"pack.json".equals(relative));
        }
        rowDone(row);
        reportOverall(60);

        // ---- ③ 基础游戏版本 ----
        DownloadTaskListBean baseRow = addRow("准备基础游戏版本 "
                + (gameVersion == null ? "" : gameVersion));
        ensureBaseVersionInstalled(versionDir, gameVersion);
        rowDone(baseRow);
        reportOverall(68);

        // ---- ④ 把 pack.json 当 patch 合进基础版本 json ----
        DownloadTaskListBean mergeRow = addRow("合并 minecraft/pack.json（加载器信息）");
        File jsonFile = new File(versionDir, name + ".json");
        boolean merged = mergeVersionJsonPatchText(jsonFile, packJson, "pack", 20000);
        downloadVersionJsonLibraries(jsonFile, mergeRow);
        rowDone(mergeRow);
        reportOverall(92);
        android.util.Log.i("ModpackInstall", "HMCL pack.json 合并" + (merged ? "完成" : "跳过"));

        // ---- ⑤ 写整合包配置 ----
        // ★ 2026-10-06：type 必须与 QclModpackProvider.getName() 一致 ——
        //   ModpackHelper 的注册表就是按这个字符串查 provider 的。
        //   原来这里硬编码 "HMCL"，而 Provider 的 getName 已按用户要求改成 "QCL"，
        //   两边对不上会让装完的整合包认不出来。现在直接取 Provider 的返回值，从根上避免再次不一致。
        writeModpackConfig(versionDir, QclModpackProvider.INSTANCE.getName(),
                modpack == null ? null : modpack.getName(),
                modpack == null ? null : modpack.getVersion(),
                overrides);
        reportOverall(100);
    }

    /**
     * 把一段 patch json 叠到 versions/&lt;name&gt;/&lt;name&gt;.json 上。
     * ★ 不走「直接把 patch 写进去」是因为 patch 里的 inheritsFrom 往往指向一个
     *   本地根本不存在的父版本，启动时 LaunchVersion.fromDirectory 拿不到父级会崩。
     *
     * @return 是否真的合并了（文件缺失 / 已合过 / 解析失败都返回 false）
     */
    protected boolean mergeVersionJsonPatchText(File jsonFile, String patchJson, String patchId, int priority) {
        try {
            if (!jsonFile.isFile()) {
                return false;
            }
            Version base = gson().fromJson(
                    FileStringUtils.getStringFromFile(jsonFile.getAbsolutePath()), Version.class);
            Version patch = gson().fromJson(patchJson, Version.class);
            if (base == null || patch == null) {
                return false;
            }
            if (base.hasPatch(patchId)) {
                return false;   // 重复导入时不重复叠
            }
            patch.setId(patchId).setPriority(priority);
            Version merged = PatchMerger.mergePatch(base, patch);
            // ★★★【2026-10-06 修复】同上：必须显式 close，否则版本 json 会被截断（缓冲区没 flush）
            java.io.Writer w = Files.newBufferedWriter(jsonFile.toPath());
            try {
                gson().toJson(merged, w);
            } finally {
                w.close();
            }
            return true;
        } catch (Throwable t) {
            android.util.Log.w("ModpackInstall", "patch 合并失败（已跳过，不阻断导入）", t);
            return false;
        }
    }

    /** HMCL pack.json 的游戏版本：Modpack 记录的优先，否则按内容读 inheritsFrom / jar / id */
    protected String resolveHmclGameVersion(String packJson) {
        if (modpack != null && modpack.getGameVersion() != null && !modpack.getGameVersion().isEmpty()) {
            return modpack.getGameVersion();
        }
        try {
            JsonObject obj = new JsonParser().parse(packJson).getAsJsonObject();
            for (String key : new String[]{"inheritsFrom", "jar", "id"}) {
                if (obj.has(key) && !obj.get(key).isJsonNull()) {
                    String v = obj.get(key).getAsString();
                    if (v != null && !v.isEmpty()) {
                        return v;
                    }
                }
            }
        } catch (Throwable t) {
            android.util.Log.w("ModpackInstall", "pack.json 游戏版本解析失败", t);
        }
        return null;
    }

    /**
     * 查某个 MC 版本对应的最新 Forge / NeoForge 构建号。
     *
     * <p>用途：整合包 manifest 里偶尔只写 {@code "forge"} 不带版本号
     * （CurseForge 的旧格式见过），这时得自己去上游问。
     *
     * @return 版本号；查不到返回 null
     */
    private String latestForgeVersion(String family, String mc) {
        try {
            if ("forge".equals(family)) {
                // BMCLAPI 的 forge 列表（国内快，且与官方同构）
                final String url = "https://bmclapi2.bangbang93.com/forge/minecraft/" + mc;
                final String text = NetworkUtils.doGet(NetworkUtils.toURL(url));
                if (text == null || text.trim().isEmpty()) return null;
                final com.google.gson.JsonArray arr =
                        com.google.gson.JsonParser.parseString(text).getAsJsonArray();
                String best = null;
                for (com.google.gson.JsonElement el : arr) {
                    final com.google.gson.JsonObject o = el.getAsJsonObject();
                    final String v = o.has("version") ? o.get("version").getAsString() : "";
                    if (v.isEmpty()) continue;
                    if (best == null || compareVersion(v, best) > 0) best = v;
                }
                return best;
            } else {
                // NeoForge：版本号形如 21.1.267，与 MC 1.21.1 的映射是 1.21.1 → 21.1
                // 这里直接列出全部再筛前缀，最稳。
                final String url = "https://maven.neoforged.net/releases/net/neoforged/neoforge/maven-metadata.xml";
                final String xml = NetworkUtils.doGet(NetworkUtils.toURL(url));
                if (xml == null || xml.isEmpty()) return null;
                final String[] parts = mc.split("\\.");
                if (parts.length < 2) return null;
                final String prefix = parts[1] + ".";   // 1.21.x → "21."
                String best = null;
                final java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("<version>([^<]+)</version>").matcher(xml);
                while (m.find()) {
                    final String v = m.group(1);
                    if (!v.startsWith(prefix)) continue;
                    if (best == null || compareVersion(v, best) > 0) best = v;
                }
                return best;
            }
        } catch (Throwable t) {
            android.util.Log.w("ModpackInstall", "查最新 " + family + " 版本失败: " + t);
            return null;
        }
    }

    /** 简单的点分版本比较，a>b 返回正数。 */
    private static int compareVersion(String a, String b) {
        final String[] pa = a.split("[.\\-]");
        final String[] pb = b.split("[.\\-]");
        final int n = Math.min(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            try {
                final int x = Integer.parseInt(pa[i].replaceAll("[^0-9]", ""));
                final int y = Integer.parseInt(pb[i].replaceAll("[^0-9]", ""));
                if (x != y) return x - y;
            } catch (Throwable ignored) {
                final int c = pa[i].compareTo(pb[i]);
                if (c != 0) return c;
            }
        }
        return pa.length - pb.length;
    }

    /** 递归复制目录（跨设备 rename 失败时的兜底）。 */
    private static void copyDirRecursively(File src, File dst) throws java.io.IOException {
        if (src == null || !src.exists()) return;
        if (src.isDirectory()) {
            if (!dst.exists() && !dst.mkdirs()) {
                throw new java.io.IOException("建不了目录 " + dst);
            }
            final File[] kids = src.listFiles();
            if (kids != null) {
                for (File k : kids) {
                    if (k != null) copyDirRecursively(k, new File(dst, k.getName()));
                }
            }
        } else {
            copyFile(src, dst);
        }
    }

    /** 复制单个文件。 */
    private static void copyFile(File src, File dst) throws java.io.IOException {
        java.io.InputStream in = null;
        java.io.OutputStream out = null;
        try {
            in = new java.io.FileInputStream(src);
            out = new java.io.FileOutputStream(dst);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.flush();
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
            if (out != null) try { out.close(); } catch (Throwable ignored) {}
        }
    }
}
