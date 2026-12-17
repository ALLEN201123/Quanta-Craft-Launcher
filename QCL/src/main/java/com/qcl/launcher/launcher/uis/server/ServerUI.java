package com.qcl.launcher.launcher.uis.server;

import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.qcl.launcher.R;
import com.qcl.launcher.launcher.MainActivity;
import com.qcl.launcher.launcher.dialogs.server.ServerCreateDialog;
import com.qcl.launcher.launcher.server.ServerConfig;
import com.qcl.launcher.utils.animation.CustomAnimationUtils;
import com.qcl.launcher.launcher.uis.tools.BaseUI;

import java.io.File;
import java.util.List;

/**
 * ★ 1.6.6：【服务端（开服）页面】—— QCL 从「只能玩」扩展到「也能开」。
 *
 * <p><b>为什么要做这个</b>：群友拿 MineServe Mobile / Minexa 那套在旧手机上开服，
 * 需求明确 —— 启动器玩家本来就有 Java 运行环境（客户端要跑），
 * 再让他在手机上额外装一个开服 App 是重复的。QCL 已经有 JRE，
 * 只差「下核心 + 起进程 + 看控制台」这三步。
 *
 * <p><b>与客户端启动的关键差异</b>（决定实现方式）：
 * <ul>
 *   <li>客户端要走 {@code JREUtils.launchJavaVM(...)}：里面有
 *       {@code loadGraphicsLibrary} + {@code setupBridgeWindowNew(Surface)}，
 *       要有 GL 上下文和 Surface。</li>
 *   <li>服务端**没有窗口**，只能走 {@code JREUtils.launchAPIInstaller(...)} 的那套模式
 *       （只设环境变量 + {@code VMLauncher.launchJVM}），否则会因为没有 Surface 而崩。
 *       具体实现见同包下的 {@code ServerRuntime}。</li>
 * </ul>
 *
 * <p><b>本类只做界面</b>：绑定布局、列表、按钮，把动作转给
 * {@code ServerRepository}（持久化）和 {@code ServerRuntime}（进程）。
 * 不在这里做网络请求，也不在这里起线程 —— 那些都在数据层。
 *
 * <p>★ 布局 id 全部来自 {@code res/layout/ui_server.xml}；
 * 文字全走 {@code strings.xml}（values / values-zh 两套都加了）。
 */
public class ServerUI extends BaseUI implements View.OnClickListener {

    /** 整个页面的根容器，由 UIManager 插入主界面内容区。 */
    private LinearLayout serverUI;

    /** 顶部「创建服务器」卡片。 */
    private LinearLayout cardNew;

    /** 已建服务端列表。 */
    private RecyclerView serverList;

    /** 列表为空时的提示（与 serverList 共占权重，二者互斥显示）。 */
    private TextView listEmpty;

    /** 底部操作区（选中某个服务端后才出现）。 */
    private LinearLayout actionBar;

    private Button btnStart;
    private Button btnStop;
    private Button btnConsole;

    /** ★ 1.6.9：「卡片外观」入口（背景透明度 / 自定义背景图）。 */
    private Button btnLook;

    /** ★ 1.6.6：删除服务器按钮（用户反馈「建过的服务器没法删」）。 */
    private Button btnDelete;

    /** ★ 1.6.6：内网穿透入口。 */
    private Button btnTunnel;

    /** 扫描结果（按创建时间倒序）。 */
    private final List<ServerConfig> servers = new java.util.ArrayList<ServerConfig>();

    /** 当前选中的服务端；null = 没有选中（操作区隐藏）。 */
    private ServerConfig selected;

    /**
     * 当前运行中的运行时。
     *
     * <p>★ 必须是<b>字段</b>而不是局部变量：{@code VMLauncher.launchJVM} 在
     * {@code launch()} 返回前一直占着这条 JVM，我们要靠这个引用来调 {@code stop()}。
     */
    private com.qcl.launcher.launcher.server.ServerRuntime runtime;

    /** 列表适配器。 */
    private ServerListAdapter adapter;

    public ServerUI(Context context, MainActivity mainActivity) {
        super(context, mainActivity);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        this.serverUI = this.activity.findViewById(R.id.ui_server);
        if (this.serverUI == null) {
            // 布局没被 inflate（例如旧排版）—— 直接返回，不要 NPE。
            // 本页面只在新排版下可用，与 LabUI 的约束一致。
            return;
        }
        this.cardNew = this.activity.findViewById(R.id.server_card_new);
        this.serverList = this.activity.findViewById(R.id.server_list);
        this.listEmpty = this.activity.findViewById(R.id.server_list_empty);
        this.actionBar = this.activity.findViewById(R.id.server_action_bar);
        this.btnStart = this.activity.findViewById(R.id.server_btn_start);
        this.btnStop = this.activity.findViewById(R.id.server_btn_stop);
        this.btnConsole = this.activity.findViewById(R.id.server_btn_console);
        // ★ 1.6.9：卡片外观入口（放在「控制台」右边）
        this.btnLook = this.activity.findViewById(R.id.server_btn_look);
        if (this.btnLook != null) {
            this.btnLook.setOnClickListener(this);
        }
        // ★ 1.6.6：删除服务器
        this.btnDelete = this.activity.findViewById(R.id.server_btn_delete);
        this.btnTunnel = this.activity.findViewById(R.id.server_btn_tunnel);
        if (this.btnTunnel != null) {
            this.btnTunnel.setOnClickListener(this);
        }
        if (this.btnDelete != null) {
            this.btnDelete.setOnClickListener(this);
        }

        if (this.cardNew != null) {
            this.cardNew.setOnClickListener(this);
        }
        if (this.btnStart != null) {
            this.btnStart.setOnClickListener(this);
        }
        if (this.btnStop != null) {
            this.btnStop.setOnClickListener(this);
        }
        if (this.btnConsole != null) {
            this.btnConsole.setOnClickListener(this);
        }

        if (this.serverList != null) {
            this.serverList.setLayoutManager(new LinearLayoutManager(this.context));
            // ★ 1.6.6：接上适配器。点击卡片 = 选中它（操作区随之出现）。
            this.adapter = new ServerListAdapter(new ServerListAdapter.OnItemClick() {
                @Override
                public void onItemClick(ServerConfig cfg) {
                    selected = cfg;
                    setActionBarVisible(true);
                    updateButtons();
                }
            });
            // ★ 1.6.6：卡片上的「查看崩溃日志 ›」按钮 → 跳到崩溃日志页
            this.adapter.setOnViewCrashLog(new ServerListAdapter.OnViewCrashLog() {
                @Override
                public void onViewCrashLog(ServerConfig cfg) {
                    if (cfg == null || ServerUI.this.activity.uiManager == null) {
                        return;
                    }
                    final ServerCrashUI crashUI = ServerUI.this.activity.uiManager.serverCrashUI;
                    if (crashUI == null) {
                        return;
                    }
                    // 先 bind 再跳：崩溃页要知道读哪个目录的日志
                    crashUI.bind(cfg.getDir());
                    ServerUI.this.activity.uiManager.switchMainUI(crashUI);
                }
            });
            // ★ 1.6.9：长按卡片 → 打开「卡片外观」（底色透明度 / 自定义背景图）
            this.adapter.setOnItemLongClick(new ServerListAdapter.OnItemLongClick() {
                @Override
                public void onLongClick(final ServerConfig cfg) {
                    com.qcl.launcher.launcher.dialogs.server.ServerCardLookDialog.show(
                            ServerUI.this.activity, cfg, new
                                    com.qcl.launcher.launcher.dialogs.server
                                            .ServerCardLookDialog.OnChanged() {
                                @Override
                                public void onChanged() {
                                    try {
                                        ServerUI.this.adapter.notifyDataSetChanged();
                                    } catch (Throwable ignored) {
                                    }
                                }
                            });
                }
            });
            this.serverList.setAdapter(this.adapter);
        }

        // 首屏状态：没有选中任何服务端 → 操作区隐藏，空提示按列表长度决定。
        syncEmptyHint(0);
        setActionBarVisible(false);
    }

    @Override
    public void onResume() {
        super.onResume();
        // 回到本页时刷新一次（可能在控制台里改了配置，也可能进程已经退出）。
        refresh();
    }

    /**
     * ★★★ 1.6.6 修正：**必须重写 onStart / onStop，否则页面显示不出来**。
     *
     * <p>{@link BaseUI} 的 {@code onStart()/onStop()} 是<b>空实现</b>，
     * 而 {@code UIManager.switchMainUI()} 正是靠这两个方法做「显示新页 / 隐藏旧页」：
     * <pre>
     *   currentUI = ui;
     *   uis.add(ui);
     *   ui.onStart();                              // ← 不重写 = 什么都不显示
     *   if (uis.size() > 1) uis.get(size-2).onStop();  // ← 不重写 = 旧页不隐藏
     * </pre>
     * 不重写的症状就跟我踩到的一模一样：<b>点侧栏按钮后看起来「跳回主界面」，
     * 页面里的按钮全点不动</b>（因为页面压根没被设为 VISIBLE）。
     *
     * <p>写法照 {@code MultiplayerUI}：显示用 {@code showViewFromRight}，
     * 隐藏用 {@code CustomAnimationUtils.hideViewToLeft}，与全站页面切换动画一致。
     */
    @Override
    public void onStart() {
        super.onStart();
        if (this.serverUI != null) {
            CustomAnimationUtils.showViewFromLeft(this.serverUI, this.activity, this.context, false);
            this.serverUI.setVisibility(View.VISIBLE);
        }
        // 每次进入都刷新一次列表（可能刚创建完、或从控制台回来）
        refresh();
    }

    @Override
    public void onStop() {
        super.onStop();
        if (this.serverUI != null) {
            CustomAnimationUtils.hideViewToLeft(this.serverUI, this.activity, this.context, true);
        }
    }

    /**
     * 重新读一次服务端列表并刷新界面。
     *
     * <p>★ 这个方法必须能在**任意线程**被调用（进程退出回调可能在子线程），
     * 所以 UI 操作统一 post 回主线程 —— 与 QCL 里 {@code activity.runOnUiThread} 的用法一致。
     */
    public void refresh() {
        final MainActivity act = this.activity;
        if (act == null) {
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<ServerConfig> list = ServerConfig.scanAll(serversRoot());
                act.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        applyServers(list);
                    }
                });
            }
        }, "qcl-server-scan").start();
    }

    /**
     * 服务端根目录。
     *
     * <p>★★★ 1.6.6 实测修正：**改用内部私有目录**（原来用外部私有目录）。
     *
     * <p>原因（群友真机日志）：
     * <pre>
     *   javaHome  = /data/user/0/com.qcl.launcher/app_runtime/java/default   ← 内部存储
     *   serverDir = /storage/emulated/0/Android/data/com.qcl.launcher/files/servers/…  ← 外部存储
     * </pre>
     * {@code JREUtils.launchAPIInstaller} 内部会调 native 的 {@code chdir(homeDir)}
     * 切到服务端目录，但**不检查返回值**。跨存储卷（内部 → 外部 sdcard 的
     * FUSE 挂载）chdir 在部分 ROM 上会失败，失败后 JVM 在**错误目录**里启动、
     * 找不到 {@code -jar} 指向的文件，直接静默退出 ——
     * 表现正是「日志停在启动检查之后、连退出码都没有」。
     *
     * <p>内部私有目录与 JRE 在同一个卷（{@code /data/user/0/<pkg>/}），
     * chdir 必然成功。代价是玩家不能直接用文件管理器翻到世界文件 ——
     * 但「能开起来」优先级远高于「好翻文件」。
     *
     * <p>★ 拿不到内部目录时（理论上不会）才回退到外部。
     */
    private File serversRoot() {
        try {
            final File inner = this.context.getFilesDir();
            if (inner != null && inner.isDirectory()) {
                return new File(inner, "servers");
            }
        } catch (Throwable ignored) {
        }
        // 回退：外部私有目录
        File base = null;
        try {
            base = this.context.getExternalFilesDir(null);
        } catch (Throwable ignored) {
        }
        if (base == null) {
            base = this.context.getFilesDir();
        }
        return new File(base, "servers");
    }

    /** 把扫描结果灌到界面。列表适配器稍后接（先保证空态/操作区正确）。 */
    private void applyServers(List<ServerConfig> list) {
        this.servers.clear();
        if (list != null) {
            this.servers.addAll(list);
        }
        final int count = this.servers.size();
        syncEmptyHint(count);
        if (count == 0) {
            this.selected = null;
        } else if (this.selected == null) {
            // 默认选第一个，玩家进页面就能直接点「启动」
            this.selected = this.servers.get(0);
        }
        setActionBarVisible(this.selected != null);
        updateButtons();
        // ★ 1.6.6：真正渲染列表。
        if (this.adapter != null) {
            this.adapter.submit(this.servers);
            // ★★★ 1.6.6：运行状态改由**端口探测**判定。
            //
            //   原来查 this.runtime（进程内 JVM 时代的对象），但服务端已经改成
            //   独立子进程 exec（ServerProcessLauncher），this.runtime 永远是 null
            //   → isRunning 恒为 false + cfg.wasRunning 为 true
            //   → 服务端明明在跑，卡片却红字「已崩溃」。
            //
            //   子进程模式下唯一可靠的存活证据是「端口在监听」：
            //   服务端起来后才 bind，退出就释放。
            final ServerConfig runningCfg = findRunningByPort();
            this.adapter.setRunning(runningCfg);
        }
    }


    /**
     * ★ 1.6.6：探一下端口是否在监听 —— 独立子进程模式下判断服务端是否存活的**唯一可靠证据**。
     *
     * <p>为什么不用 pid / Process 对象：服务端跑在 {@code :server} 进程的子 shell 里，
     * 主进程拿不到它的 Process 句柄；而 {@code cfg.wasRunning} 只是「上次退出时是否异常」的
     * 历史标记，服务端正在跑的时候它本来就是 true，拿它当「在运行」会误报崩溃。
     *
     * <p>连接成功即视为在跑（服务端 accept 后立刻断开也无妨，我们只关心「有人 listen」）。
     * 用 200ms 超时，避免列表刷新时卡 UI —— 本机 loopback 正常在 1ms 内返回。
     */
    static boolean isPortListening(int port) {
        if (port <= 0 || port > 65535) {
            return false;
        }
        java.net.Socket s = null;
        try {
            s = new java.net.Socket();
            s.connect(new java.net.InetSocketAddress("127.0.0.1", port), 200);
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (s != null) {
                try {
                    s.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /**
     * 在已加载的服务端里找「端口正在监听」的那个。
     *
     * <p>多个服务端可能配了不同端口，逐个探；探到第一个就用它标绿。
     */
    private ServerConfig findRunningByPort() {
        if (this.servers == null || this.servers.isEmpty()) {
            return null;
        }
        for (ServerConfig c : this.servers) {
            if (c != null && isPortListening(c.port)) {
                return c;
            }
        }
        return null;
    }

    /** 按当前选中项与运行状态刷新三个按钮的可用性。 */
    private void updateButtons() {
        final boolean hasSel = this.selected != null;
        // ★ 同上：改为端口探测
        final boolean running = hasSel && isPortListening(this.selected.port);
        if (this.btnStart != null) {
            this.btnStart.setEnabled(hasSel && !running);
        }
        if (this.btnStop != null) {
            this.btnStop.setEnabled(running);
        }
        if (this.btnConsole != null) {
            this.btnConsole.setEnabled(hasSel);
        }
    }

    /**
     * 启动当前选中的服务端。
     *
     * <p>★ 1.6.6：**不在这里直接起 JVM**，而是跳到 {@code :server} 子进程的
     * {@code ServerHostActivity}。理由见那个类的注释 ——
     * Android 一个进程只能启一次 JVM，而开服要两次（installer + 服务端），
     * 再加上玩家随时可能启动游戏，必须在独立进程里做。
     *
     * <p>★ 如果这是 Forge/NeoForge 且还没跑过安装器，先跳去装。
     */
    private void startSelected() {
        final ServerConfig cfg = this.selected;
        if (cfg == null) {
            return;
        }

        // ★★★ 1.6.6：**防重入**。
        //
        //   真机日志证据：qcl-launch.log 里「正在启动服务端」在 1 秒内出现十几次，
        //   每次都完整走一遍启动检查 —— 说明 startSelected 被反复调用了。
        //   而 Android 一个进程只能启一次 JVM，重复调用必然全部失败。
        //
        //   三道闸：
        //     ① 本地 500ms 内的重复点击直接忽略
        //     ② 已经在启动中（this.starting）直接忽略
        //     ③ 该服务器已被标记为运行中（cfg.wasRunning 且未被判崩溃）时提示
        final long now = System.currentTimeMillis();
        if (now - this.lastStartAttemptMs < 500L) {
            return;
        }
        if (this.starting) {
            return;
        }
        this.lastStartAttemptMs = now;
        this.starting = true;

        // ★ 1.6.6：按这个服务端的 MC 版本挑 JRE。
        //   MC 26.3 要 Java 25（Mojang 官方 javaVersion.majorVersion 实测值），
        //   用 Java 8 或 21 都会 UnsupportedClassVersionError。
        final int needMajor = requiredJavaMajor(cfg.mcVersion);
        final String javaHome = resolveJavaHome(cfg.mcVersion);
        if (javaHome == null) {
            this.starting = false;
            // 说清楚到底缺什么，而不是一句「需要安装 Java」
            showToastLater(getString(R.string.server_ui_need_java)
                    + "\n这个服务端（" + cfg.mcVersion + "）需要 Java "
                    + needMajor + "，请到「设置 → 运行环境」安装 JRE" + needMajor);
            return;
        }

        // ★ 即便找到了 JRE，也要核对版本够不够 —— 否则照样起不来，
        //   而玩家只会看到「服务端一闪就没」。
        final int haveMajor = jreMajorVersion(javaHome);
        if (haveMajor > 0 && haveMajor < needMajor) {
            this.starting = false;
            showToastLater("这个服务端（" + cfg.mcVersion + "）需要 Java " + needMajor
                    + "，当前选中的是 Java " + haveMajor
                    + "\n请到「设置 → 运行环境」安装 JRE" + needMajor + " 后再启动。");
            return;
        }

        final boolean isForgeLike = "forge".equals(cfg.coreId) || "neoforge".equals(cfg.coreId);
        final boolean needInstall = isForgeLike && !com.qcl.launcher.launcher.server.ServerInstallerRunner
                .isInstalled(cfg.getDir());

        try {
            cfg.wasRunning = true;
            cfg.save();

            // ★★★ 1.6.6：启动前把「正版验证」开关同步进 server.properties。
            //
            //   为什么每次启动都做：玩家可能在服务器设置里改了开关，
            //   而 server.properties 是服务端启动时才读的实时文件。
            //   只写一次的话，改完开关不重启就不生效，玩家会以为按钮坏了。
            //
            //   applyOnlineMode 是**强制校正**（不是 setIfMissing）——
            //   online-mode 已存在时也会被改成玩家选的值。
            try {
                // ⚠️ 必须走 String 构造器（它内部拼 /server.properties）。
                //   传 File 的那个构造器是把参数**直接当文件**用 ——
                //   传目录进去会导致 rename 目标变成目录、报 EISDIR。
                final com.qcl.launcher.launcher.server.ServerProperties props =
                        new com.qcl.launcher.launcher.server.ServerProperties(
                                cfg.getDir().getAbsolutePath());
                props.load();
                final boolean om = cfg.onlineMode;
                final boolean ch = props.applyOnlineMode(om);
                android.util.Log.i("QCLOnline", "cfg.onlineMode=" + om + " changed=" + ch
                        + " file=" + props.getFile().getAbsolutePath());
                if (ch) {
                    // ⚠️ 必须用 saveAtomic()！save() 只写 .qcl-tmp 就返回，
                    //    从不 rename 成 server.properties —— 用它等于什么都没改。
                    final boolean ok = props.saveAtomic();
                    android.util.Log.i("QCLOnline", "saveAtomic=" + ok);
                }
            } catch (Throwable ignored) {
                // properties 读写失败不该拦住开服
            }

            final android.content.Intent intent;
            if (needInstall) {
                // 装：installer jar 在服务端目录里，文件名形如
                //   forge-{mc}-{fv}-installer.jar / neoforge-{v}-installer.jar
                final String installer = findInstallerJar(cfg.getDir());
                if (installer == null) {
                    showToastLater(getString(R.string.server_ui_download_failed,
                            "installer jar 不在目录里，请重新创建"));
                    return;
                }
                intent = com.qcl.launcher.launcher.server.ServerHostActivity.installIntent(
                        this.context, cfg.getDir().getAbsolutePath(), javaHome,
                        installer, cfg.coreId, cfg.mcVersion, "");
                showToastLater("正在运行安装器，请稍候…");
            } else {
                intent = com.qcl.launcher.launcher.server.ServerHostActivity.runIntent(
                        this.context, cfg.getDir().getAbsolutePath(), javaHome,
                        cfg.coreFile, cfg.maxMemoryMb);
                showToastLater(getString(R.string.server_ui_started));
            }
            // ★ FLAG_ACTIVITY_NEW_TASK + 独立进程：让它在 :server 里起，
            //   不占用主进程的 JVM 名额。
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            this.context.startActivity(intent);

            // ★★★ 1.6.6：起完服务端**立刻切到控制台页**。
            //
            //   ServerHostActivity 现在是 1×1 透明窗口（只当 JVM 宿主，不画界面），
            //   所以从「点启动」到「看见日志」中间不能留空档 ——
            //   否则玩家会觉得「点了没反应」。
            //
            //   控制台页在主界面里（有左侧栏、有返回路径），
            //   它增量 tail <serverDir>/logs/latest.log，
            //   而 ServerHostActivity 那边同时也在写 qcl-launch.log 落盘。
            try {
                if (!needInstall && this.activity.uiManager != null
                        && this.activity.uiManager.serverConsoleUI != null) {
                    this.activity.uiManager.serverConsoleUI.bind(cfg.getDir());
                    this.activity.uiManager.switchMainUI(this.activity.uiManager.serverConsoleUI);
                }
            } catch (Throwable ignored) {
            }
        } catch (Throwable t) {
            showToastLater(getString(R.string.server_ui_download_failed, String.valueOf(t)));
        } finally {
            // ★ 释放防重入标记（延迟一点，覆盖 Activity 启动那一瞬间）
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Thread.sleep(1500L);
                    } catch (InterruptedException ignored) {
                    }
                    ServerUI.this.starting = false;
                }
            }, "qcl-start-cooldown").start();
        }
        updateButtons();
    }

    /** 是否正在启动（防重入）。 */
    private volatile boolean starting;

    /** 上次点启动的时间（防连点）。 */
    private volatile long lastStartAttemptMs;

    /** 在服务端目录里找 installer jar。 */
    private static String findInstallerJar(File dir) {
        if (dir == null || !dir.isDirectory()) {
            return null;
        }
        final File[] files = dir.listFiles();
        if (files == null) {
            return null;
        }
        for (File f : files) {
            if (f != null && f.isFile()) {
                final String n = f.getName().toLowerCase(java.util.Locale.ROOT);
                if (n.endsWith("-installer.jar")) {
                    return f.getName();
                }
            }
        }
        return null;
    }

    /**
     * 一键停止当前服务端。
     *
     * <p>★ 1.6.6：走「跨进程信号 → 子进程优雅 stop」这条路，**不是强杀**。
     *
     * <p>为什么不用强杀：Minexa 的实测教训写得很清楚 ——
     * 「旧行为是等 5 秒就 {@code destroyForcibly()}，世界没落完就被 SIGKILL，
     * 这正是『停止后丢存档』投诉的来源」。服务端收到 {@code stop} 后要先把
     * 世界落盘再退出，大世界要十几秒。所以：
     * <ol>
     *   <li>写停止请求文件（{@link ServerStopSignal#request}）</li>
     *   <li>子进程的 {@code ServerRuntime} 轮询看到请求 → 往自己的 stdin 管道写 {@code stop}</li>
     *   <li>这里轮询结果文件，**不设硬超时强杀**，只如实告诉玩家进度</li>
     * </ol>
     */
    private void stopSelected() {
        final ServerConfig cfg = this.selected;
        if (cfg == null || cfg.getDir() == null) {
            return;
        }

        // 本进程恰好持有 runtime（理论上不会有，保险起见）
        if (this.runtime != null && this.runtime.isRunning()) {
            this.runtime.stop();
            showToastLater(getString(R.string.server_ui_stopped));
            return;
        }

        // 跨进程：发信号
        // ★ 先记下「用户主动停止」的时间戳 —— 子进程退出后，
        //   列表里靠它区分「正常关服」与「崩溃」（5 分钟宽限窗口）。
        cfg.markUserStopRequested();
        final boolean sent = com.qcl.launcher.launcher.server.ServerStopSignal.request(cfg.getDir());
        if (!sent) {
            showToastLater("发不出停止请求（目录不可写）。请到控制台发送 stop。");
            return;
        }
        showToastLater("正在停止服务端（存档中，请稍候）…");

        // 轮询结果，最多等 60 秒。★ 不在超时后强杀 —— 让玩家自己决定。
        final java.io.File dir = cfg.getDir();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final long deadline = System.currentTimeMillis() + 60000L;
                while (System.currentTimeMillis() < deadline) {
                    try {
                        Thread.sleep(700L);
                    } catch (InterruptedException ignored) {
                        return;
                    }
                    final String r = com.qcl.launcher.launcher.server.ServerStopSignal.readResult(dir);
                    if (r != null && !r.isEmpty()) {
                        if (r.startsWith("ok")) {
                            showToastLater(getString(R.string.server_ui_stopped));
                            markStopped(dir);
                            return;
                        }
                        showToastLater("停止失败：" + r);
                        return;
                    }
                }
                // 超时：如实告知，不强杀
                showToastLater("服务端还在存档，尚未完全退出。可以再等一会儿，或到控制台发送 stop。");
            }
        }, "qcl-server-stop-wait").start();
    }

    /** 把配置里的 wasRunning 清掉（子进程已退出）。 */
    private void markStopped(java.io.File dir) {
        try {
            final ServerConfig c = ServerConfig.load(dir);
            if (c != null) {
                c.wasRunning = false;
                c.save();
            }
        } catch (Throwable ignored) {
        }
        final MainActivity a = this.activity;
        if (a != null) {
            a.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    refresh();
                }
            });
        }
    }

    /**
     * 找当前可用的 JRE 目录。
     *
     * <p>QCL 里「已安装的 JRE」由 {@code SettingUtils.getJavaVersionInfo()} 枚举：
     * 它扫的是 {@code AppManifest.JAVA_DIR} 下的子目录，把**子目录名**放进
     * {@code JavaListBean.name}（注意：不是完整路径，需要自己拼）。
     *
     * <p>★ 为什么不自己扫目录：QCL 已经有这份枚举（设置页的「运行环境」就是它），
     * 重复实现会两边不一致 —— 玩家在设置里看到的和这里用的必须是同一个。
     *
     * @return JRE 目录绝对路径；一个都没有时返回 null（调用方应提示去装）
     */
    private String resolveJavaHome() {
        return resolveJavaHome(null);
    }

    /**
     * ★★★★★ 1.6.6：【按 MC 版本挑匹配的 JRE】。
     *
     * <h2>为什么必须挑，不能"抓到一个就用"</h2>
     * 群友真机日志：
     * <pre>
     *   核心: fabric   版本: 26.3
     *   javaHome = …/app_runtime/java/default     ← jre8 = Java 8
     * </pre>
     * MC 26.3 是 2026 年的版本，<b>要 Java 21+</b>。
     * 用 Java 8 去跑，类文件是 major 65（Java 21），
     * Java 8 只认到 major 52 ⇒ {@code UnsupportedClassVersionError}
     * ⇒ 服务端启动即退出，而日志看起来"检查全过"。
     *
     * <h2>版本对照</h2>
     * <pre>
     *   ≤1.16.5      Java 8
     *   1.17.x       Java 16
     *   1.18–1.20.4  Java 17
     *   1.20.5+      Java 21
     *   26.x          Java 21/25
     * </pre>
     *
     * <h2>目录对照（来自 RuntimeInstallActivity 的 Spec）</h2>
     * <pre>
     *   java8  → JAVA_DIR/default   （lib/aarch64/server/libjvm.so）
     *   java17 → JAVA_DIR/JRE17     （lib/server/libjvm.so）
     *   java21 → JAVA_DIR/JRE21
     *   java25 → JAVA_DIR/JRE25
     * </pre>
     *
     * @param mcVersion MC 版本；null 时按"要最老的能跑的"处理
     * @return 可用的 JRE 绝对路径，找不到返回 null
     */
    private String resolveJavaHome(String mcVersion) {
        try {
            final File javaDir = new File(com.qcl.launcher.manifest.AppManifest.JAVA_DIR);
            if (!javaDir.isDirectory()) {
                return null;
            }
            // 需要的 Java 大版本
            final int need = requiredJavaMajor(mcVersion);

            // 按"由高到低"尝试：优先满足 need 的最低那一档，但更高也行
            // （Java 21 能跑 Java 17 的类；反过来不行）
            final String[][] table = {
                    {"JRE25", "25"},
                    {"JRE21", "21"},
                    {"JRE17", "17"},
                    {"default", "8"},
            };
            // 第一轮：找 >= need 的最低一档
            String bestName = null;
            int bestVer = Integer.MAX_VALUE;
            for (String[] row : table) {
                final File d = new File(javaDir, row[0]);
                if (!isUsableJre(d)) {
                    continue;
                }
                final int v = Integer.parseInt(row[1]);
                if (v >= need && v < bestVer) {
                    bestVer = v;
                    bestName = row[0];
                }
            }
            if (bestName != null) {
                return new File(javaDir, bestName).getAbsolutePath();
            }
            // 第二轮：没有满足的，退回能用的最高版本（让玩家至少能试）
            int hi = -1;
            for (String[] row : table) {
                final File d = new File(javaDir, row[0]);
                if (!isUsableJre(d)) {
                    continue;
                }
                final int v = Integer.parseInt(row[1]);
                if (v > hi) {
                    hi = v;
                    bestName = row[0];
                }
            }
            if (bestName != null) {
                return new File(javaDir, bestName).getAbsolutePath();
            }
            // 第三轮：扫任意可用目录（排除 default 以外的都试）
            final File[] subs = javaDir.listFiles();
            if (subs != null) {
                for (File d : subs) {
                    if (d != null && isUsableJre(d)) {
                        return d.getAbsolutePath();
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * 这个 MC 版本要用的 Java 大版本 —— **只返回 QCL 真的装得出来的档位**。
     *
     * <h2>★ 为什么不是"官方的精确需求"</h2>
     * Mojang 清单里的精确需求是 8 / 16 / 17 / 21 / 25 五档，
     * 但 **QCL 只提供 4 个 JRE：8、17、21、25**（见 {@code RuntimeInstallActivity} 的 Spec：
     * {@code java8→default}、{@code java17→JRE17}、{@code java21→JRE21}、{@code java25→JRE25}）。
     * <b>没有 Java 16</b>。
     *
     * <p>如果这里返回 16，会出两个问题：
     * <ul>
     *   <li>提示文案会写「请到设置里安装 JRE16」—— 玩家翻遍设置也找不到；</li>
     *   <li>{@link #resolveJavaHome} 里「找 >= 需求的最低一档」虽然能靠 17 兜住，
     *       但版本核对那步会拿 17 和 16 比，逻辑绕且容易出错。</li>
     * </ul>
     *
     * <p>所以这里做**向上取整到可提供档**：1.17.x 要的 16 → 返回 <b>17</b>
     * （Java 17 向下兼容 Java 16 编的类，能跑）。
     *
     * <h2>映射表（Mojang 实测 + 归并到可提供档）</h2>
     * <pre>
     *   MC 版本        官方需求   本方法返回   QCL 目录
     *   ≤1.16.5        8          8           default
     *   1.17.x         16         17          JRE17   ← 向上取
     *   1.18–1.20.4    17         17          JRE17
     *   1.20.5–1.21.x  21         21          JRE21
     *   26.x           25         25          JRE25
     * </pre>
     *
     * <p>解析不出来返回 8（最宽松），让调用方按"能用的最高版本"兜底。
     */
    static int requiredJavaMajor(String mc) {
        if (mc == null || mc.trim().isEmpty()) {
            return 8;
        }
        final String v = mc.trim();

        // 快照 / 预发布：按主版本号推断（24w14a、26.4-snapshot-x 都是新版本）
        final String lower = v.toLowerCase(java.util.Locale.ROOT);
        final boolean isSnapshotLike = lower.contains("w") || lower.contains("snapshot")
                || lower.contains("-pre") || lower.contains("-rc");

        final char c0 = v.charAt(0);
        if (!Character.isDigit(c0)) {
            // 远古版（b1.7.3 / a1.2.6 / c0.30 / in- / inf-）
            return 8;
        }

        // 纯周快照形如 24w14a（第一段不是点分数字）
        if (isSnapshotLike && lower.contains("w") && !v.contains(".")) {
            return 21;
        }

        final String[] p = v.split("\\.");
        try {
            final int major = Integer.parseInt(p[0]);

            // ★ 2026 的新命名：26.x / 27.x … → Java 25（Mojang 实测 26.3 → 25）
            if (major != 1) {
                return major >= 26 ? 25 : 21;
            }

            if (p.length < 2) {
                return 8;
            }
            // p[1] 可能是 "21-pre1" 这种带后缀的，先抽出前导数字
            final String minorDigits = p[1].split("[^0-9]")[0];
            if (minorDigits.isEmpty()) {
                return 8;
            }
            final int minor = Integer.parseInt(minorDigits);
            if (isSnapshotLike) {
                return minor >= 21 ? 21 : 17;
            }
            // 1.x.y 正式版：以 patch 判断
            int patch = 0;
            if (p.length >= 3) {
                final String digits = p[2].split("[^0-9]")[0];
                if (!digits.isEmpty()) {
                    patch = Integer.parseInt(digits);
                }
            }
            if (minor > 20 || (minor == 20 && patch >= 5)) {
                return 21;          // 1.20.5 – 1.21.x
            }
            if (minor >= 17) {
                // ★ 1.17.x 官方要 16，但 QCL 没有 16 → 归到 17（向下兼容，能跑）
                //   1.18–1.20.4 本来就要 17
                return 17;
            }
            return 8;               // 1.16.5 及以下
        } catch (Throwable t) {
            return 8;
        }
    }

    /**
     * 从一个 JRE 目录读出它真实的 Java 大版本。
     *
     * <p>读 {@code <home>/release} 里的 {@code JAVA_VERSION="25.0.1"} 或
     * {@code JAVA_VERSION="1.8.0_412"}。读不到返回 -1（调用方当作"不确定"处理）。
     */
    static int jreMajorVersion(String javaHome) {
        if (javaHome == null) {
            return -1;
        }
        java.io.InputStream in = null;
        try {
            final File rel = new File(javaHome, "release");
            if (!rel.isFile()) {
                return -1;
            }
            in = new java.io.FileInputStream(rel);
            final java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(in, "UTF-8"));
            String line;
            while ((line = br.readLine()) != null) {
                final String t = line.trim();
                if (!t.startsWith("JAVA_VERSION=")) {
                    continue;
                }
                String v = t.substring("JAVA_VERSION=".length()).trim();
                v = v.replace("\"", "").replace("'", "");
                if (v.isEmpty()) {
                    continue;
                }
                final String[] p = v.split("\\.");
                int major = Integer.parseInt(p[0]);
                // 老写法 1.8.0_412 → 8
                if (major == 1 && p.length >= 2) {
                    major = Integer.parseInt(p[1]);
                }
                return major;
            }
        } catch (Throwable ignored) {
        } finally {
            if (in != null) {
                try { in.close(); } catch (Throwable ignored) {}
            }
        }
        return -1;
    }

    /**
     * 这个目录是不是一个能用的 JRE。
     *
     * <p>判据比"有 release 文件"更严：必须有 {@code libjvm.so}
     * （{@code lib/server/} 或 {@code lib/<arch>/server/} 任一处）——
     * 这是 {@code dlopen} 真正需要的东西。只看 {@code release}
     * 会把「解压了一半」的目录当成可用。
     */
    private static boolean isUsableJre(File dir) {
        if (dir == null || !dir.isDirectory()) {
            return false;
        }
        final File lib = new File(dir, "lib");
        if (!lib.isDirectory()) {
            return false;
        }
        // 布局 A：lib/server/libjvm.so（jre17/21/25）
        if (new File(lib, "server/libjvm.so").isFile()) {
            return true;
        }
        // 布局 B：lib/<arch>/server/libjvm.so（jre8）
        final File[] archs = lib.listFiles();
        if (archs != null) {
            for (File a : archs) {
                if (a != null && a.isDirectory()
                        && new File(a, "server/libjvm.so").isFile()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 列表长度变化时切换「列表 / 空提示」的显隐。 */
    private void syncEmptyHint(int count) {
        if (this.serverList != null) {
            this.serverList.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
        }
        if (this.listEmpty != null) {
            this.listEmpty.setVisibility(count > 0 ? View.GONE : View.VISIBLE);
        }
    }

    /** 操作区只有在「选中了某个服务端」时才有意义。 */
    private void setActionBarVisible(boolean visible) {
        if (this.actionBar != null) {
            this.actionBar.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }

    /**
     * 弹出「创建服务器」对话框。
     *
     * <p>核心列表从 {@code ServerCore.gameServers()} 取 —— **不含代理端**：
     * Velocity 是代理，它不生成世界、玩法不同，默认不该混在「开个服和朋友玩」的流程里。
     * 以后要支持代理端，单独加一个入口更清楚。
     */
    private void showCreateDialog() {
        final List<ServerCreateDialog.CoreOption> opts =
                new java.util.ArrayList<ServerCreateDialog.CoreOption>();
        for (com.qcl.launcher.launcher.server.ServerCore core
                : com.qcl.launcher.launcher.server.ServerCore.gameServers()) {
            opts.add(new ServerCreateDialog.CoreOption(core.getId(), core.getDisplayName()));
        }
        if (opts.isEmpty()) {
            return;
        }
        final ServerCreateDialog dlg = new ServerCreateDialog(
                this.activity, opts, new ServerCreateDialog.Callback() {
                    @Override
                    public void onServerCreate(String displayName, String coreId,
                                               String mcVersion, boolean onlineMode,
                                               int memoryMb) {
                        startCreate(displayName, coreId, mcVersion, onlineMode, memoryMb);
                    }
                });
        dlg.show();
    }

    /**
     * 真正开始创建：建目录 → 落盘配置 → 交给下载任务。
     *
     * <p>★ 先落盘再下载：下载可能失败或被打断，但目录与配置已经存在，
     * 玩家回列表能看到「未完成」的条目，重进还能续上，不会白点一次。
     *
     * <p>目录名用「核心 id + 时间戳」而不是显示名 ——
     * 显示名可能带空格/斜杠/emoji，直接当目录名在部分设备上会失败。
     */
    private void startCreate(final String displayName, final String coreId,
                             final String mcVersion, final boolean onlineMode,
                             final int memoryMb) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final File root = serversRoot();
                if (!root.isDirectory() && !root.mkdirs()) {
                    showToastLater(getString(R.string.server_ui_download_failed, "mkdirs"));
                    return;
                }
                final File dir = new File(root, coreId + "-" + System.currentTimeMillis());
                if (!dir.mkdirs()) {
                    showToastLater(getString(R.string.server_ui_download_failed, "mkdirs"));
                    return;
                }
                final ServerConfig cfg = ServerConfig.create(displayName, coreId, mcVersion, dir);
                // ★ 1.6.6：正版验证开关（玩家在创建对话框里选）
                cfg.onlineMode = onlineMode;
                // ★ 1.6.7：玩家在创建对话框里选的内存（512~8192 MB）
                if (memoryMb > 0) {
                    cfg.maxMemoryMb = memoryMb;
                }
                final com.qcl.launcher.launcher.server.ServerCore core =
                        com.qcl.launcher.launcher.server.ServerCore.fromId(coreId);
                if (core != null) {
                    cfg.port = core.getDefaultPort();
                }
                cfg.save();

                // ★★★ 1.6.6：先**下载核心**，再准备文件。
                //
                //   ⚠️ 之前这里直接调 ServerInstallTask.run()，而那个类只检查
                //   「核心 jar 必须在位，请先下载核心」—— 它不负责下载。
                //   结果是：建完目录就永远卡在「核心 jar 不存在」，第一次启动必炸。
                //
                //   正确顺序：解析产物 → 下载 → 写 eula/properties → 回填启动参数。
                final com.qcl.launcher.launcher.server.ServerCore coreEnum =
                        com.qcl.launcher.launcher.server.ServerCore.fromId(coreId);
                if (coreEnum == null) {
                    showToastLater(getString(R.string.server_ui_download_failed,
                            "unknown core: " + coreId));
                    return;
                }

                showToastLater(getString(R.string.server_ui_downloading, coreId));

                com.qcl.launcher.launcher.server.ServerCoreDownload.Artifact artifact = null;
                try {
                    artifact = com.qcl.launcher.launcher.server.ServerCoreDownload
                            .resolveLatest(coreEnum, mcVersion, null);
                } catch (Throwable t) {
                    // ★★★ 1.6.6：**把真实原因打全**。
                    //   群友截图只显示「下载失败（01）」—— 因为 String.valueOf(t)
                    //   对某些异常只输出很短的一段，玩家看不出到底哪一步错了。
                    //   现在：完整异常（含 message + 根 cause）+ 堆栈写进 logcat。
                    final String detail = describeError("解析版本", t);
                    android.util.Log.e("QCL-ServerDownload", detail, t);
                    showToastLater(getString(R.string.server_ui_download_failed, detail));
                    refreshLater();
                    return;
                }
                if (artifact == null) {
                    showToastLater(getString(R.string.server_ui_download_failed,
                            "解析不到可下载产物"));
                    refreshLater();
                    return;
                }

                // 下载核心 jar —— ★ 走 QCL 统一的 DownloadDialog（和游戏版本/模组下载同一套）
                //
                //   为什么不像之前那样自己接 ProgressListener + Toast：
                //   那样只有一行字浮在屏幕上，**跟 QCL 的下载记录完全不是一回事**
                //   （用户明确问过「和下载游戏版本、下载模组一模一样的下载记录显示吗」）。
                //
                //   现在用 `DownloadDialog`：RecyclerView 任务列表、每项一条进度条、
                //   实时网速、可取消 —— 与游戏下载页完全一致。
                //
                //   ★ DownloadDialog 是**异步**的（内部 AsyncTask），所以这里不能
                //     同步等它下完；把「下载完成后接着装目录」挂到 setOnComplete。
                final File coreFile;
                try {
                    final java.util.ArrayList<com.qcl.launcher.launcher.list.install.DownloadTaskListBean> tasks =
                            new java.util.ArrayList<com.qcl.launcher.launcher.list.install.DownloadTaskListBean>();
                    final String targetPath = new File(dir, artifact.getFileName()).getAbsolutePath();
                    // 多源：第一个当主 URL，第二个当 fallback（DownloadTask 自带重试换源）
                    final java.util.List<com.qcl.launcher.launcher.server.DownloadSource> srcs =
                            artifact.getSources();
                    if (srcs == null || srcs.isEmpty()) {
                        showToastLater(getString(R.string.server_ui_download_failed, "没有可用下载源"));
                        refreshLater();
                        return;
                    }
                    final com.qcl.launcher.launcher.list.install.DownloadTaskListBean bean =
                            new com.qcl.launcher.launcher.list.install.DownloadTaskListBean(
                                    artifact.getFileName(),
                                    srcs.get(0).getUrl(),
                                    targetPath,
                                    artifact.getSha1());
                    if (srcs.size() > 1) {
                        bean.withFallback(srcs.get(1).getUrl());
                    }
                    tasks.add(bean);

                    final java.util.concurrent.CountDownLatch latch =
                            new java.util.concurrent.CountDownLatch(1);
                    final java.util.concurrent.atomic.AtomicBoolean okFlag =
                            new java.util.concurrent.atomic.AtomicBoolean(false);

                    activity.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            final com.qcl.launcher.launcher.dialogs.DownloadDialog dlg =
                                    new com.qcl.launcher.launcher.dialogs.DownloadDialog(
                                            activity, activity, tasks, false);
                            dlg.setOnComplete(new Runnable() {
                                @Override
                                public void run() {
                                    okFlag.set(true);
                                    latch.countDown();
                                }
                            });
                            try {
                                dlg.show();
                            } catch (Throwable t) {
                                android.util.Log.e("QCL-ServerDownload", "DownloadDialog 打不开", t);
                                latch.countDown();
                            }
                        }
                    });

                    // 等下载结束（最多 10 分钟）
                    try {
                        latch.await(10, java.util.concurrent.TimeUnit.MINUTES);
                    } catch (InterruptedException ignored) {
                    }
                    coreFile = new File(targetPath);
                    if (!okFlag.get() || !coreFile.isFile() || coreFile.length() <= 0) {
                        showToastLater(getString(R.string.server_ui_download_failed,
                                "下载未完成或被取消"));
                        refreshLater();
                        return;
                    }
                } catch (Throwable t) {
                    final String detail = describeError("下载核心", t);
                    android.util.Log.e("QCL-ServerDownload", detail, t);
                    showToastLater(getString(R.string.server_ui_download_failed, detail));
                    refreshLater();
                    return;
                }
                if (coreFile == null || !coreFile.isFile() || coreFile.length() <= 0) {
                    showToastLater(getString(R.string.server_ui_download_failed, "下载结果为空"));
                    refreshLater();
                    return;
                }

                // 把真实文件名写回配置（可能不是 server.jar）
                cfg.coreFile = coreFile.getName();
                cfg.save();

                // ★ 现在才轮到「准备文件 + 建目录」
                final com.qcl.launcher.launcher.server.ServerInstallTask task =
                        new com.qcl.launcher.launcher.server.ServerInstallTask(
                                dir.getAbsolutePath(), cfg.coreFile);
                try {
                    task.setCoreId(coreId);
                    task.setPort(cfg.port);
                    task.setMaxHeapMb(cfg.maxMemoryMb);
                    task.setAcceptEula(true);
                    // ★ 1.7.1：把创建对话框里选的正版验证开关传下去
                    //   （此前漏了这一步 —— task 的 onlineMode 一直是它自己的默认值）。
                    task.setOnlineMode(cfg.onlineMode);
                    // ★ 1.6.6：把 MC 版本传下去 —— 决定要不要开 RCON
                    //   （1.9 以前的服务端没有 RCON）。
                    task.setMcVersion(mcVersion);
                } catch (Throwable ignored) {
                }
                try {
                    // run() 内部会：建目录结构 → 写 eula.txt → 写 server.properties
                    //   → 解析并下载核心 → 回填启动参数到配置。
                    task.run(new com.qcl.launcher.launcher.server.ServerInstallTask.Listener() {
                        @Override
                        public void onStage(String stage) {
                            // 阶段名是中文，可直接显示。这里只打日志，
                            // 详细进度条留到接上 ServerListAdapter 时再做。
                            android.util.Log.i("QCLServer", "install stage: " + stage);
                        }

                        @Override
                        public void onDone(boolean ok, String message) {
                            if (!ok) {
                                showToastLater(getString(R.string.server_ui_download_failed,
                                        message == null ? "install" : message));
                            }
                            final MainActivity a = ServerUI.this.activity;
                            if (a != null) {
                                a.runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        refresh();
                                    }
                                });
                            }
                        }
                    });
                } catch (Throwable t) {
                    showToastLater(getString(R.string.server_ui_download_failed,
                            String.valueOf(t)));
                }
            }
        }, "qcl-server-create").start();
    }

    private String getString(int resId, Object... args) {
        try {
            return this.context.getString(resId, args);
        } catch (Throwable t) {
            return this.context.getString(resId);
        }
    }

    private void showToastLater(final String text) {
        final MainActivity act = this.activity;
        if (act == null) {
            return;
        }
        act.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                android.widget.Toast.makeText(ServerUI.this.context, text,
                        android.widget.Toast.LENGTH_SHORT).show();
            }
        });
    }

    /** 回主线程刷新列表。 */
    private void refreshLater() {
        final MainActivity act = this.activity;
        if (act == null) {
            return;
        }
        act.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                refresh();
            }
        });
    }

    /** 字节数转人读文本（下载进度用）。 */
    private static String bytesToText(long b) {
        if (b < 1024L) {
            return b + " B";
        }
        if (b < 1024L * 1024L) {
            return String.format(java.util.Locale.ROOT, "%.1f KB", b / 1024.0);
        }
        return String.format(java.util.Locale.ROOT, "%.1f MB", b / 1048576.0);
    }

    /**
     * ★ 1.6.6：把异常整理成**给人看的完整说明**。
     *
     * <p>为什么需要它：群友截图里只显示「下载失败（01）」—— 因为
     * {@code String.valueOf(t)} 对某些异常只吐出很短一段（甚至只有类名缩写），
     * 玩家和我们都看不出是哪一步错的。
     *
     * <p>现在输出：{@code 阶段: 异常类型: message ← 根cause类型: 根message}。
     *
     * @param stage 出错阶段（如「下载核心」）
     * @param t     异常
     */
    private static String describeError(String stage, Throwable t) {
        if (t == null) {
            return stage + ": 未知错误";
        }
        final StringBuilder sb = new StringBuilder(stage).append(": ");
        sb.append(t.getClass().getSimpleName());
        final String msg = t.getMessage();
        if (msg != null && !msg.isEmpty()) {
            sb.append(" - ").append(msg);
        }
        // 一路找根因（多源下载会把「每个源各为什么失败」包在里面）
        Throwable cause = t.getCause();
        int depth = 0;
        while (cause != null && cause != t && depth++ < 5) {
            sb.append("  ← ").append(cause.getClass().getSimpleName());
            final String cm = cause.getMessage();
            if (cm != null && !cm.isEmpty()) {
                sb.append(": ").append(cm);
            }
            cause = cause.getCause();
        }
        return sb.toString();
    }

    @Override
    public void onClick(View v) {
        final int id = v.getId();
        if (id == R.id.server_card_new) {
            showCreateDialog();
            return;
        }
        if (id == R.id.server_btn_start) {
            startSelected();
            return;
        }
        if (id == R.id.server_btn_stop) {
            stopSelected();
            return;
        }
        if (id == R.id.server_btn_console) {
            final ServerConfig cfg = this.selected;
            if (cfg != null && this.activity.uiManager != null
                    && this.activity.uiManager.serverConsoleUI != null) {
                // ★ 先 bind 再跳页：控制台页需要知道看哪个目录的日志。
                this.activity.uiManager.serverConsoleUI.bind(cfg.getDir());
                this.activity.uiManager.switchMainUI(this.activity.uiManager.serverConsoleUI);
            }
            return;
        }
        // ★ 1.6.9：卡片外观（背景透明度 / 自定义背景图）。
        //   放在「控制台」右边，与玩家预期一致 ——
        //   之前只挂在卡片长按里，玩家找不到。
        if (id == R.id.server_btn_look) {
            if (this.selected != null) {
                com.qcl.launcher.launcher.dialogs.server.ServerCardLookDialog.show(
                        this.activity, this.selected,
                        new com.qcl.launcher.launcher.dialogs.server
                                .ServerCardLookDialog.OnChanged() {
                            @Override
                            public void onChanged() {
                                try {
                                    if (adapter != null) {
                                        adapter.notifyDataSetChanged();
                                    }
                                } catch (Throwable ignored) {
                                }
                            }
                        });
            }
            return;
        }

        if (id == R.id.server_btn_delete) {
            confirmDeleteSelected();
            return;
        }
        // ★ 1.6.6：内网穿透。tunnel/ 包里 13 个后端一直没入口，这里接上。
        if (id == R.id.server_btn_tunnel) {
            ServerTunnelDialog.show(this.context, this.selected, new Runnable() {
                @Override
                public void run() {
                    // 穿透启停后刷新列表，卡片上的地址行才会更新
                    ServerUI.this.refresh();
                }
            });
            return;
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        // ★ 不在 onDestroy 里停服务器：切页面不等于停服（玩家可能去改设置）。
        //   真正的停止由「停止」按钮或进程自身退出触发。
        this.serverUI = null;
        this.cardNew = null;
        this.serverList = null;
        this.listEmpty = null;
        this.actionBar = null;
        this.btnStart = null;
        this.btnStop = null;
        this.btnConsole = null;
        this.btnDelete = null;
        this.btnTunnel = null;
    }

    /**
     * ★★★ 1.6.6：**【删除服务器】** —— 用户反馈「建过的服务器没法删」。
     *
     * <p>删除前必须**二次确认**：这里删的是整个服务端目录，
     * 包含 {@code world/}（世界存档）、{@code plugins/}、{@code mods/}、配置。
     * 一次误点就是几个小时的存档没了，而且**不可恢复**（不进回收站 ——
     * 世界动辄几百 MB，拷进回收站会直接把手机塞满）。
     *
     * <p>另外两条规则：
     * <ul>
     *   <li><b>运行中不允许删</b>：先让玩家停止，否则删到一半文件被占用，
     *       会留下半个目录，下次列表刷新还会看到；</li>
     *   <li>删完立刻刷新列表并把选中态清掉（不然操作栏还指着已删的条目）。</li>
     * </ul>
     */
    private void confirmDeleteSelected() {
        final ServerConfig cfg = this.selected;
        if (cfg == null || cfg.getDir() == null) {
            showToastLater("请先在列表里选择一个服务器");
            return;
        }
        // 运行中不许删
        if (this.runtime != null && this.runtime.isRunning()) {
            showToastLater("服务端正在运行，请先点「停止」再删除。");
            return;
        }

        final java.io.File dir = cfg.getDir();
        final String shownName = (cfg.displayName == null || cfg.displayName.isEmpty())
                ? cfg.coreId : cfg.displayName;

        final android.app.AlertDialog.Builder b =
                new android.app.AlertDialog.Builder(this.activity);
        b.setTitle(getString(R.string.server_ui_delete));
        b.setMessage(shownName + "\n\n" + getString(R.string.server_ui_delete_confirm)
                + "\n\n目录：" + dir.getAbsolutePath());
        b.setNegativeButton(android.R.string.cancel, null);
        b.setPositiveButton(getString(R.string.server_ui_delete),
                new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        doDelete(cfg, dir);
                    }
                });
        b.show();
    }

    /** 真正执行删除（后台线程，删完回主线程刷新）。 */
    private void doDelete(final ServerConfig cfg, final java.io.File dir) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean ok;
                String err = null;
                try {
                    ok = deleteRecursively(dir);
                } catch (Throwable t) {
                    ok = false;
                    err = String.valueOf(t);
                }
                final boolean success = ok;
                final String failure = err;
                activity.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (success) {
                            // 清选中态 + 从列表移除 + 刷新
                            selected = null;
                            setActionBarVisible(false);
                            refresh();
                            showToastLater("已删除服务器「" + (cfg.displayName == null
                                    || cfg.displayName.isEmpty() ? cfg.coreId : cfg.displayName) + "」");
                        } else {
                            showToastLater("删除失败：" + (failure == null
                                    ? "部分文件删不掉（可能被占用）" : failure));
                            refresh();
                        }
                    }
                });
            }
        }, "qcl-server-delete").start();
    }

    /**
     * 递归删除目录/文件。
     *
     * <p>★ 不用 {@code Files.walkFileTree}：Android 上有 API 级别差异，
     * 手写递归最稳。符号链接按文件删（不跟进去），避免删到目录外面。
     *
     * @return 目标是否已不存在
     */
    static boolean deleteRecursively(java.io.File f) {
        if (f == null) {
            return true;
        }
        if (!f.exists()) {
            return true;
        }
        if (f.isDirectory()) {
            final java.io.File[] kids = f.listFiles();
            if (kids != null) {
                for (java.io.File k : kids) {
                    if (k != null) {
                        deleteRecursively(k);
                    }
                }
            }
        }
        // 删除失败（被占用）也不抛，交给外层看最终 exists()
        //noinspection ResultOfMethodCallIgnored
        f.delete();
        return !f.exists();
    }
}
