package com.qcl.launcher.launcher.server;

import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ★★★★★ 1.6.6（开服功能）**{@code server.properties} 读写**。
 *
 * <h2>为什么不用 {@code java.util.Properties}</h2>
 * <p>服务端的配置文件本来就是 {@code java.util.Properties} 格式（MC 用
 * {@code Properties.store()} 生成）。但直接用它有两个问题：
 * <ol>
 *   <li>{@code Properties.store()} <b>会把整个文件重排</b>：键按 hash 顺序输出、注释全丢、
 *       手写的 {@code #} 备注和空行一律消失。玩家自己改过的注释、从教程抄的排版会全炸。</li>
 *   <li>{@code Properties.store()} 会自作主张把 {@code :} {@code =} {@code #} {@code !}
 *       这些字符转义，导致「我只想改 motd，结果 20 行全变了」—— diff 里看不出改了什么。</li>
 * </ol>
 *
 * <p>所以这里自己实现：<b>把文件按行读进来，只改命中的那几行，其余原样写回</b>。
 * 只有「新增一个原来不存在的键」才会在末尾追加一行。
 *
 * <h2>转义规则（与服务端读文件的方式保持一致）</h2>
 * MC 用 {@code Properties.load(InputStream)} 读，它按 ISO-8859-1 解码，所以：
 * <ul>
 *   <li><b>非 ASCII 必须写成 {@code \}{@code uXXXX}</b>（如 {@code motd=你好} 要写成
 *       {@code motd=\u4F60\u597D}），否则读出来是乱码 —— 这是 {@link #escapeValue} 干的事；</li>
 *   <li>反斜杠、换行、制表符、{@code =} {@code :} {@code #} {@code !}（在键/value 开头时）
 *       要转义；</li>
 *   <li>读的时候反过来还原（{@link #unescape}），这样界面上能直接显示、编辑中文。</li>
 * </ul>
 *
 * <h2>行结构</h2>
 * <p>文件按行保存，每行是下面三种之一：
 * <ul>
 *   <li><b>注释</b>：首个非空白字符是 {@code #} 或 {@code !}；</li>
 *   <li><b>空行</b>；</li>
 *   <li><b>键值行</b>：{@code key=value} 或 {@code key:value}（也允许只写 {@code key}，
 *       值为空）。</li>
 * </ul>
 * 写回时注释与空行的位置、内容一个字节都不动，缩进（如果有）也保留。
 */
public final class ServerProperties {

    private static final String TAG = "QCL-ServerProps";

    /* ---------------------------------------------------------------------
     *  已知键（用于「缺省值」与界面展示）；不是白名单 —— 未知键一样能读能写。
     * --------------------------------------------------------------------- */

    /** 服务端端口。 */
    public static final String KEY_SERVER_PORT = "server-port";
    /** 服务器描述（MOTD）。 */
    public static final String KEY_MOTD = "motd";
    /** 正版验证。局域网/单机联机要 false。 */
    public static final String KEY_ONLINE_MODE = "online-mode";
    /** 最大玩家数。 */
    public static final String KEY_MAX_PLAYERS = "max-players";
    /** 世界目录名。 */
    public static final String KEY_LEVEL_NAME = "level-name";
    /** 视距（4~32）。 */
    public static final String KEY_VIEW_DISTANCE = "view-distance";
    /** 默认游戏模式（survival / creative / adventure / spectator）。 */
    public static final String KEY_GAMEMODE = "gamemode";
    /** 难度（peaceful / easy / normal / hard）。 */
    public static final String KEY_DIFFICULTY = "difficulty";
    /** PVP 开关。 */
    public static final String KEY_PVP = "pvp";
    /** 命令方块开关。 */
    public static final String KEY_ENABLE_COMMAND_BLOCK = "enable-command-block";
    /** 白名单开关（真正的白名单列表在 whitelist.json）。 */
    public static final String KEY_WHITE_LIST = "white-list";

    /**
     * ★ 1.6.6：{@code enforce-secure-profile}（1.19+ 引入）。
     *
     * <p>默认 true 时，服务端要求客户端提供**带签名链的聊天公钥**；
     * 离线账号拿不到（没有 Mojang 会话），会被直接踢下线或进不去。
     * 手机开服基本都是离线/局域网，所以必须写成 false，否则
     * 「online-mode 已经是 false 了还是连不上」。
     */
    public static final String KEY_ENFORCE_SECURE_PROFILE = "enforce-secure-profile";
    /** RCON 开关（二次停止通道用，见 {@link ServerProcess}）。 */
    public static final String KEY_ENABLE_RCON = "enable-rcon";
    /** RCON 端口。 */
    public static final String KEY_RCON_PORT = "rcon.port";
    /** RCON 密码。 */
    public static final String KEY_RCON_PASSWORD = "rcon.password";

    /**
     * 一个键值行的「原件」。
     *
     * <p>保留 {@link #raw} 是为了<b>未修改的行原样写回</b> —— 连 {@code key:value} 用冒号
     * 还是等号、值里有没有多余空格都不动。
     */
    private static final class Line {
        /** 原始整行（不含换行符）。 */
        String raw;
        /** 键；不是键值行时是 null。 */
        String key;
        /** 已反转义的值；不是键值行时是 null。 */
        String value;

        boolean isEntry() {
            return key != null;
        }
    }

    private final File file;
    private final List<Line> lines = new ArrayList<>();
    /** 键 → 在 {@link #lines} 里的下标（同键出现多次时指向<b>最后一次</b>，与 Properties 语义一致）。 */
    private final Map<String, Integer> index = new LinkedHashMap<>();
    /** 文件是否存在过。 */
    private boolean existed;
    /** 换行符风格：读文件时探测，写回时沿用（Linux 服务端是 \n，Windows 上拷来的可能是 \r\n）。 */
    private String newline = "\n";

    /**
     * @param propertiesFile {@code server.properties} 的完整路径
     */
    public ServerProperties(File propertiesFile) {
        this.file = propertiesFile;
    }

    /**
     * @param serverDir 服务端目录（会自动拼 {@code /server.properties}）
     */
    public ServerProperties(String serverDir) {
        this(new File(serverDir, "server.properties"));
    }

    public File getFile() {
        return this.file;
    }

    public boolean exists() {
        return this.file.isFile();
    }

    /* =====================================================================
     *  读
     * ===================================================================== */

    /**
     * 从磁盘读入。文件不存在时不会抛异常 —— 内存里是空表，
     * 之后 {@link #set} + {@link #save()} 就是「新建一份配置」。
     *
     * @return 是否读到了文件
     */
    public boolean load() {
        this.lines.clear();
        this.index.clear();
        this.existed = this.file.isFile();
        if (!this.existed) {
            return false;
        }
        byte[] data = readAll(this.file);
        if (data == null) {
            return false;
        }
        String text = new String(data, CharsetHolder.LATIN1);
        // 探测换行风格
        int crlf = text.indexOf("\r\n");
        if (crlf >= 0) {
            this.newline = "\r\n";
        } else {
            this.newline = "\n";
        }
        // 按行切（同时去掉 \r）
        //
        // ★ 边界要小心：文本以 \n 结尾时，按 \n 切会多出一段空串。
        //   若把它当成「一个空行」加进 lines，save() 又会给它补一个 \n
        //   ⇒ 每 load+save 一轮文件就多一个空行，越改越长。
        //   所以「末尾换行产生的那段空串」必须丢弃（它只是行终止符，不是空行）。
        int start = 0;
        int len = text.length();
        while (start < len) {
            int nl = text.indexOf('\n', start);
            String raw;
            if (nl < 0) {
                raw = text.substring(start);
                start = len;
            } else {
                raw = text.substring(start, nl);
                start = nl + 1;
            }
            if (raw.endsWith("\r")) {
                raw = raw.substring(0, raw.length() - 1);
            }
            addParsedLine(raw);
        }
        return true;
    }

    /** 解析一行并放入 {@link #lines} / {@link #index}。 */
    private void addParsedLine(String raw) {
        Line line = new Line();
        line.raw = raw;
        parseEntry(line, raw);
        int at = this.lines.size();
        this.lines.add(line);
        if (line.isEntry()) {
            this.index.put(line.key, at);   // 重复键以最后一次为准
        }
    }

    /**
     * 把一行解析成 key / value。
     *
     * <p>规则照 {@code java.util.Properties.load}：
     * 跳过前导空白 → 找第一个未转义的 {@code =} / {@code :} / 空白。
     * 如果这个分隔符是空白，则继续跳过空白；若之后紧跟 {@code =} 或 {@code :}，也把它当分隔符。
     */
    private static void parseEntry(Line line, String raw) {
        int n = raw.length();
        int i = 0;
        while (i < n && isSpace(raw.charAt(i))) {
            i++;
        }
        if (i >= n) {
            return;                     // 空行
        }
        char first = raw.charAt(i);
        if (first == '#' || first == '!') {
            return;                     // 注释
        }
        int keyStart = i;
        boolean escaped = false;
        int sep = -1;
        boolean sepIsSpace = false;
        while (i < n) {
            char c = raw.charAt(i);
            if (escaped) {
                escaped = false;
                i++;
                continue;
            }
            if (c == '\\') {
                escaped = true;
                i++;
                continue;
            }
            if (c == '=' || c == ':') {
                sep = i;
                break;
            }
            if (isSpace(c)) {
                sep = i;
                sepIsSpace = true;
                break;
            }
            i++;
        }
        String key;
        String value;
        if (sep < 0) {
            // 只有键、没有值
            key = unescape(raw.substring(keyStart));
            value = "";
        } else {
            key = unescape(raw.substring(keyStart, sep));
            int v = sep;
            if (sepIsSpace) {
                // 跳过连续空白；若其后紧跟 = 或 :，也算分隔符
                while (v < n && isSpace(raw.charAt(v))) {
                    v++;
                }
                if (v < n && (raw.charAt(v) == '=' || raw.charAt(v) == ':')) {
                    v++;
                }
            } else {
                v = sep + 1;
            }
            while (v < n && isSpace(raw.charAt(v))) {
                v++;
            }
            value = unescape(raw.substring(v));
        }
        if (key.isEmpty()) {
            return;
        }
        line.key = key;
        line.value = value;
    }

    private static boolean isSpace(char c) {
        return c == ' ' || c == '\t' || c == '\f';
    }

    /* =====================================================================
     *  查 / 改
     * ===================================================================== */

    /** 取字符串值；不存在返回 {@code def}。 */
    public String get(String key, String def) {
        Integer at = this.index.get(key);
        if (at == null) {
            return def;
        }
        String v = this.lines.get(at).value;
        return v == null ? def : v;
    }

    /** 取字符串值；不存在返回 null。 */
    public String get(String key) {
        return get(key, null);
    }

    /** 取布尔值（接受 true/false，大小写不敏感）；不存在或无法解析返回 {@code def}。 */
    public boolean getBoolean(String key, boolean def) {
        String v = get(key);
        if (v == null) {
            return def;
        }
        String t = v.trim();
        if ("true".equalsIgnoreCase(t)) {
            return true;
        }
        if ("false".equalsIgnoreCase(t)) {
            return false;
        }
        return def;
    }

    /** 取整数值；不存在或无法解析返回 {@code def}。 */
    public int getInt(String key, int def) {
        String v = get(key);
        if (v == null) {
            return def;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (Throwable t) {
            return def;
        }
    }

    /** 键是否存在。 */
    public boolean has(String key) {
        return this.index.containsKey(key);
    }

    /**
     * 设值。
     *
     * <p>★ <b>只影响目标行</b>：已有的键替换那一行的值（保留缩进与原有的 {@code =}/{@code :}
     * 写法），不存在的键在末尾追加一行。返回是否真的发生了改变 —— 值相同时不动文件，
     * 这样「打开设置页又直接返回」不会把 mtime 改掉、也不会触发服务端重载。
     *
     * @return 是否发生了改变（新增或值不同）
     */
    public boolean set(String key, String value) {
        if (key == null || key.isEmpty()) {
            return false;
        }
        String v = value == null ? "" : value;
        Integer at = this.index.get(key);
        if (at == null) {
            // 新增：先在末尾补一行空的（保证上一个键有换行结尾）
            Line line = new Line();
            line.key = key;
            line.value = v;
            line.raw = key + "=" + escapeValue(v);
            int idx = this.lines.size();
            this.lines.add(line);
            this.index.put(key, idx);
            return true;
        }
        Line line = this.lines.get(at);
        if (v.equals(line.value)) {
            return false;
        }
        line.value = v;
        line.raw = rebuildEntryRaw(line.raw, v);
        return true;
    }

    /** 布尔便捷写法。 */
    public boolean setBoolean(String key, boolean value) {
        return set(key, value ? "true" : "false");
    }

    /** 整数便捷写法。 */
    public boolean setInt(String key, int value) {
        return set(key, String.valueOf(value));
    }

    /**
     * 在保留原行「写法」的前提下重建键值行。
     *
     * <p>做法：找出原行里真实的「值起点」，只把后半段换掉。这样
     * {@code motd : hello} 这种用冒号、带空格的写法不会被改成 {@code motd=...}。
     */
    private static String rebuildEntryRaw(String raw, String value) {
        String escaped = escapeValue(value);
        int n = raw.length();
        int i = 0;
        while (i < n && isSpace(raw.charAt(i))) {
            i++;
        }
        boolean esc = false;
        int valueStart = -1;
        while (i < n) {
            char c = raw.charAt(i);
            if (esc) {
                esc = false;
                i++;
                continue;
            }
            if (c == '\\') {
                esc = true;
                i++;
                continue;
            }
            if (c == '=' || c == ':') {
                valueStart = i + 1;
                break;
            }
            if (isSpace(c)) {
                int j = i;
                while (j < n && isSpace(raw.charAt(j))) {
                    j++;
                }
                if (j < n && (raw.charAt(j) == '=' || raw.charAt(j) == ':')) {
                    j++;
                }
                valueStart = j;
                break;
            }
            i++;
        }
        if (valueStart < 0) {
            // 原来只有键、没有分隔符 → 补一个等号
            return raw + "=" + escaped;
        }
        // 值起点之后的空白不算内容（{@code key= value} 里的那个空格保留）
        int vs = valueStart;
        while (vs < n && isSpace(raw.charAt(vs))) {
            vs++;
        }
        return raw.substring(0, vs) + escaped;
    }

    /* =====================================================================
     *  写
     * ===================================================================== */

    /**
     * 写回磁盘。
     *
     * <p>★ 只在内容确有变化时才写（{@link #set} 返回过 true 的调用者才该调 save）。
     * 写入用「临时文件 + 原子 rename」，避免写到一半被系统杀掉留下半个配置文件 ——
     * 半个 {@code server.properties} 会让服务端起不来。
     *
     * @return 是否写成功
     */
    /**
     * ⚠️ 只写 {@code server.properties.qcl-tmp}，**不会**把它重命名成目标文件。
     *
     * <p>也就是说单独调它 = 磁盘上什么都没变（除多一个 tmp）。
     * 绝大多数场景要用 {@link #saveAtomic()}。
     * 这个方法保留是为了让 saveAtomic 复用拼装逻辑。
     */
    public boolean save() {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try {
            for (int i = 0; i < this.lines.size(); i++) {
                String raw = this.lines.get(i).raw;
                bos.write(raw.getBytes(CharsetHolder.LATIN1));
                // 最后一行也补换行：服务端追加内容时不会和最后一行粘在一起
                bos.write(this.newline.getBytes(CharsetHolder.LATIN1));
            }
        } catch (IOException e) {
            Log.w(TAG, "拼装失败: " + e);
            return false;
        }

        File parent = this.file.getParentFile();
        if (parent != null && !parent.isDirectory()) {
            parent.mkdirs();
        }
        File tmp = new File(this.file.getAbsolutePath() + ".qcl-tmp");
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(tmp);
            out.write(bos.toByteArray());
            out.getFD().sync();
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "写临时文件失败: " + t);
            return false;
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Throwable ignored) {
                    // 忽略
                }
            }
        }
    }

    /**
     * {@link #save()} 的完整版：写临时文件 + rename 覆盖。
     *
     * <p>分成两步是为了「要么是旧文件、要么是新文件」，不存在半个文件。
     * ★ Android 底层是 POSIX {@code rename()}，<b>目标已存在时会原子替换</b> ——
     * 所以这里<b>不能</b>先删旧文件（删了反而出现「两个都不在」的窗口）。
     */
    public boolean saveAtomic() {
        boolean ok = save();
        if (!ok) {
            return false;
        }
        File tmp = new File(this.file.getAbsolutePath() + ".qcl-tmp");
        try {
            if (!tmp.renameTo(this.file)) {
                // 个别 ROM 的 /sdcard 走 FUSE，rename 可能不支持覆盖 → 退回复制
                Log.w(TAG, "rename 失败，退回复制: " + tmp + " -> " + this.file);
                copy(tmp, this.file);
                tmp.delete();
            }
            this.existed = this.file.isFile();
            return this.existed;
        } catch (Throwable t) {
            Log.w(TAG, "提交失败: " + t);
            return false;
        }
    }

    /** 全部键值（按文件里出现的顺序）。 */
    public Map<String, String> snapshot() {
        Map<String, String> out = new LinkedHashMap<>();
        for (int i = 0; i < this.lines.size(); i++) {
            Line l = this.lines.get(i);
            if (l.isEntry()) {
                out.put(l.key, l.value);
            }
        }
        return Collections.unmodifiableMap(out);
    }

    /** 全部键（按文件里出现的顺序）。 */
    public List<String> keys() {
        return new ArrayList<>(snapshot().keySet());
    }

    /* =====================================================================
     *  默认值 / 转义
     * ===================================================================== */

    /**
     * 按需补齐一份「开服即可用」的默认配置。
     *
     * <p>缺键才补，已有的一个都不动 —— 玩家自己改过的端口、视距不会被覆盖。
     *
     * @param port 想要的端口（&lt;=0 时用 25565）
     * @param motd 服务器描述（null 时用「QCL 服主の世界」）
     * @return 是否有改动（调用方据此决定要不要 {@link #saveAtomic()}）
     */
    /**
     * 写默认配置（缺什么补什么，玩家改过的绝不动）。
     *
     * <p>★ 1.6.6：**RCON 默认开启**（原注释写的是"默认不开"，已推翻）。
     *
     * <p>为什么改：一次「启动完就停止、没有任何日志」的实测之后确认，
     * 靠 stdin 管道（{@code Os.dup2(readEnd, 0)}）做优雅停止会破坏启动环境
     * —— 我们把进程的 fd 0 换掉了，而 JREUtils 后续的
     * {@code redirectAndPrintJRELog} / JVM 初始化都可能依赖原始 stdin。
     *
     * <p>RCON 是纯 TCP，<b>完全不碰进程的 fd</b>，天然不干扰启动，
     * 而且是 Minecraft 官方的远程控制协议（{@code stop} 命令走它等于控制台执行）。
     * 代价只是多监听一个端口（默认 25575，仅本机/局域网可达）。
     *
     * <p>★ 密码要随机：写死的话同网段任何人都能远程关你的服。
     * 密码写进 properties 后由 {@code ServerRuntime} 读出来用。
     */
    /**
     * ★ 1.6.6：按玩家的选择**强制校正**正版验证相关的两个键。
     *
     * <h2>为什么是「强制校正」而不是 {@code setIfMissing}</h2>
     * {@code online-mode} 是服务端启动时会读的实时配置。玩家在界面上
     * 换了「正版验证」开关后，如果只补缺失键，旧值永远不会变 ——
     * 表现就是「明明关了正版验证还是连不上」（实测踩到）。
     *
     * <h2>两个键要一起改</h2>
     * <ul>
     *   <li>{@code online-mode}：是否向 Mojang 验证账号；</li>
     *   <li>{@code enforce-secure-profile}：1.19+ 要求客户端带签名链。
     *       <b>离线时必须一起关</b>，否则离线账号照样被拒。</li>
     * </ul>
     *
     * @param onlineMode true = 正版验证（只让正版账号进）；false = 离线模式
     * @return 是否真的改动了文件
     */
    public boolean applyOnlineMode(boolean onlineMode) {
        boolean changed = false;
        changed |= set(KEY_ONLINE_MODE, onlineMode ? "true" : "false");
        // 1.19 之前没有这个键；写进去对老版本无害（MC 忽略未知键）
        changed |= set(KEY_ENFORCE_SECURE_PROFILE, onlineMode ? "true" : "false");
        return changed;
    }

    public boolean applyDefaultIfMissing(int port, String motd) {
        boolean changed = false;
        changed |= setIfMissing(KEY_SERVER_PORT, String.valueOf(port > 0 ? port : 25565));
        changed |= setIfMissing(KEY_MOTD, motd == null ? "QCL 服主の世界" : motd);
        // ★ online-mode 默认写 false：手机上开服基本都是局域网/朋友直连，没有正版验证通道；
        //   写 true 会让所有离线客户端登不上，而玩家根本不知道要来这里改。
        changed |= setIfMissing(KEY_ONLINE_MODE, "false");
        // ★ 1.6.6：enforce-secure-profile 必须同时关掉。
        //   1.19+ 它会要求客户端带签名链，离线账号根本给不出来 ——
        //   只关 online-mode 不关它是**连不上的**（实测：握手后服务端直接断开）。
        changed |= setIfMissing(KEY_ENFORCE_SECURE_PROFILE, "false");
        changed |= setIfMissing(KEY_MAX_PLAYERS, "10");
        changed |= setIfMissing(KEY_LEVEL_NAME, "world");
        changed |= setIfMissing(KEY_VIEW_DISTANCE, "8");      // 手机内存有限，默认比官方的 10 保守
        changed |= setIfMissing(KEY_GAMEMODE, "survival");
        changed |= setIfMissing(KEY_DIFFICULTY, "easy");
        changed |= setIfMissing(KEY_PVP, "true");
        changed |= setIfMissing(KEY_ENABLE_COMMAND_BLOCK, "false");
        changed |= setIfMissing(KEY_WHITE_LIST, "false");

        // ★ 1.6.6：RCON —— 优雅停止的可靠通道（见方法注释）
        //
        //   ⚠️ 只对支持的版本写：RCON 是 1.9pre4（2011）才进 vanilla 的，
        //   b1.7.3 / 1.6.4 / 1.7.10 这些老版本的服务端**没有这个功能**。
        //   给它们写 enable-rcon 不会报错（MC 忽略未知键），但会让
        //   「停止」按钮白试一次 —— 更糟的是日志里会显示「RCON 停止失败」，
        //   玩家以为坏了。
        //   所以老版本干脆不写，停止走「直接结束进程」那条路。
        if (supportsRcon(port)) {
            changed |= setIfMissing(KEY_ENABLE_RCON, "true");
            changed |= setIfMissing(KEY_RCON_PORT, String.valueOf(defaultRconPort(port)));
            if (!has(KEY_RCON_PASSWORD) || get(KEY_RCON_PASSWORD, "").isEmpty()) {
                changed |= set(KEY_RCON_PASSWORD, randomPassword());
            }
        }
        return changed;
    }

    /**
     * 这个版本的服务端支持 RCON 吗。
     *
     * <p>判据来自 {@link #mcVersionHint} —— 但本类拿不到 MC 版本，
     * 所以用「端口 + 调用方的显式开关」决定。默认认为支持（现代版本占绝大多数），
     * 老版本由调用方通过 {@link #setRconSupported(boolean)} 关掉。
     */
    private boolean rconSupported = true;

    /** 调用方可以显式关掉 RCON（老版本 MC 用）。 */
    public void setRconSupported(boolean supported) {
        this.rconSupported = supported;
    }

    private boolean supportsRcon(int port) {
        return this.rconSupported;
    }

    /**
     * 默认 RCON 端口：在游戏端口的基础上偏移，避免和主端口撞。
     *
     * <p>Minecraft 惯例是 25575（= 25565 + 10）。这里按同样思路推算，
     * 但保证落在合法范围内。
     */
    static int defaultRconPort(int gamePort) {
        int p = (gamePort > 0 ? gamePort : 25565) + 10;
        if (p > 65535) {
            p = 25575;
        }
        return p;
    }

    /** 生成 RCON 随机密码（只含字母数字，避免 properties 转义问题）。 */
    static String randomPassword() {
        final String chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789";
        final java.security.SecureRandom r = new java.security.SecureRandom();
        final StringBuilder sb = new StringBuilder("qcl");
        for (int i = 0; i < 12; i++) {
            sb.append(chars.charAt(r.nextInt(chars.length())));
        }
        return sb.toString();
    }

    /** 缺才补。 */
    public boolean setIfMissing(String key, String value) {
        if (has(key)) {
            return false;
        }
        return set(key, value);
    }

    /**
     * 把值转义成 properties 能安全读回的形式。
     *
     * <p>★ 非 ASCII 全部写成 {@code \}{@code uXXXX}：{@code Properties.load} 按 ISO-8859-1 解码，
     * 直接把 UTF-8 字节塞进去，服务端读到的 MOTD 会是乱码。
     */
    public static String escapeValue(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                case '\f':
                    sb.append("\\f");
                    break;
                case ' ':
                    // properties 只在「开头」需要转义空格；这里保守起见，开头才转
                    if (i == 0) {
                        sb.append("\\ ");
                    } else {
                        sb.append(' ');
                    }
                    break;
                case '=':
                case ':':
                case '#':
                case '!':
                    // 同样只在开头需要；但值里出现这些字符时转义更安全（服务端两边都接受）
                    sb.append('\\').append(c);
                    break;
                default:
                    if (c < 0x20 || c > 0x7E) {
                        sb.append("\\u");
                        String hex = Integer.toHexString(c).toUpperCase();
                        for (int p = hex.length(); p < 4; p++) {
                            sb.append('0');
                        }
                        sb.append(hex);
                    } else {
                        sb.append(c);
                    }
                    break;
            }
        }
        return sb.toString();
    }

    /**
     * 反转义（{@code \}{@code uXXXX}、{@code \n}、{@code \\} 等）。
     *
     * <p>非法转义（如孤立的 {@code \x}）按「原样保留 x」处理，与 {@code Properties.load} 一致。
     */
    public static String unescape(String s) {
        if (s == null || s.isEmpty() || s.indexOf('\\') < 0) {
            return s;
        }
        StringBuilder sb = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c != '\\' || i + 1 >= s.length()) {
                sb.append(c);
                i++;
                continue;
            }
            char n = s.charAt(i + 1);
            i += 2;
            switch (n) {
                case 't':
                    sb.append('\t');
                    break;
                case 'n':
                    sb.append('\n');
                    break;
                case 'r':
                    sb.append('\r');
                    break;
                case 'f':
                    sb.append('\f');
                    break;
                case 'u':
                    if (i + 4 <= s.length()) {
                        try {
                            sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                            i += 4;
                        } catch (NumberFormatException e) {
                            sb.append('u');     // 坏转义，原样保留
                        }
                    } else {
                        sb.append('u');
                    }
                    break;
                default:
                    sb.append(n);
                    break;
            }
        }
        return sb.toString();
    }

    /* =====================================================================
     *  IO 小工具（不依赖工程内其它工具类，避免跨包耦合）
     * ===================================================================== */

    private static byte[] readAll(File f) {
        InputStream in = null;
        try {
            in = new FileInputStream(f);
            ByteArrayOutputStream bos = new ByteArrayOutputStream((int) Math.min(f.length() + 16, 64 * 1024));
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        } catch (Throwable t) {
            Log.w(TAG, "读文件失败: " + f + " " + t);
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                    // 忽略
                }
            }
        }
    }

    private static void copy(File src, File dst) throws IOException {
        InputStream in = null;
        FileOutputStream out = null;
        try {
            in = new FileInputStream(src);
            out = new FileOutputStream(dst);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            out.getFD().sync();
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                    // 忽略
                }
            }
            if (out != null) {
                try {
                    out.close();
                } catch (Throwable ignored) {
                    // 忽略
                }
            }
        }
    }

    /** 延迟初始化的字符集常量（避免每次 {@code Charset.forName} 查表）。 */
    private static final class CharsetHolder {
        /** properties 文件按 ISO-8859-1 读写（与 {@code Properties.load} 一致）。 */
        static final java.nio.charset.Charset LATIN1 = java.nio.charset.Charset.forName("ISO-8859-1");
    }
}
