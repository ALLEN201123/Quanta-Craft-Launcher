package com.qcl.launcher.launcher.server;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * **多源下载**：同一个文件/接口按顺序试多个来源，任一源失败自动换下一个。
 *
 * <p>为什么必须有这一层（而不是 continue 里写循环）：服务端核心的下载地址分散在
 * 十来个不同站点上（Mojang / PaperMC / Purpur / FabricMC / QuiltMC / Forge maven /
 * BMCLAPI 镜像 …），国内直连其中任何一个都可能超时；更麻烦的是**「HTTP 200 但不是文件」**
 * —— 镜像挂了常返回一个 HTML 错误页、或者限速断了给半截文件，这两种情况
 * {@code getResponseCode() == 200} 完全看不出来，直接写进目标路径就是一个
 * 「能点开但一启动就报 ClassFormatError / 不是有效 jar」的坏服务端。
 *
 * <p>所以本类的三条硬规则：
 * <ol>
 *   <li>**先写临时文件，校验通过才 rename 到目标路径** —— 半截文件永远不出现在目标路径上；</li>
 *   <li>**每个源都可挂校验钩子**（哈希 / 最小体积 / 拒绝 HTML），校验失败等同于该源失败，
 *       自动换下一个源，而不是把坏文件当成功；</li>
 *   <li>**全失败时抛出带明细的异常** —— 哪个源、什么原因，界面能原样展示，
 *       用户才知道是「网络问题」还是「这个镜像没这个版本」。</li>
 * </ol>
 *
 * <p>★ 线程模型：全部是同步阻塞方法，**调用方自己放到子线程**（QCL 里是 AsyncTask /
 * Thread），本类不碰 UI，也不持有 Context —— 服务端模块要能在没有 Activity 的场景
 * （比如后台重启服务端）复用。
 */
public final class MultiSourceDownload {

    /** 默认连接超时：15 秒，与 QCL 现有 NetworkUtils 保持一致 */
    private static final int CONNECT_TIMEOUT_MS = 15000;
    /** 默认读超时：30 秒。核心 jar 几十 MB，慢网下单块等待要比握手宽松 */
    private static final int READ_TIMEOUT_MS = 30000;
    /** 单块缓冲 64 KB：现有 DownloadTask 用 65535，这里取整更省一次边界判断 */
    private static final int BUFFER_SIZE = 65536;
    /** 进度回调节流：每 200 ms 最多一次，避免几十 MB 文件把主线程消息队列刷爆 */
    private static final long PROGRESS_INTERVAL_MS = 200L;
    /** 同一个源的重试次数（只对网络异常重试；校验失败直接换源） */
    private static final int ATTEMPTS_PER_SOURCE = 2;

    private MultiSourceDownload() {
    }

    /** 下载进度回调。**在子线程调用**，实现方自己切回 UI 线程。 */
    public interface ProgressListener {
        /**
         * @param source     当前正在用的源
         * @param downloaded 已下载字节
         * @param total      总字节；服务端没给 Content-Length 时为 -1
         */
        void onProgress(DownloadSource source, long downloaded, long total);

        /** 换源时告知界面（用来显示「官方超时，正在试镜像…」） */
        void onSourceSwitch(DownloadSource failed, DownloadSource next, String reason);
    }

    /** 内容校验钩子。抛出异常即视为该源失败。 */
    public interface ContentValidator {
        void validate(File file) throws IOException;
    }

    /** 一次失败记录：哪个源、什么原因。界面直接拼成多行展示。 */
    public static final class SourceFailure {
        private final DownloadSource source;
        private final String reason;

        SourceFailure(DownloadSource source, String reason) {
            this.source = source;
            this.reason = reason;
        }

        public DownloadSource getSource() {
            return source;
        }

        public String getReason() {
            return reason;
        }

        @Override
        public String toString() {
            return source.getLabel() + "：" + reason;
        }
    }

    /** 所有源都失败。异常消息已包含逐个源的失败原因，可直接展示给用户。 */
    public static class DownloadException extends IOException {
        private static final long serialVersionUID = 1L;
        private final List<SourceFailure> failures;

        DownloadException(String action, List<SourceFailure> failures) {
            super(buildMessage(action, failures));
            this.failures = new ArrayList<>(failures);
        }

        public List<SourceFailure> getFailures() {
            return new ArrayList<>(failures);
        }

        private static String buildMessage(String action, List<SourceFailure> failures) {
            StringBuilder sb = new StringBuilder(action).append(" 失败，已尝试 ")
                    .append(failures.size()).append(" 个来源：");
            for (SourceFailure f : failures) {
                sb.append("\n  · ").append(f.getSource().getLabel()).append("：").append(f.getReason());
            }
            return sb.toString();
        }
    }

    /** 被取消（不是失败，调用方应静默处理，不要弹错误框） */
    public static class CancelledException extends IOException {
        private static final long serialVersionUID = 1L;

        CancelledException() {
            super("下载已取消");
        }
    }

    // ======================================================================
    // 公开 API
    // ======================================================================

    /**
     * 按顺序下载到 {@code target}。
     *
     * @param sources   有序来源列表（第一个是首选）
     * @param target    目标文件；父目录不存在会自动创建
     * @param validator 校验钩子，可为 null（不校验）
     * @param listener  进度回调，可为 null
     * @param cancelled 取消标志，可为 null
     * @return 目标文件（已 rename 完成）
     * @throws DownloadException  所有源都失败
     * @throws CancelledException 被取消
     */
    public static File download(List<DownloadSource> sources, File target, ContentValidator validator,
                                ProgressListener listener, AtomicBoolean cancelled)
            throws IOException {
        requireNonEmpty(sources);
        if (target == null) {
            throw new IllegalArgumentException("target 不能为空");
        }
        File dir = target.getAbsoluteFile().getParentFile();
        if (dir != null && !dir.exists() && !dir.mkdirs() && !dir.exists()) {
            throw new IOException("无法创建目录：" + dir);
        }
        // 临时文件放同一目录：同一文件系统才能用 rename 原子替换（跨分区 rename 会退化成复制）
        File temp = new File(dir, target.getName() + ".part");

        List<SourceFailure> failures = new ArrayList<>();
        for (int i = 0; i < sources.size(); i++) {
            DownloadSource source = sources.get(i);
            checkCancelled(cancelled);
            String lastError = null;
            for (int attempt = 0; attempt < ATTEMPTS_PER_SOURCE; attempt++) {
                checkCancelled(cancelled);
                if (attempt > 0) {
                    sleepBackoff(attempt);
                }
                try {
                    downloadOnce(source, temp, listener, cancelled);
                    // 校验放在 rename 之前：坏文件绝不落到 target
                    if (validator != null) {
                        checkCancelled(cancelled);
                        validator.validate(temp);
                    }
                    moveIntoPlace(temp, target);
                    return target;
                } catch (CancelledException e) {
                    deleteQuietly(temp);
                    throw e;
                } catch (IOException e) {
                    lastError = describe(e);
                    deleteQuietly(temp);
                    // 校验类失败（内容不对）重试同一个源没意义 —— 直接换下一个源
                    if (isContentProblem(e)) {
                        break;
                    }
                }
            }
            failures.add(new SourceFailure(source, lastError == null ? "未知错误" : lastError));
            DownloadSource next = i + 1 < sources.size() ? sources.get(i + 1) : null;
            if (listener != null && next != null) {
                listener.onSourceSwitch(source, next, lastError == null ? "失败" : lastError);
            }
        }
        throw new DownloadException("下载 " + target.getName(), failures);
    }

    /**
     * 拉取文本（JSON / maven-metadata.xml 等）。同样按源回退，且**拒绝 HTML 错误页** ——
     * 直接 {@code fromJson} 一个 HTML 会抛一堆看不懂的解析异常，不如在这里就说清楚。
     */
    public static String fetchText(List<DownloadSource> sources, AtomicBoolean cancelled) throws IOException {
        requireNonEmpty(sources);
        List<SourceFailure> failures = new ArrayList<>();
        for (int i = 0; i < sources.size(); i++) {
            DownloadSource source = sources.get(i);
            checkCancelled(cancelled);
            String lastError = null;
            for (int attempt = 0; attempt < ATTEMPTS_PER_SOURCE; attempt++) {
                checkCancelled(cancelled);
                if (attempt > 0) {
                    sleepBackoff(attempt);
                }
                try {
                    String text = httpGetText(source, cancelled);
                    if (text.trim().isEmpty()) {
                        throw new IOException("返回内容为空");
                    }
                    if (looksLikeHtml(text)) {
                        throw new IOException("返回的是 HTML 错误页，不是接口数据");
                    }
                    return text;
                } catch (CancelledException e) {
                    throw e;
                } catch (IOException e) {
                    lastError = describe(e);
                    if (isContentProblem(e)) {
                        break;
                    }
                }
            }
            failures.add(new SourceFailure(source, lastError == null ? "未知错误" : lastError));
        }
        throw new DownloadException("获取接口数据", failures);
    }

    /** 便捷重载：单源文本 */
    public static String fetchText(String url) throws IOException {
        List<DownloadSource> one = new ArrayList<>();
        one.add(new DownloadSource(url, url));
        return fetchText(one, null);
    }

    /**
     * HTTP HEAD 探活：只判断这个地址是不是 200 且看起来是个文件。
     * 用于「拿最新 build 号」这类先探测再下载的场景，省一次几十 MB 的流量。
     */
    public static boolean probe(List<DownloadSource> sources, AtomicBoolean cancelled) {
        try {
            requireNonEmpty(sources);
        } catch (IllegalArgumentException e) {
            return false;
        }
        for (DownloadSource source : sources) {
            if (cancelled != null && cancelled.get()) {
                return false;
            }
            HttpURLConnection conn = null;
            try {
                conn = open(source.getUrl());
                conn.setRequestMethod("HEAD");
                int code = conn.getResponseCode();
                // 405 = 服务端不支持 HEAD，但地址是存在的
                if (code == 200 || code == 405) {
                    return true;
                }
            } catch (IOException ignored) {
                // 换下一个源
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        }
        return false;
    }

    // ======================================================================
    // 常用校验器
    // ======================================================================

    /** 拒绝 HTML（镜像返回错误页最常见的样子） */
    public static ContentValidator notHtml() {
        return file -> {
            byte[] head = readHead(file, 1024);
            if (looksLikeHtml(new String(head, "UTF-8"))) {
                throw new IOException("下载到的是 HTML 错误页，不是文件");
            }
        };
    }

    /** 最小体积：断流产生的小文件一眼能识别 */
    public static ContentValidator minSize(long bytes) {
        return file -> {
            if (file.length() < bytes) {
                throw new IOException("文件只有 " + file.length() + " 字节，小于预期下限 " + bytes);
            }
        };
    }

    /** SHA-256（十六进制，不分大小写）。PaperMC / Purpur / Fabric 的接口都给的是这个。 */
    public static ContentValidator sha256(String expectedHex) {
        return hashValidator("SHA-256", expectedHex);
    }

    /** SHA-1（十六进制） */
    public static ContentValidator sha1(String expectedHex) {
        return hashValidator("SHA-1", expectedHex);
    }

    /** 组合多个校验器，全部通过才算通过 */
    public static ContentValidator all(ContentValidator... validators) {
        return file -> {
            for (ContentValidator v : validators) {
                if (v != null) {
                    v.validate(file);
                }
            }
        };
    }

    private static ContentValidator hashValidator(String algorithm, String expectedHex) {
        final String expected = expectedHex == null ? "" : expectedHex.trim().toLowerCase(Locale.ROOT);
        return file -> {
            if (expected.isEmpty()) {
                // 接口没给哈希就不校验 —— 不要因为缺哈希把文件判死
                return;
            }
            String actual = digest(algorithm, file).toLowerCase(Locale.ROOT);
            if (!expected.equals(actual)) {
                throw new IOException(algorithm + " 不匹配（期望 " + expected + "，实际 " + actual + "）");
            }
        };
    }

    /**
     * zip/jar 魔数校验：核心 jar 都是 zip，前两字节必须是 PK。
     * 这条能挡住「服务器返回 200 但内容是个 HTML 或空文件」的绝大多数情况。
     */
    public static ContentValidator zipMagic() {
        return file -> {
            byte[] head = readHead(file, 4);
            if (head.length < 4 || head[0] != 'P' || head[1] != 'K') {
                throw new IOException("不是有效的 jar/zip 文件（缺少 PK 头）");
            }
        };
    }

    // ======================================================================
    // 内部实现
    // ======================================================================

    private static void downloadOnce(DownloadSource source, File temp, ProgressListener listener,
                                     AtomicBoolean cancelled) throws IOException {
        HttpURLConnection conn = null;
        InputStream in = null;
        FileOutputStream out = null;
        try {
            conn = open(source.getUrl());
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + code);
            }
            long total = parseContentLength(conn);
            in = conn.getInputStream();
            out = new FileOutputStream(temp);
            byte[] buf = new byte[BUFFER_SIZE];
            long downloaded = 0L;
            long lastNotify = 0L;
            int n;
            while ((n = in.read(buf)) != -1) {
                checkCancelled(cancelled);
                out.write(buf, 0, n);
                downloaded += n;
                long now = System.currentTimeMillis();
                if (listener != null && now - lastNotify >= PROGRESS_INTERVAL_MS) {
                    listener.onProgress(source, downloaded, total);
                    lastNotify = now;
                }
            }
            out.flush();
            // 服务端给了长度就必须对上：少了说明断流，这是「半截文件」的主要来源
            if (total > 0 && downloaded != total) {
                throw new IOException("传输不完整（" + downloaded + " / " + total + " 字节）");
            }
            if (listener != null) {
                listener.onProgress(source, downloaded, total > 0 ? total : downloaded);
            }
        } finally {
            closeQuietly(out);
            closeQuietly(in);
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String httpGetText(DownloadSource source, AtomicBoolean cancelled) throws IOException {
        HttpURLConnection conn = null;
        InputStream in = null;
        try {
            conn = open(source.getUrl());
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + code);
            }
            in = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream(8192);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                checkCancelled(cancelled);
                bos.write(buf, 0, n);
                // 接口数据最大也就几 MB（Fabric 的 loader 列表同源），50 MB 一定是出问题了
                if (bos.size() > 50 * 1024 * 1024) {
                    throw new IOException("接口返回内容异常过大");
                }
            }
            return new String(bos.toByteArray(), "UTF-8");
        } finally {
            closeQuietly(in);
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static HttpURLConnection open(String url) throws IOException {
        URL u = new URL(url);
        HttpURLConnection conn = (HttpURLConnection) u.openConnection();
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setInstanceFollowRedirects(true);
        conn.setUseCaches(false);
        conn.setRequestProperty("User-Agent", "QuantaCraftLauncher/1.6.6 (Android) ServerCore");
        // identity：关掉 gzip，否则 Content-Length 对不上、我们的「半截检测」会误判
        conn.setRequestProperty("Accept-Encoding", "identity");
        return conn;
    }

    private static long parseContentLength(HttpURLConnection conn) {
        String raw = conn.getHeaderField("Content-Length");
        if (raw == null) {
            return -1L;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    /**
     * 临时文件 → 目标文件。先删目标再 rename：renameTo 在目标已存在时的行为依赖文件系统，
     * Android 上多数实现会直接失败（而不是覆盖）。
     */
    private static void moveIntoPlace(File temp, File target) throws IOException {
        if (target.exists() && !target.delete() && target.exists()) {
            throw new IOException("无法替换已有文件：" + target);
        }
        if (!temp.renameTo(target)) {
            throw new IOException("无法将临时文件重命名为 " + target);
        }
    }

    private static boolean isContentProblem(IOException e) {
        String msg = e.getMessage() == null ? "" : e.getMessage();
        // 内容层面的问题（校验失败、HTML、截断）重试同源无意义，直接换源
        return msg.contains("不匹配") || msg.contains("HTML") || msg.contains("不是有效")
                || msg.contains("小于预期下限") || msg.contains("传输不完整") || msg.contains("内容为空");
    }

    /**
     * 把异常翻成**用户能看懂**的一句话。
     *
     * <p>为什么不直接 {@code e.getMessage()}：{@code UnknownHostException} 的 message 只有域名
     * （界面上会出现「源B：example.invalid」这种完全看不懂的文案），
     * {@code SocketTimeoutException} 的 message 干脆是 "connect timed out" 英文。
     * 这几个恰恰是移动网络下最常遇到的，所以单独翻译。
     */
    private static String describe(IOException e) {
        if (e instanceof java.net.UnknownHostException) {
            return "域名解析失败（" + e.getMessage() + "）";
        }
        if (e instanceof java.net.SocketTimeoutException) {
            return "连接超时";
        }
        if (e instanceof javax.net.ssl.SSLException) {
            return "TLS 握手失败";
        }
        if (e instanceof java.net.ConnectException) {
            return "连接被拒绝或网络不可达";
        }
        String msg = e.getMessage();
        if (msg == null || msg.trim().isEmpty()) {
            return e.getClass().getSimpleName();
        }
        return msg;
    }

    private static String digest(String algorithm, File file) throws IOException {
        MessageDigest md;
        try {
            md = MessageDigest.getInstance(algorithm);
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("缺少摘要算法 " + algorithm, e);
        }
        InputStream in = null;
        try {
            in = new java.io.FileInputStream(file);
            byte[] buf = new byte[BUFFER_SIZE];
            int n;
            while ((n = in.read(buf)) != -1) {
                md.update(buf, 0, n);
            }
        } finally {
            closeQuietly(in);
        }
        byte[] out = md.digest();
        StringBuilder sb = new StringBuilder(out.length * 2);
        for (byte b : out) {
            String hex = Integer.toHexString(b & 0xFF);
            if (hex.length() == 1) {
                sb.append('0');
            }
            sb.append(hex);
        }
        return sb.toString();
    }

    private static byte[] readHead(File file, int max) throws IOException {
        InputStream in = null;
        try {
            in = new java.io.FileInputStream(file);
            byte[] buf = new byte[max];
            int offset = 0;
            int n;
            while (offset < max && (n = in.read(buf, offset, max - offset)) > 0) {
                offset += n;
            }
            if (offset == max) {
                return buf;
            }
            byte[] out = new byte[offset];
            System.arraycopy(buf, 0, out, 0, offset);
            return out;
        } finally {
            closeQuietly(in);
        }
    }

    /**
     * 判断「这是一张网页」而不是接口数据。
     *
     * <p>★ 不能用「以 {@code <!doctype} 开头」当唯一判据：实测 {@code meta.fabricmc.net}
     * 的根路径返回 200 + text/html，但文档开头是 {@code <meta name='viewport' ...>}，
     * 既没有 doctype 也没有 {@code <html>}。所以这里改成「整段头部里出现任意常见
     * HTML/XML 标签就判为网页」—— JSON 永远不会以 {@code <} + 标签名开头。
     */
    private static boolean looksLikeHtml(String text) {
        String head = text.length() > 1024 ? text.substring(0, 1024) : text;
        String lower = head.toLowerCase(Locale.ROOT);
        int lt = lower.indexOf('<');
        if (lt < 0) {
            return false;
        }
        // 只允许 '<' 前是空白（XML 声明/注释/标签都可能出现在最前）
        String before = lower.substring(0, lt).trim();
        if (!before.isEmpty()) {
            return false;
        }
        String[] tags = {"!doctype", "html", "head", "meta", "body", "?xml", "!--", "title", "style", "script"};
        for (String tag : tags) {
            if (lower.startsWith("<" + tag, lt)) {
                return true;
            }
        }
        return false;
    }

    /** URL 查询参数编码，避免 MC 版本号里的特殊字符拼坏地址 */
    public static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            // UTF-8 一定存在
            throw new IllegalStateException(e);
        }
    }

    private static void requireNonEmpty(List<DownloadSource> sources) {
        if (sources == null || sources.isEmpty()) {
            throw new IllegalArgumentException("来源列表不能为空");
        }
    }

    private static void checkCancelled(AtomicBoolean cancelled) throws CancelledException {
        if (cancelled != null && cancelled.get()) {
            throw new CancelledException();
        }
    }

    private static void sleepBackoff(int attempt) {
        try {
            Thread.sleep(800L * attempt);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void deleteQuietly(File f) {
        if (f != null && f.exists()) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (IOException ignored) {
            }
        }
    }
}
