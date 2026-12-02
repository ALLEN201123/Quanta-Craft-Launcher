package com.qcl.launcher.launcher.uis.server;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.qcl.launcher.launcher.server.ServerConfig;
import com.qcl.launcher.launcher.tunnel.TunnelBackend;
import com.qcl.launcher.launcher.tunnel.TunnelManager;
import com.qcl.launcher.launcher.tunnel.TunnelProfile;
import com.qcl.launcher.launcher.tunnel.TunnelResult;
import com.qcl.launcher.utils.convert.ConvertUtils;

import java.util.List;

/**
 * ★ 1.6.6：内网穿透对话框。
 *
 * <p><b>为什么要有这个类</b>：{@code launcher/tunnel/} 下 13 个后端
 * （STUN 打洞 / bore / 自建 frps / 樱花 frp / 魅 frp / EasyTier）
 * 全部实现完毕，{@link TunnelManager} 的调度也写好了，
 * 但<b>没有任何界面能点到它们</b> —— 公告里承诺的「5 种穿透」点不出来，
 * 就是这个断链。这里补上入口。
 *
 * <p><b>字段映射照 {@link TunnelProfile} 的真实字段</b>：
 * 不同后端用的字段完全不同（bore 用 boreServer/boreRemotePort，
 * 樱花用 sakuraToken/sakuraTunnelId），所以按后端 id 分别建表单。
 */
final class ServerTunnelDialog {

    private ServerTunnelDialog() {
    }

    /**
     * 弹出穿透选择与配置。
     *
     * @param ctx 上下文
     * @param cfg 当前服务端配置（用来取默认端口）
     */
    static void show(final Context ctx, final ServerConfig cfg) {
        show(ctx, cfg, null);
    }

    static void show(final Context ctx, final ServerConfig cfg, final Runnable onChanged) {
        final TunnelManager manager;
        try {
            manager = TunnelManager.get(ctx);
        } catch (Throwable t) {
            Toast.makeText(ctx, "穿透模块不可用：" + t.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        if (manager == null) {
            Toast.makeText(ctx, "穿透模块不可用", Toast.LENGTH_SHORT).show();
            return;
        }
        final List<TunnelBackend> list = manager.all();
        if (list == null || list.isEmpty()) {
            Toast.makeText(ctx, "没有可用的穿透方式", Toast.LENGTH_SHORT).show();
            return;
        }

        // ---- 第一层：选后端 ----
        final String[] names = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            final TunnelBackend b = list.get(i);
            final StringBuilder sb = new StringBuilder();
            sb.append(b.getDisplayName());
            if (b.isNeedsAccount()) {
                sb.append("（需账号）");
            }
            if (b.isAgeRestricted()) {
                sb.append("（需实名·18+）");
            }
            if (b.getState() != null && b.getState().isRunning()) {
                sb.append(" · 运行中");
            }
            names[i] = sb.toString();
        }

        new AlertDialog.Builder(ctx)
                .setTitle("内网穿透")
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        showConfig(ctx, cfg, manager, list.get(which), onChanged);
                    }
                })
                .setNegativeButton("取消", null)
                .setNeutralButton("全部停止", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        manager.stopAll();
                        Toast.makeText(ctx, "已停止所有穿透", Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    /** 第二层：按后端 id 建对应表单。 */
    private static void showConfig(final Context ctx, final ServerConfig cfg,
                                   final TunnelManager manager, final TunnelBackend backend,
                                   final Runnable onChanged) {
        final int dp = ConvertUtils.dip2px(ctx, 1);
        final String bid = backend.getId() == null ? "" : backend.getId().toLowerCase();

        final LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        final int pad = 16 * dp;
        box.setPadding(pad, pad, pad, pad / 2);

        final TextView desc = new TextView(ctx);
        desc.setTextSize(12);
        desc.setText(buildHint(backend));
        desc.setPadding(0, 0, 0, 10 * dp);
        box.addView(desc);

        final int defPort = cfg == null ? 25565 : cfg.port;

        // 所有后端都要的本地端口
        final EditText etLocalPort = addField(ctx, box, "本地端口", dp,
                String.valueOf(defPort));

        // 按后端类型建各自字段
        EditText etFrpServer = null, etFrpToken = null, etFrpRemote = null;
        EditText etSakuraToken = null, etSakuraId = null;
        EditText etMeFrpToken = null, etMeFrpId = null;
        EditText etBoreServer = null, etBoreRemote = null;
        EditText etEtNet = null, etEtSecret = null;

        if (bid.contains("frp") && !bid.contains("sakura") && !bid.contains("mefrp")) {
            // 自建 frps
            etFrpServer = addField(ctx, box, "frps 地址（域名或 IP）", dp, "");
            etFrpToken = addField(ctx, box, "frps token", dp, "");
            etFrpRemote = addField(ctx, box, "远程端口", dp, "");
        } else if (bid.contains("sakura")) {
            etSakuraToken = addField(ctx, box, "SakuraFrp Token", dp, "");
            etSakuraId = addField(ctx, box, "隧道 ID", dp, "");
        } else if (bid.contains("mefrp")) {
            etMeFrpToken = addField(ctx, box, "MeFrp Token", dp, "");
            etMeFrpId = addField(ctx, box, "隧道 ID", dp, "");
        } else if (bid.contains("bore")) {
            etBoreServer = addField(ctx, box, "bore 服务器（默认 bore.pub）", dp, "bore.pub");
            etBoreRemote = addField(ctx, box, "远程端口（留空自动分配）", dp, "");
        } else if (bid.contains("easy") || bid.contains("tier")) {
            etEtNet = addField(ctx, box, "网络名称", dp, "");
            etEtSecret = addField(ctx, box, "网络密码", dp, "");
        }
        // STUN 不需要额外字段

        final ScrollView scroll = new ScrollView(ctx);
        scroll.addView(box);

        final EditText fFrpServer = etFrpServer, fFrpToken = etFrpToken, fFrpRemote = etFrpRemote;
        final EditText fSakuraToken = etSakuraToken, fSakuraId = etSakuraId;
        final EditText fMeFrpToken = etMeFrpToken, fMeFrpId = etMeFrpId;
        final EditText fBoreServer = etBoreServer, fBoreRemote = etBoreRemote;
        final EditText fEtNet = etEtNet, fEtSecret = etEtSecret;

        new AlertDialog.Builder(ctx)
                .setTitle(backend.getDisplayName())
                .setView(scroll)
                .setPositiveButton("启动", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        // ★ 字段映射严格照 TunnelProfile 的真实字段名
                        final TunnelProfile p = new TunnelProfile();
                        p.localPort = parseInt(safeText(etLocalPort), defPort);

                        if (fFrpServer != null) {
                            p.frpServerAddr = safeText(fFrpServer);
                        }
                        if (fFrpToken != null) {
                            p.frpToken = safeText(fFrpToken);
                        }
                        if (fFrpRemote != null) {
                            p.frpRemotePort = parseInt(safeText(fFrpRemote), 0);
                        }
                        if (fSakuraToken != null) {
                            p.sakuraToken = safeText(fSakuraToken);
                        }
                        if (fSakuraId != null) {
                            p.sakuraTunnelId = safeText(fSakuraId);
                        }
                        if (fMeFrpToken != null) {
                            p.mefrpToken = safeText(fMeFrpToken);
                        }
                        if (fMeFrpId != null) {
                            p.mefrpTunnelId = safeText(fMeFrpId);
                        }
                        if (fBoreServer != null && !safeText(fBoreServer).isEmpty()) {
                            p.boreServer = safeText(fBoreServer);
                        }
                        if (fBoreRemote != null) {
                            p.boreRemotePort = parseInt(safeText(fBoreRemote), 0);
                        }
                        if (fEtNet != null) {
                            p.easyTierNetworkName = safeText(fEtNet);
                        }
                        if (fEtSecret != null) {
                            p.easyTierNetworkSecret = safeText(fEtSecret);
                        }

                        Toast.makeText(ctx, "正在启动…（日志见控制台）",
                                Toast.LENGTH_SHORT).show();
                        // ★ start 必须在后台线程：内部可能下载 frpc 引擎、发同步 HTTP
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                final TunnelResult r;
                                try {
                                    r = manager.start(backend.getId(), p);
                                } catch (Throwable t) {
                                    toastOnUi(ctx, "启动异常：" + t);
                                    return;
                                }
                                final String msg;
                                if (r == null) {
                                    msg = "启动失败（无返回）";
                                } else if (r.ok) {
                                    msg = "已启动：" + (r.publicAddress == null ? "" : r.publicAddress);
                                } else {
                                    msg = "启动失败：" + (r.error == null ? "未知原因" : r.error);
                                }
                                toastOnUi(ctx, msg);
                                // ★ 1.6.6：通知界面刷新 —— 卡片上的穿透地址行要有内容了
                                if (onChanged != null) {
                                    if (ctx instanceof android.app.Activity) {
                                        ((android.app.Activity) ctx).runOnUiThread(onChanged);
                                    } else {
                                        onChanged.run();
                                    }
                                }
                            }
                        }, "qcl-tunnel-start").start();
                    }
                })
                .setNegativeButton("取消", null)
                .setNeutralButton("停止", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        manager.stop(backend.getId());
                        Toast.makeText(ctx, "已停止", Toast.LENGTH_SHORT).show();
                        if (onChanged != null) {
                            onChanged.run();
                        }
                    }
                })
                .show();
    }

    private static void toastOnUi(final Context ctx, final String msg) {
        if (ctx instanceof android.app.Activity) {
            ((android.app.Activity) ctx).runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show();
                }
            });
        }
    }

    private static String buildHint(TunnelBackend b) {
        final StringBuilder sb = new StringBuilder();
        if (b.isAgeRestricted()) {
            sb.append("⚠ 该服务要求实名认证且年满 18 周岁（服务方规定）。\n\n");
        }
        if (b.isNeedsAccount()) {
            sb.append("需要先在服务商注册并取得 Token。\n\n");
        }
        final String id = b.getId() == null ? "" : b.getId().toLowerCase();
        if (id.contains("stun")) {
            sb.append("STUN 打洞不需要账号，但对称型 NAT 打不通（部分移动/联通 4G 常见）。\n");
        } else if (id.contains("bore")) {
            sb.append("bore 用公共免费实例，不需要账号，但带宽与他人共享。\n");
        } else if (id.contains("easy") || id.contains("tier")) {
            sb.append("EasyTier 组虚拟局域网，适合固定小圈子。\n");
        }
        return sb.toString();
    }

    private static EditText addField(Context ctx, LinearLayout box, String label,
                                     int dp, String def) {
        final TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextSize(12);
        tv.setPadding(0, 8 * dp, 0, 2 * dp);
        box.addView(tv);

        final EditText et = new EditText(ctx);
        et.setText(def);
        et.setTextSize(13);
        et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        et.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(et);
        return et;
    }

    private static String safeText(EditText et) {
        return et == null || et.getText() == null ? "" : et.getText().toString().trim();
    }

    private static int parseInt(String s, int def) {
        if (s == null || s.isEmpty()) {
            return def;
        }
        try {
            return Integer.parseInt(s);
        } catch (Throwable t) {
            return def;
        }
    }
}
