package com.qcl.launcher.launcher.uis.server;

import java.io.File;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.qcl.launcher.R;
import com.qcl.launcher.launcher.server.ServerConfig;
import com.qcl.launcher.launcher.server.ServerCore;

import java.util.ArrayList;
import java.util.List;

/**
 * ★ 1.6.6：服务端列表适配器。
 *
 * <p>每张卡片显示：名称 / 核心+版本 / 端口 / 运行状态。
 *
 * <p>★ 为什么不用 ListView：QCL 其它页面（版本列表、下载列表）已经统一用
 * RecyclerView + Adapter 这一套，混用两套列表体系会让主题与点击态不一致。
 *
 * <p>★ 卡片布局是**代码里拼**的而不是单独一个 xml：
 * 它就四个 TextView，为它单独建一个 layout 文件不值得；
 * 更重要的是——这样以后要加字段（比如「上次退出异常」）只改这一个类，
 * 不会出现「xml 改了但 Java 没改」的错配。
 */
public class ServerListAdapter extends RecyclerView.Adapter<ServerListAdapter.Holder> {

    /** 点击回调。 */
    public interface OnItemClick {
        void onItemClick(ServerConfig cfg);
    }

    /**
     * ★ 1.6.6：**崩溃日志**回调。
     *
     * <p>服务端异常退出（不是玩家点停止）时，卡片上会出现「查看崩溃日志」
     * 按钮，点它走这个回调 —— 由 {@code ServerUI} 打开日志查看页。
     */
    public interface OnViewCrashLog {
        void onViewCrashLog(ServerConfig cfg);
    }

    private final List<ServerConfig> items = new ArrayList<ServerConfig>();
    private final OnItemClick clickListener;

    /** ★ 1.6.6：崩溃日志按钮的回调。 */
    private OnViewCrashLog crashListener;

    /** 当前正在运行的那个（用来显示「运行中」），可为 null。 */
    private ServerConfig running;

    public ServerListAdapter(OnItemClick listener) {
        this.clickListener = listener;
    }

    /** ★ 1.6.9：卡片长按回调（打开「卡片外观」设置）。 */
    public interface OnItemLongClick {
        void onLongClick(com.qcl.launcher.launcher.server.ServerConfig cfg);
    }

    /** ★ 1.6.9：卡片长按回调（打开「卡片外观」设置）。 */
    private OnItemLongClick longClickListener;

    /** 设置长按回调。 */
    public void setOnItemLongClick(OnItemLongClick l) {
        this.longClickListener = l;
    }

    /** 设置崩溃日志回调。 */
    public void setOnViewCrashLog(OnViewCrashLog listener) {
        this.crashListener = listener;
    }

    /** 整体替换数据。 */
    public void submit(List<ServerConfig> list) {
        this.items.clear();
        if (list != null) {
            this.items.addAll(list);
        }
        notifyDataSetChanged();
    }

    /** 标记哪个在运行（传 null 表示都不在跑）。 */
    public void setRunning(ServerConfig cfg) {
        this.running = cfg;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        final Context ctx = parent.getContext();

        // ★★★★★ 1.6.9：卡片结构改为 FrameLayout：
        //   [0] bgImage   —— 铺满整张卡的自定义背景图（无图时 GONE）
        //   [1] content   —— 原来的竖排 LinearLayout（标题/副标题/状态/穿透/崩溃按钮）
        //
        //   为什么必须这样：玩家可以给卡片设背景图，图片要**铺在文字下面**。
        //   用 card.setBackground 塞图片得处理圆角 mask（mask 会盖住图、
        //   部分 ROM 上 LayerDrawable.setLayerInset 不生效），坑很多；
        //   FrameLayout 两层最直接，圆角统一由 outline provider 裁。
        final android.widget.FrameLayout card = new android.widget.FrameLayout(ctx);
        // 圆角裁剪：让 bgImage 也遵守 10dp 圆角（否则图片会方角溢出）
        card.setClipToOutline(true);
        try {
            card.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override
                public void getOutline(android.view.View v, android.graphics.Outline outline) {
                    outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(ctx, 10));
                }
            });
        } catch (Throwable ignored) {
        }

        final android.widget.ImageView bgImage = new android.widget.ImageView(ctx);
        bgImage.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        bgImage.setVisibility(android.view.View.GONE);
        card.addView(bgImage, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final LinearLayout content = new LinearLayout(ctx);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12));
        card.addView(content, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 可点击 + 有触摸反馈（与 QCL 其它卡片一致）
        card.setClickable(true);
        card.setFocusable(true);
        // ★★★ 1.6.6：**卡片必须有实心背景**。
        //
        //   原来用 android.R.drawable.list_selector_background ——
        //   那是系统的「点击高亮」drawable，**默认完全透明**，只在按下时变色。
        //   结果：卡片平时没有底色，直接透出主界面背景图，
        //   文字浮在壁纸上几乎看不清（用户实测：「卡片基本全是透明的」）。
        //
        //   现在：圆角实心背景 + 按下高亮（用 layer-list，两者都要）。
        card.setBackground(makeCardBackground(ctx));

        final TextView title = new TextView(ctx);
        title.setTextSize(15);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        content.addView(title, matchWrap());

        final TextView sub = new TextView(ctx);
        sub.setTextSize(12);
        sub.setPadding(0, dp(ctx, 2), 0, 0);
        content.addView(sub, matchWrap());

        final TextView status = new TextView(ctx);
        status.setTextSize(12);
        status.setPadding(0, dp(ctx, 4), 0, 0);
        content.addView(status, matchWrap());

        // ★★★ 1.6.6：内网穿透地址**常驻显示在卡片上**。
        //
        //   原来只在启动穿透时弹一次 Toast，几秒后就没了 —— 玩家想复制地址给朋友，
        //   根本来不及记，还得再点一次穿透窗口。现在这一行常驻在卡片里，
        //   有穿透时显示「🌐 36.x.x.x:2153」，没有时整行隐藏。
        final TextView tunnelAddr = new TextView(ctx);
        tunnelAddr.setTextSize(12);
        tunnelAddr.setTextColor(0xFF2E7D32);       // 绿色：和「运行中」同色系
        tunnelAddr.setPadding(0, dp(ctx, 4), 0, 0);
        tunnelAddr.setVisibility(View.GONE);
        tunnelAddr.setClickable(true);
        tunnelAddr.setFocusable(true);
        // 点一下复制到剪贴板（方便发给朋友）
        tunnelAddr.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final CharSequence txt = ((TextView) v).getText();
                if (txt == null || txt.length() == 0) {
                    return;
                }
                try {
                    final android.content.ClipboardManager cm =
                            (android.content.ClipboardManager) v.getContext()
                                    .getSystemService(Context.CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("QCL 穿透地址", txt));
                    android.widget.Toast.makeText(v.getContext(), "已复制：" + txt,
                            android.widget.Toast.LENGTH_SHORT).show();
                } catch (Throwable ignored) {
                }
            }
        });
        content.addView(tunnelAddr, matchWrap());

        // ★★★ 1.6.6：崩溃时才显示的「查看崩溃日志」按钮。
        //
        //   为什么放在卡片里而不是弹窗：卡片上直接看到红色「已崩溃」+
        //   一个按钮，玩家一眼就知道「点这里看原因」，不用先点进服务器详情。
        //
        //   为什么用 TextView 而不是 Button：QCL 里 Button 自带 Material 阴影和
        //   minWidth/minHeight，塞进列表卡片会把行高撑得很丑；这里要的是
        //   「一行小字链接」的观感。
        final TextView crashButton = new TextView(ctx);
        crashButton.setTextSize(12);
        crashButton.setText("查看崩溃日志 ›");
        crashButton.setTextColor(0xFFC62828);
        crashButton.setPadding(0, dp(ctx, 6), 0, 0);
        crashButton.setVisibility(View.GONE);
        crashButton.setClickable(true);
        crashButton.setFocusable(true);
        content.addView(crashButton, matchWrap());

        // 卡片之间留点空隙
        final RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(ctx, 8);
        card.setLayoutParams(lp);

        return new Holder(card, title, sub, status, tunnelAddr, crashButton, bgImage);
    }

    /**
     * ★ 1.6.9：把 {@code cfg} 的卡片外观应用到 {@code card}。
     *
     * <ul>
     *   <li>底色：{@code cfg.cardAlpha}</li>
     *   <li>背景图：{@code cfg.cardImagePath} + {@code cardImageAlpha}</li>
     * </ul>
     * 图片用 {@code View} 的 background 挂在**一个专门的背景 ImageView** 上，
     * 该 ImageView 由 {@link Holder} 持有（见 onCreateViewHolder）。
     */
    private static void applyCardLook(Context ctx, android.widget.FrameLayout card,
                                      android.widget.ImageView bgImage,
                                      com.qcl.launcher.launcher.server.ServerConfig cfg) {
        final int alpha = cfg == null ? 0 : cfg.cardAlpha;
        card.setBackground(makeCardBackground(ctx, alpha));

        if (bgImage == null) {
            return;
        }
        final String path = cfg == null ? null : cfg.cardImagePath;
        if (path == null || path.isEmpty() || !new java.io.File(path).isFile()) {
            bgImage.setImageDrawable(null);
            return;
        }
        try {
            final android.graphics.Bitmap bmp =
                    android.graphics.BitmapFactory.decodeFile(path);
            if (bmp == null) {
                bgImage.setImageDrawable(null);
                return;
            }
            bgImage.setImageBitmap(bmp);
            bgImage.setScaleType(cfg.cardImageScale == 1
                    ? android.widget.ImageView.ScaleType.FIT_CENTER
                    : android.widget.ImageView.ScaleType.CENTER_CROP);
            final int ia = cfg.cardImageAlpha <= 0 ? 255 : cfg.cardImageAlpha;
            bgImage.setAlpha(ia / 255f);
            bgImage.setVisibility(android.view.View.VISIBLE);
        } catch (Throwable ignored) {
            bgImage.setImageDrawable(null);
        }
    }

    public void onBindViewHolder(@NonNull Holder holder, int position) {
        final ServerConfig cfg = this.items.get(position);

        // ★ 1.6.9：按这个服务器自己的外观设置刷卡片（底色透明度 + 自定义背景图）
        try {
            final android.widget.FrameLayout card = (android.widget.FrameLayout) holder.itemView;
            applyCardLook(card.getContext(), card, holder.bgImage, cfg);
        } catch (Throwable ignored) {
        }

        // ★ 1.6.9：长按卡片 → 打开「卡片外观」设置。
        //   必须挂在 onBindViewHolder（这里有确定的 position），
        //   不能在 onCreateViewHolder 里用 getBindingAdapterPosition()
        //   —— 那时 ViewHolder 还没绑定到任何位置。
        try {
            holder.itemView.setLongClickable(true);
            final ServerConfig bound = cfg;
            holder.itemView.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    if (longClickListener != null) {
                        longClickListener.onLongClick(bound);
                        return true;
                    }
                    return false;
                }
            });
        } catch (Throwable ignored) {
        }

        holder.title.setText(cfg.displayName == null || cfg.displayName.isEmpty()
                ? cfg.coreId : cfg.displayName);

        // 核心名 + 版本。核心 id 转成人类可读名（fromId 未知时退回原始 id）
        final ServerCore core = ServerCore.fromId(cfg.coreId);
        final String coreName = core == null ? cfg.coreId : core.getDisplayName();
        holder.sub.setText(coreName + " · " + cfg.mcVersion + " · :" + cfg.port);

        // ★★★ 1.6.6：状态判定 + 崩溃按钮。
        //
        //   三种状态：
        //     · 运行中（绿）
        //     · 崩溃/异常退出（红）+ 旁边出现「查看崩溃日志」按钮
        //     · 已停止（灰）
        //
        //   ★ 怎么区分「崩溃」与「用户主动停止」：
        //     用户点「停止」时会写 stopRequestedAtMs，有效窗口 5 分钟
        //     （见 ServerConfig.USER_STOP_GRACE_MS —— 服务端存档要十几秒，
        //      窗口太短会把正常关服误报成崩溃）。
        //     所以：wasRunning=true 且不在宽限窗口内 ⇒ 真崩溃。
        // ★★★ 1.6.6 修「服务端明明在跑却一直显示已崩溃」：
        //
        //   原来 isRunning 只看 this.running（主进程内存里的 ServerRuntime 实例）。
        //   但 1.6.6 改成**子进程 exec 模式**后，JVM 跑在 :server 进程的子进程里，
        //   主进程根本不持有 runtime ⇒ this.running 恒为 null
        //   ⇒ isRunning 恒 false
        //   ⇒ wasRunning(true) + 未点停止 = **永远判成崩溃**。
        //
        //   现在改用三个**跨进程可见**的事实判断：
        //     ① 服务端目录里有没有新鲜的「运行中」标记（下详）
        //     ② 日志文件最近是否还在增长（MC 启动后每分钟都写）
        //     ③ 端口是否在监听（⚠ 需要权限，这里不用，只作最后兜底）
        final boolean isRunning = isServerAlive(cfg);
        final boolean crashed = !isRunning && cfg.wasRunning && !cfg.wasUserStopped();

        if (isRunning) {
            holder.status.setText(R.string.server_ui_running);
            holder.status.setTextColor(0xFF2E7D32); // 绿
        } else if (crashed) {
            holder.status.setText(R.string.server_ui_crashed);
            holder.status.setTextColor(0xFFC62828); // 红
        } else {
            holder.status.setText(R.string.server_ui_not_running);
            holder.status.setTextColor(0xFF757575); // 灰
        }

        // ★ 1.6.6：内网穿透地址常驻显示。
        //   数据来自 TunnelManager.runningAddresses()（只统计「运行中且有公网地址」的后端）。
        //   没有穿透时整行隐藏，不占版面。
        if (holder.tunnelAddr != null) {
            String addrText = null;
            try {
                final com.qcl.launcher.launcher.tunnel.TunnelManager tm =
                        com.qcl.launcher.launcher.tunnel.TunnelManager.get(holder.itemView.getContext());
                if (tm != null) {
                    final java.util.List<String> addrs = tm.runningAddresses();
                    if (addrs != null && !addrs.isEmpty()) {
                        final StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < addrs.size(); i++) {
                            if (i > 0) {
                                sb.append("\n");
                            }
                            sb.append("🌐 ").append(addrs.get(i));
                        }
                        addrText = sb.toString();
                    }
                }
            } catch (Throwable ignored) {
            }
            if (addrText != null && !addrText.isEmpty()) {
                holder.tunnelAddr.setText(addrText + "\n（点击复制）");
                holder.tunnelAddr.setVisibility(View.VISIBLE);
            } else {
                holder.tunnelAddr.setVisibility(View.GONE);
            }
        }

        // ★ 崩溃时显示「查看崩溃日志」按钮（不崩溃就隐藏，不占版面）
        if (holder.crashButton != null) {
            holder.crashButton.setVisibility(crashed ? View.VISIBLE : View.GONE);
            holder.crashButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (ServerListAdapter.this.crashListener != null) {
                        ServerListAdapter.this.crashListener.onViewCrashLog(cfg);
                    }
                }
            });
        }

        holder.itemView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (ServerListAdapter.this.clickListener != null) {
                    ServerListAdapter.this.clickListener.onItemClick(cfg);
                }
            }
        });
    }

    @Override
    public int getItemCount() {
        return this.items.size();
    }

    private static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private static int dp(Context ctx, int value) {
        return (int) (value * ctx.getResources().getDisplayMetrics().density + 0.5f);
    }

    /** 简单 ViewHolder，几个 TextView 都是我们自己 new 出来的。 */
    static final class Holder extends RecyclerView.ViewHolder {
        final TextView title;
        final TextView sub;
        final TextView status;
    final TextView tunnelAddr;
        /** ★ 1.6.6：崩溃时才显示。 */
        final TextView crashButton;
        /** ★ 1.6.9：卡片自定义背景图（无图时为 null）。 */
        final android.widget.ImageView bgImage;

        Holder(View itemView, TextView title, TextView sub, TextView status,
           TextView tunnelAddr, TextView crashButton,
           android.widget.ImageView bgImage) {
            super(itemView);
            this.title = title;
            this.sub = sub;
            this.status = status;
        this.tunnelAddr = tunnelAddr;
            this.crashButton = crashButton;
            this.bgImage = bgImage;
        }
    }

    /**
     * ★ 1.6.6：卡片背景（圆角实心 + 按下高亮）。
     *
     * <p>为什么不用 {@code android.R.drawable.list_selector_background}：
     * 那个 drawable <b>平时是透明的</b>，只有按下才显色 —— 卡片会透出主界面壁纸，
     * 文字看不清。这里自己画一个：
     * <ul>
     *   <li>默认态：圆角 + 半透明深/浅底色（按主题自动选）；</li>
     *   <li>按下态：同样圆角，颜色再深一点。</li>
     * </ul>
     *
     * <p>★ 底色用<b>半透明</b>（alpha 0xE6 ≈ 90%）而不是纯不透明：
     * QCL 的主界面有背景图，全不透明会很生硬；90% 既能保证文字清晰，
     * 又能透出一点背景质感。
     */
    /**
     * ★ 1.6.6：判断服务端**现在**是否还活着（跨进程）。
     *
     * <p>不能用「主进程有没有 runtime 对象」——子进程 exec 模式下主进程永远没有。
     * 这里用两个文件层面的事实：
     *
     * <ol>
     *   <li><b>运行标记文件</b> {@code .qcl-running}：启动时由 :server 进程写、
     *       退出时删除。存在 ⇒ 进程还活着。</li>
     *   <li><b>日志新鲜度</b>：{@code logs/latest.log} 或 {@code qcl-launch.log}
     *       在最近 {@link #ALIVE_WINDOW_MS} 内被改写过。MC 服务端每个 tick 都在跑，
     *       空闲时也会周期性输出（自动保存、心跳），这个窗口足够宽。</li>
     * </ol>
     *
     * <p>两者任一成立就算「在跑」。宁可少报一次崩溃，也不要天天误报 ——
     * 玩家看到红字「已崩溃」但端口明明连得上，比看不到状态更伤信任。
     */
    private static boolean isServerAlive(ServerConfig cfg) {
        if (cfg == null || cfg.getDir() == null) {
            return false;
        }
        final File dir = cfg.getDir();

        // ★★★ 1.6.6 修「输入 stop 关服后仍显示运行中」：
        //
        //   原实现把「日志最近 2 分钟被写过」也当成「在跑」。
        //   但 stop 之后服务端要存档再退出，最后一批日志写入离关服只有几秒 ——
        //   于是接下来 2 分钟里，卡片一直绿着写「运行中」。
        //   日志新鲜度只能说明「刚才跑过」，**说明不了「现在还在跑」**。
        //
        //   正确依据只有一个：运行标记文件。
        //     · 启动时 :server 进程写 .qcl-running
        //     · 进程退出（无论 stop 还是崩溃）时删除
        //   标记在 = 在跑；标记没了 = 已退出。
        //
        //   另外补一条：如果标记在、但进程其实已经死了（进程被系统杀，
        //   没来得及删标记），用「标记文件的写入时间」加一个很宽的兜底窗口
        //   （10 分钟）判定 —— 只用来清理僵尸标记，不参与「运行中」的日常判断。
        final File mark = new File(dir, RUNNING_MARK);
        try {
            if (!mark.isFile()) {
                return false;
            }
            // 标记在，但太旧（进程被杀没删掉）→ 视为已退出
            final long age = System.currentTimeMillis() - mark.lastModified();
            if (age > STALE_MARK_MS) {
                // 顺手清掉，避免下次误判
                //noinspection ResultOfMethodCallIgnored
                mark.delete();
                return false;
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 运行标记文件名（:server 进程启动时写、退出时删）。 */
    public static final String RUNNING_MARK = ".qcl-running";

    /**
     * 僵尸标记的兜底窗口：运行标记超过这个时间没被刷新，就认为进程已被杀。
     *
     * <p>取 10 分钟 —— 服务端启动 + 生成世界最慢也就几分钟，
     * 而正常运行时 :server 进程不会刷新这个文件（只在启动写一次），
     * 所以这个窗口只是用来清理「进程被杀、标记没删」的残留，
     * 不参与日常「运行中」判断。
     */
    private static final long STALE_MARK_MS = 10L * 60L * 1000L;

    /**
     * ★ 1.6.9：按 {@code cfg.cardAlpha} 生成底色 drawable。
     *
     * <p>为什么只做底色、图片另外用 View 叠：
     * 用 {@code LayerDrawable} 把图片塞进 background 时，
     * 圆角裁剪要额外套一层 mask，坑很多（mask 会盖住图、LayerDrawable 的
     * setLayerInset 在部分 ROM 上不生效）。改用
     * 「FrameLayout 里放一个背景 ImageView + clipToOutline」最稳，
     * 圆角由 outline provider 统一裁。
     *
     * @param alpha 0 = 保持默认（等价于原 makeCardBackground），
     *              1..255 = 用主题底色套这个不透明度
     */
    private static android.graphics.drawable.Drawable makeCardBackground(Context ctx, int alpha) {
        if (alpha <= 0) {
            return makeCardBackground(ctx);
        }
        final boolean dark = isDarkTheme(ctx);
        int base = resolveColor(ctx, dark, R.color.qcl_nav_panel_bg,
                dark ? 0xB3171C22 : 0xB3EDEDED);
        base = (base & 0x00FFFFFF) | ((alpha & 0xFF) << 24);

        final android.graphics.drawable.GradientDrawable dNormal =
                new android.graphics.drawable.GradientDrawable();
        dNormal.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        dNormal.setCornerRadius(dp(ctx, 10));
        dNormal.setColor(base);

        final android.graphics.drawable.StateListDrawable sl =
                new android.graphics.drawable.StateListDrawable();
        // 按下时稍微加深，保留点击反馈
        final android.graphics.drawable.GradientDrawable dPressed =
                new android.graphics.drawable.GradientDrawable();
        dPressed.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        dPressed.setCornerRadius(dp(ctx, 10));
        dPressed.setColor((base & 0x00FFFFFF)
                | ((Math.min(255, alpha + 40) & 0xFF) << 24));
        sl.addState(new int[]{android.R.attr.state_pressed}, dPressed);
        sl.addState(new int[]{}, dNormal);
        return sl;
    }

    private static android.graphics.drawable.Drawable makeCardBackground(Context ctx) {
        final boolean dark = isDarkTheme(ctx);

        // ★ 1.6.6 UI 统一：底色改用全站同一套主题色 @color/qcl_nav_panel_bg
        //   （日间 #B3EDEDED / 夜间 #B3171C22，按下态各有一档）。
        //
        //   原来这里硬编码 0xE62A2A2E / 0xE6FFFFFF —— 那是一套**独立于全站**的
        //   灰色，既不跟昼夜色板同源，也比「多人联机」「账号卡片」「版本行」
        //   的底板更实（alpha 0xE6 vs 0xB3）。同一个列表里两种灰并排，
        //   视觉上就是「这块像塑料做的」。
        //
        //   视图从资源里取色，夜间模式由 values-night 自动切换，和 qcl_nav_panel_card
        //   那条 selector 完全等价（圆角半径也对齐成 10dp）。
        final int normal = resolveColor(ctx, dark, R.color.qcl_nav_panel_bg,
                dark ? 0xB3171C22 : 0xB3EDEDED);
        final int pressed = resolveColor(ctx, dark, R.color.qcl_nav_panel_bg_pressed,
                dark ? 0xCC0B0E12 : 0xCCD8D8D8);

        final android.graphics.drawable.GradientDrawable dNormal =
                new android.graphics.drawable.GradientDrawable();
        dNormal.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        dNormal.setCornerRadius(dp(ctx, 10));
        dNormal.setColor(normal);

        final android.graphics.drawable.GradientDrawable dPressed =
                new android.graphics.drawable.GradientDrawable();
        dPressed.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        dPressed.setCornerRadius(dp(ctx, 10));
        dPressed.setColor(pressed);

        final android.graphics.drawable.StateListDrawable sl =
                new android.graphics.drawable.StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_pressed}, dPressed);
        sl.addState(new int[]{}, dNormal);
        return sl;
    }


    /**
     * ★ 1.6.6：从资源取颜色，取不到就用兜底值。
     *
     * <p>直接用 {@code ContextCompat.getColor} 会在资源缺失时抛异常；
     * 这里要的是「无论如何都能画出一块底板」，所以包一层 try/catch。
     */
    private static int resolveColor(Context ctx, boolean dark, int resId, int fallback) {
        try {
            return androidx.core.content.ContextCompat.getColor(ctx, resId);
        } catch (Throwable ignored) {
            return fallback;
        }
    }
    /**
     * ★ 1.6.6：判断当前是深色还是浅色主题 —— **与 QCL 自己的判定完全一致**。
     *
     * <p>照 {@code LastLaunchLogDialog.isDarkTheme()} 的实现：
     * 读主题的 {@code android.R.attr.colorBackground}，算相对亮度（0~1），
     * {@code < 0.5} 视为深色；取不到就按 {@code colorForeground} 反推；
     * 都取不到按深色（QCL 默认主题是深色）。
     *
     * <p>★ 为什么不能用 {@code uiMode & UI_MODE_NIGHT_MASK}（以及为什么不用
     * {@code windowBackground} 自己算）：QCL 的昼夜是**自己在设置里实现的**
     * （appearance 的开关 + 「按现实时间自动切」），**不走系统 uiMode**。
     * 用系统标志或 windowBackground 都会在「自动昼夜」模式下判错 ——
     * 那正是玩家会看到的「底图和设置里的主题不一致」。
     */
    static boolean isDarkTheme(Context ctx) {
        try {
            final android.util.TypedValue tv = new android.util.TypedValue();
            if (ctx.getTheme().resolveAttribute(android.R.attr.colorBackground, tv, true)) {
                final int c = tv.data;
                if (c != 0) {
                    return luminance(c) < 0.5f;
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            final android.util.TypedValue tv2 = new android.util.TypedValue();
            if (ctx.getTheme().resolveAttribute(android.R.attr.colorForeground, tv2, true)) {
                final int c2 = tv2.data;
                if (c2 != 0) {
                    return luminance(c2) > 0.5f;   // 前景亮 ⇒ 深色主题
                }
            }
        } catch (Throwable ignored) {
        }
        return true;
    }

    /** 相对亮度（0~1），公式与 QCL 的 luminance 一致。 */
    private static float luminance(int color) {
        final float r = ((color >> 16) & 0xFF) / 255f;
        final float g = ((color >> 8) & 0xFF) / 255f;
        final float b = (color & 0xFF) / 255f;
        return 0.299f * r + 0.587f * g + 0.114f * b;
    }
}
