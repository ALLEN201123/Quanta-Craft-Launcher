package com.qcl.launcher.launcher.tunnel;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * ★★★★★ 1.6.6：【frpc 引擎的下载与安装】。
 *
 * <h2>为什么不把 frpc 打进 APK</h2>
 * frpc 是 Go 编译的自包含库，aarch64 单架构就 ~18 MB，四架构加起来 50+ MB。
 * QCL 的 APK 已经 200 MB，再塞进去不划算；而且 frpc 会跟版本更新，
 * 打进 APK 就得跟着 APK 发版。所以走运行时下载。
 *
 * <h2>为什么是 {@code libfrpc.so} 而不是 {@code frpc} 可执行文件</h2>
 * 这是本功能最关键的约束，也是我在 QCL 里实测踩过的坑：
 * <pre>
 *   Android targetSdk >= 29，SELinux 对 app 私有数据目录（app_data_file）
 *   拒绝 execute_no_trans → execve() 数据目录里的 ELF 直接 EACCES。
 *   实测现象：chmod 755 成功（canExecute() 返回 true），
 *   shell 执行仍报 "Permission denied"，退出码 126。
 *
 *   但 dlopen() 同一个 .so 是允许的。
 * </pre>
 * 所以 EnginePackage 里装的是 <b>Go 以 c-shared 方式编译的 libfrpc.so</b>
 * （导出 {@code RunFrpc(char* configPath)}），由 APK 里那个极小的
 * {@code libfrpcloader.so} 去 dlopen 它 —— 见 {@code jni_new/frpcloader.c}。
 *
 * <h2>包格式（.ecpkg）</h2>
 * 本质是个 zip：
 * <pre>
 *   edgecube-package.json
 *   lib/libfrpc.so          ← 我们要的
 * </pre>
 * 元数据里带 sha256，下载后必须校验 —— 这是从公网拿可执行代码，
 * 不校验等于把手机交给别人。
 */
public final class FrpcEngineInstaller {

    private static final String TAG = "QCL-FrpcEngine";

    /** 包目录清单（拿到最新版本号）。 */
    public static final String CATALOG_URL =
            "https://edgecubemc.com/app/ecpkg/list.json";

    /** 兜底：目录接口挂了时直接用这个元数据地址。 */
    public static final String FALLBACK_METADATA_URL =
            "https://edgecubemc.com/app/ecpkg/metadata/frp/frpc0.70.1.json";

    /** ecpkg 里引擎的相对路径。 */
    private static final String ECPKG_LIB_ENTRY = "lib/libfrpc.so";

    /** 装好后的文件名（loader 通过环境变量指过来）。 */
    public static final String INSTALLED_NAME = "libfrpc.so";

    /** 下载镜像前缀（GitHub 直链在国内常静默超时，先套代理）。 */
    private static final String[] GITHUB_PROXIES = {
            "https://ghfast.top/",
            "https://gh-proxy.com/",
            "https://cdn.gh-proxy.com/",
            "https://ghproxy.net/",
    };

    /** 进度回调。 */
    public interface Progress {
        /**
         * @param stage 阶段文字（给玩家看）
         * @param done  已下载字节（-1 表示不确定）
         * @param total 总字节（-1 表示不确定）
         */
        void onProgress(String stage, long done, long total);
    }

    private final Context context;

    public FrpcEngineInstaller(Context context) {
        this.context = context.getApplicationContext();
    }

    /** 引擎目录：{@code <filesDir>/frpc/}。 */
    public File engineDir() {
        final File d = new File(this.context.getFilesDir(), "frpc");
        if (!d.isDirectory() && !d.mkdirs()) {
            Log.w(TAG, "建不了引擎目录: " + d);
        }
        return d;
    }

    /** 已安装的引擎文件。 */
    public File engineFile() {
        return new File(engineDir(), INSTALLED_NAME);
    }

    /** 引擎是否已就绪。 */
    public boolean isInstalled() {
        final File f = engineFile();
        return f.isFile() && f.length() > 1024 * 1024;   // 至少 1 MB，防止半截文件
    }

    /**
     * 确保引擎可用：已装就跳过，没装就下载安装。
     *
     * <p>★ 必须后台线程调用。
     *
     * @return null 表示成功；否则是给人看的失败原因
     */
    public String ensure(Progress progress) {
        if (isInstalled()) {
            Log.i(TAG, "引擎已就绪: " + engineFile());
            return null;
        }
        try {
            return downloadAndInstall(progress);
        } catch (Throwable t) {
            Log.e(TAG, "安装引擎失败", t);
            return "安装 frpc 引擎失败：" + t;
        }
    }

    /** 真正下载 + 校验 + 解包。 */
    private String downloadAndInstall(Progress progress) throws Exception {
        report(progress, "读取引擎版本信息…", -1, -1);

        // ① 拿元数据
        JSONObject meta = null;
        String metaErr = null;
        try {
            final String catalogText = httpGetText(CATALOG_URL);
            final String metaUrl = pickFrpcMetadataUrl(catalogText);
            if (metaUrl != null) {
                meta = new JSONObject(httpGetText(metaUrl));
            }
        } catch (Throwable t) {
            metaErr = String.valueOf(t);
        }
        if (meta == null) {
            // 兜底：目录挂了就直接读固定的元数据
            try {
                meta = new JSONObject(httpGetText(FALLBACK_METADATA_URL));
            } catch (Throwable t) {
                return "拿不到 frpc 引擎信息（目录=" + metaErr + "，兜底=" + t + "）";
            }
        }

        // ② 选当前架构的包
        final String arch = deviceArchKey();
        final JSONObject pkg = pickPackage(meta, arch);
        if (pkg == null) {
            return "引擎信息里没有适配 " + arch + " 的包";
        }
        final long size = pkg.optLong("size", -1);
        final String wantSha = pkg.optString("sha256", "").toLowerCase(Locale.ROOT);
        final List<String> urls = collectUrls(pkg);
        if (urls.isEmpty()) {
            return "引擎信息里没有可用下载地址";
        }

        // ③ 多源依次下载
        final File dir = engineDir();
        final File tmp = new File(dir, INSTALLED_NAME + ".download");
        final File out = engineFile();
        String lastErr = null;
        for (String url : urls) {
            if (Thread.currentThread().isInterrupted()) {
                return "已取消";
            }
            try {
                report(progress, "下载引擎 " + hostOf(url) + "…", 0, size);
                downloadTo(url, tmp, size, progress);

                if (!wantSha.isEmpty()) {
                    report(progress, "校验引擎完整性…", -1, -1);
                    final String got = sha256Of(tmp);
                    if (!got.equalsIgnoreCase(wantSha)) {
                        lastErr = hostOf(url) + "：哈希不匹配";
                        //noinspection ResultOfMethodCallIgnored
                        tmp.delete();
                        continue;
                    }
                }

                report(progress, "解包引擎…", -1, -1);
                final File extracted = extractEngine(tmp, dir);
                if (extracted == null) {
                    lastErr = hostOf(url) + "：包内找不到 " + ECPKG_LIB_ENTRY;
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                    continue;
                }
                // 原子落盘
                if (out.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    out.delete();
                }
                if (!extracted.renameTo(out)) {
                    copyFile(extracted, out);
                    //noinspection ResultOfMethodCallIgnored
                    extracted.delete();
                }
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();

                if (!isInstalled()) {
                    lastErr = hostOf(url) + "：落盘后文件异常（可能被截断）";
                    //noinspection ResultOfMethodCallIgnored
                    out.delete();
                    continue;
                }
                report(progress, "引擎就绪", -1, -1);
                Log.i(TAG, "frpc 引擎安装完成: " + out + " (" + out.length() + " 字节)");
                return null;
            } catch (Throwable t) {
                lastErr = hostOf(url) + "：" + t;
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        }
        return "引擎下载失败（最后错误：" + lastErr + "）";
    }

    /** 从 list.json 里挑出 frpc 的元数据地址。 */
    private static String pickFrpcMetadataUrl(String catalogText) {
        try {
            final JSONArray arr = new JSONArray(catalogText);
            for (int i = 0; i < arr.length(); i++) {
                final JSONObject grp = arr.getJSONObject(i);
                if (!"frpc".equals(grp.optString("type"))) {
                    continue;
                }
                final JSONArray pkgs = grp.optJSONArray("packages");
                if (pkgs == null || pkgs.length() == 0) {
                    continue;
                }
                // 取最后一个（列表通常从旧到新）
                return pkgs.getString(pkgs.length() - 1);
            }
        } catch (Throwable t) {
            Log.w(TAG, "解析目录失败: " + t);
        }
        return null;
    }

    /** 本机架构对应的包 key。 */
    private static String deviceArchKey() {
        final String abi = android.os.Build.SUPPORTED_ABIS != null
                && android.os.Build.SUPPORTED_ABIS.length > 0
                ? android.os.Build.SUPPORTED_ABIS[0] : "";
        switch (abi) {
            case "arm64-v8a":
                return "aarch64";
            case "armeabi-v7a":
            case "armeabi":
                return "arm";
            case "x86_64":
                return "x86_64";
            case "x86":
                return "x86";
            default:
                return "aarch64";
        }
    }

    /** 从元数据里挑当前架构的包，没有就退到 multi。 */
    private static JSONObject pickPackage(JSONObject meta, String arch) throws Exception {
        final JSONObject packages = meta.optJSONObject("packages");
        if (packages == null) {
            return null;
        }
        if (packages.has(arch)) {
            return packages.getJSONObject(arch);
        }
        if (packages.has("multi")) {
            return packages.getJSONObject("multi");
        }
        // 实在没有，随便取第一个
        final java.util.Iterator<String> it = packages.keys();
        if (it.hasNext()) {
            return packages.getJSONObject(it.next());
        }
        return null;
    }

    /**
     * 收集某个包的所有下载地址。
     *
     * <p>★ 排序策略（实测）：
     * <ol>
     *   <li>GitCode / Gitee 排前面（国内可直连，快）；</li>
     *   <li>GitHub 直链排后面，并且每个 GitHub 链接都展开成
     *       「代理前缀 + 原地址」的多个候选 —— 直连在国内经常静默超时。</li>
     * </ol>
     */
    private static List<String> collectUrls(JSONObject pkg) {
        final List<String> out = new ArrayList<>();
        final JSONArray arr = pkg.optJSONArray("urls");
        if (arr == null) {
            return out;
        }
        final List<String> githubs = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            final JSONObject o = arr.optJSONObject(i);
            if (o == null) {
                continue;
            }
            final String url = o.optString("url", "");
            if (url.isEmpty()) {
                continue;
            }
            if (url.contains("github.com") || url.contains("githubusercontent.com")) {
                githubs.add(url);
            } else {
                out.add(url);      // GitCode / Gitee 优先
            }
        }
        for (String gh : githubs) {
            for (String proxy : GITHUB_PROXIES) {
                out.add(proxy + gh);
            }
            out.add(gh);           // 最后才试直连
        }
        return out;
    }

    /** 从 .ecpkg（zip）里抽出 libfrpc.so。 */
    private File extractEngine(File ecpkg, File dir) throws Exception {
        ZipInputStream zin = null;
        try {
            zin = new ZipInputStream(new java.io.FileInputStream(ecpkg));
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                final String name = e.getName().replace('\\', '/');
                if (!name.equals(ECPKG_LIB_ENTRY) && !name.endsWith("/libfrpc.so")) {
                    continue;
                }
                final File out = new File(dir, INSTALLED_NAME + ".tmp");
                final OutputStream os = new FileOutputStream(out);
                try {
                    final byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = zin.read(buf)) > 0) {
                        os.write(buf, 0, n);
                    }
                    os.flush();
                } finally {
                    os.close();
                }
                return out;
            }
        } finally {
            if (zin != null) {
                try { zin.close(); } catch (Throwable ignored) {}
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- HTTP

    private static String httpGetText(String url) throws Exception {
        final HttpURLConnection c = open(url);
        try {
            final int code = c.getResponseCode();
            if (code != 200) {
                throw new java.io.IOException("HTTP " + code);
            }
            final InputStream in = c.getInputStream();
            final java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            final byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            in.close();
            return new String(bos.toByteArray(), "UTF-8");
        } finally {
            c.disconnect();
        }
    }

    private void downloadTo(String url, File dst, long expectSize, Progress progress)
            throws Exception {
        final HttpURLConnection c = open(url);
        try {
            final int code = c.getResponseCode();
            if (code != 200) {
                throw new java.io.IOException("HTTP " + code);
            }
            final long total = c.getContentLength() > 0 ? c.getContentLength() : expectSize;
            final InputStream in = c.getInputStream();
            final OutputStream os = new FileOutputStream(dst);
            long done = 0;
            long lastReport = 0;
            try {
                final byte[] buf = new byte[128 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    os.write(buf, 0, n);
                    done += n;
                    final long now = System.currentTimeMillis();
                    if (now - lastReport > 400) {
                        lastReport = now;
                        report(progress, "下载引擎…", done, total);
                    }
                }
                os.flush();
            } finally {
                try { os.close(); } catch (Throwable ignored) {}
                try { in.close(); } catch (Throwable ignored) {}
            }
            if (total > 0 && done < total) {
                throw new java.io.IOException("下载不完整（" + done + "/" + total + "）");
            }
        } finally {
            c.disconnect();
        }
    }

    private static HttpURLConnection open(String url) throws Exception {
        final HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "QCL-Launcher");
        return c;
    }

    // ---------------------------------------------------------------- 工具

    private static void report(Progress p, String stage, long done, long total) {
        if (p != null) {
            try { p.onProgress(stage, done, total); } catch (Throwable ignored) {}
        }
    }

    private static String hostOf(String url) {
        try {
            return new URL(url).getHost();
        } catch (Throwable t) {
            return url.length() > 40 ? url.substring(0, 40) : url;
        }
    }

    static String sha256Of(File f) throws Exception {
        final MessageDigest md = MessageDigest.getInstance("SHA-256");
        final InputStream in = new java.io.FileInputStream(f);
        try {
            final byte[] buf = new byte[128 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
        } finally {
            try { in.close(); } catch (Throwable ignored) {}
        }
        final StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) {
            sb.append(String.format(Locale.ROOT, "%02x", b));
        }
        return sb.toString();
    }

    private static void copyFile(File src, File dst) throws Exception {
        final InputStream in = new java.io.FileInputStream(src);
        final OutputStream os = new FileOutputStream(dst);
        try {
            final byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                os.write(buf, 0, n);
            }
            os.flush();
        } finally {
            try { in.close(); } catch (Throwable ignored) {}
            try { os.close(); } catch (Throwable ignored) {}
        }
    }
}
