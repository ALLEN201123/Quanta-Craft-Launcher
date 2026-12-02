package com.qcl.launcher.launcher.tunnel;

import android.content.Context;
import android.util.Log;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ★★★★★ 1.6.6：【内网穿透总调度】。
 *
 * <h2>为什么需要它</h2>
 * 有 5 种穿透方式，玩家不该被迫理解它们的技术差异。这个类负责：
 * <ol>
 *   <li>按 id 找到后端；</li>
 *   <li>管理「通道」—— 同一通道内互斥，不同通道可以并存；</li>
 *   <li>把状态变化通知给界面。</li>
 * </ol>
 *
 * <h2>★ 通道设计（关键，别简化成一个"当前后端"）</h2>
 * <pre>
 *   通道 frp  ─┬─ FrpBackend（自建）      ┐
 *              ├─ SakuraFrpBackend（樱花）├─ 三者共用 frpc 单进程 → 互斥
 *              └─ MeFrpBackend（魅frp）    ┘
 *   通道 stun ─── StunTunnelBackend        （应用内 socket，不占进程）
 *   通道 bore ─── BoreBackend              （应用内 socket）
 * </pre>
 * 「STUN 一开就把 frp 关掉」是错的 —— 玩家可能同时想给熟人开 bore、
 * 给外网开 STUN。只有在<b>同一通道</b>内启动新后端时才停掉旧的。
 *
 * <h2>★ 年龄限制</h2>
 * {@link TunnelBackend#isAgeRestricted()} 为 true 的后端（樱花 / 魅frp）
 * 必须先让玩家确认已满 18。本类不替界面做这个确认 —— 因为确认要弹窗，
 * 属于 UI 职责；这里只在 {@link #start} 时再兜一道，防止界面漏判。
 */
public final class TunnelManager {

    private static final String TAG = "QCL-TunnelMgr";

    private static TunnelManager instance;

    private final Context context;
    private final Map<String, TunnelBackend> backends = new LinkedHashMap<>();
    private final Map<String, String> laneOwner = new LinkedHashMap<>();
    private final FrpcEngineInstaller engineInstaller;
    private final FrpcProcessManager frpcManager;

    private volatile StateListener stateListener;
    private volatile boolean ageConfirmed = false;

    /** 状态变化通知。 */
    public interface StateListener {
        /**
         * @param backendId 哪个后端变了
         * @param state     新状态
         */
        void onStateChanged(String backendId, TunnelState state);
    }

    private TunnelManager(Context context) {
        this.context = context.getApplicationContext();
        this.engineInstaller = new FrpcEngineInstaller(this.context);
        this.frpcManager = new FrpcProcessManager(this.context);

        // 注册所有后端
        register(new StunTunnelBackend(this.context));      // 零门槛，排第一
        register(new BoreBackend(this.context));            // 零门槛
        register(new FrpBackend(this.context, this.engineInstaller, this.frpcManager));
        register(new SakuraFrpBackend(this.context, this.engineInstaller, this.frpcManager));
        register(new MeFrpBackend(this.context, this.engineInstaller, this.frpcManager));
    }

    public static synchronized TunnelManager get(Context context) {
        if (instance == null) {
            instance = new TunnelManager(context);
        }
        return instance;
    }

    private void register(TunnelBackend b) {
        this.backends.put(b.getId(), b);
    }

    /** 所有后端（按注册顺序：免账号的在前）。 */
    public List<TunnelBackend> all() {
        return new ArrayList<>(this.backends.values());
    }

    /** 只列不需要账号的（给未成年玩家的推荐列表）。 */
    public List<TunnelBackend> noAccountOnes() {
        final List<TunnelBackend> out = new ArrayList<>();
        for (TunnelBackend b : this.backends.values()) {
            if (!b.isNeedsAccount()) {
                out.add(b);
            }
        }
        return out;
    }

    /** 只列需要 18+ 的（界面上要显著标注）。 */
    public List<TunnelBackend> ageRestrictedOnes() {
        final List<TunnelBackend> out = new ArrayList<>();
        for (TunnelBackend b : this.backends.values()) {
            if (b.isAgeRestricted()) {
                out.add(b);
            }
        }
        return out;
    }

    public TunnelBackend get(String id) {
        return this.backends.get(id);
    }

    public void setStateListener(StateListener l) {
        this.stateListener = l;
    }

    /** 玩家已确认年满 18（界面弹过确认框后调用）。 */
    public void setAgeConfirmed(boolean confirmed) {
        this.ageConfirmed = confirmed;
    }

    public boolean isAgeConfirmed() {
        return this.ageConfirmed;
    }

    /** frpc 引擎是否已就绪（界面用来决定要不要显示"正在下载引擎"）。 */
    public boolean isFrpcEngineReady() {
        return this.engineInstaller.isInstalled();
    }

    /**
     * 启动某条隧道。
     *
     * <p>★ 必须后台线程调用（会下载引擎、发 HTTP 请求）。
     *
     * @return 结果；失败时带人话原因
     */
    public TunnelResult start(String backendId, TunnelProfile profile) {
        final TunnelBackend b = this.backends.get(backendId);
        if (b == null) {
            return TunnelResult.failure("未知的穿透方式：" + backendId);
        }

        // ★ 年龄限制兜底检查（界面应该已经确认过，这里防漏）
        if (b.isAgeRestricted() && !this.ageConfirmed) {
            final String err = b.getDisplayName()
                    + " 要求实名认证且年满 18 周岁。\n"
                    + "未满 18 岁请改用「STUN 打洞」或「bore」—— 它们不需要账号。";
            Log.w(TAG, "拒绝启动 " + backendId + "：未确认年龄");
            return TunnelResult.failure(err);
        }

        // ★ 同通道内互斥：先停掉同通道的其它后端
        final String lane = b.getLane();
        final String owner = this.laneOwner.get(lane);
        if (owner != null && !owner.equals(backendId)) {
            final TunnelBackend old = this.backends.get(owner);
            if (old != null) {
                Log.i(TAG, "通道 " + lane + " 已被 " + owner
                        + " 占用，先停掉它再启动 " + backendId);
                try {
                    old.stop();
                } catch (Throwable t) {
                    Log.w(TAG, "停旧后端失败: " + t);
                }
                notifyState(owner, old.getState());
            }
        }

        // 挂日志 → 把状态变化转给界面
        b.attachLog(new TunnelBackend.TunnelLogListener() {
            @Override
            public void onLog(String line) {
                Log.i(TAG, "[" + backendId + "] " + line);
            }
        });

        final TunnelResult r = b.start(profile);
        if (r.ok) {
            this.laneOwner.put(lane, backendId);
        }
        notifyState(backendId, b.getState());
        return r;
    }

    /** 停止某条隧道。 */
    public void stop(String backendId) {
        final TunnelBackend b = this.backends.get(backendId);
        if (b == null) {
            return;
        }
        try {
            b.stop();
        } catch (Throwable t) {
            Log.w(TAG, "停止失败: " + t);
        }
        final String lane = b.getLane();
        if (backendId.equals(this.laneOwner.get(lane))) {
            this.laneOwner.remove(lane);
        }
        notifyState(backendId, b.getState());
    }

    /** 停掉所有隧道（退出发电机组时用）。 */
    public void stopAll() {
        for (TunnelBackend b : this.backends.values()) {
            try {
                if (b.getState().isRunning() || b.getState().isBusy()) {
                    b.stop();
                }
            } catch (Throwable ignored) {
            }
        }
        this.laneOwner.clear();
        try {
            this.frpcManager.stop();
        } catch (Throwable ignored) {
        }
    }

    /** 有没有任何隧道在跑。 */
    public boolean anyRunning() {
        for (TunnelBackend b : this.backends.values()) {
            if (b.getState().isRunning()) {
                return true;
            }
        }
        return false;
    }

    /** 当前在跑的公网地址（可能多条）。 */
    public List<String> runningAddresses() {
        final List<String> out = new ArrayList<>();
        for (TunnelBackend b : this.backends.values()) {
            final TunnelState s = b.getState();
            if (s.isRunning() && s.publicAddress != null) {
                out.add(b.getDisplayName() + "：" + s.publicAddress);
            }
        }
        return out;
    }

    private void notifyState(String id, TunnelState s) {
        final StateListener l = this.stateListener;
        if (l != null) {
            try {
                l.onStateChanged(id, s);
            } catch (Throwable t) {
                Log.w(TAG, "通知状态失败: " + t);
            }
        }
    }
}
