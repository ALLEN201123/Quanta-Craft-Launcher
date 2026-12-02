package com.qcl.launcher.launcher.server;

import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * ★ 1.6.6：【跨进程停止请求通道】。
 *
 * <h2>为什么需要它</h2>
 * 服务端跑在 {@code :server} 子进程里（Android 一个进程只能启一次 JVM，详见
 * {@code ServerHostActivity} 的注释）。但玩家点「停止」是在<b>主进程</b>的
 * {@code ServerUI} 里 —— 主进程拿不到子进程的 stdin 管道，没法直接写 {@code stop}。
 *
 * <h2>怎么做</h2>
 * 用文件当「信号」：
 * <ol>
 *   <li>主进程写 {@code <serverDir>/.qcl-stop-request}（内容为时间戳）</li>
 *   <li>子进程里的 {@code ServerRuntime} 自己轮询该文件；
 *       看到新请求就往它持有的 stdin 管道写 {@code stop}</li>
 *   <li>子进程写回 {@code <serverDir>/.qcl-stop-result} 告诉主进程结果</li>
 * </ol>
 *
 * <h2>★ 为什么不用广播 / AIDL / Messenger</h2>
 * 那三样都要在 Manifest 里声明 receiver/service、或者写 AIDL 接口，
 * 对一个「就为了传一个 stop」的需求来说过重；而且 QCL 的其它跨进程
 * 需求（{@code :jarlaunch}）也是「各进程自己管自己」，没有既有通道可复用。
 * 文件轮询在这里足够：延迟上限就是一个轮询周期（500ms），玩家感知不到。
 *
 * <h2>★ 为什么文件放在 serverDir 里而不是全局目录</h2>
 * 两个进程都能访问的位置有很多（{@code getExternalFilesDir}、{@code getCacheDir}），
 * 但放在 serverDir 里有额外好处：<b>一个目录对应一个服务端</b>，
 * 天然不会串味；玩家把目录拷走后也不会留下孤儿信号文件。
 */
public final class ServerStopSignal {

    private static final String TAG = "QCL-StopSignal";

    /** 主进程写入：请求停止。 */
    public static final String REQUEST_FILE = ".qcl-stop-request";
    /** 子进程写入：停止结果（ok / failed:xxx）。 */
    public static final String RESULT_FILE = ".qcl-stop-result";

    private ServerStopSignal() {
    }

    /**
     * 主进程调用：发出停止请求。
     *
     * @return 是否写入成功（落盘失败时返回 false，调用方应提示玩家去控制台手动 stop）
     */
    public static boolean request(File serverDir) {
        if (serverDir == null) {
            return false;
        }
        if (!serverDir.isDirectory() && !serverDir.mkdirs()) {
            return false;
        }
        // 先清掉上次的结果，避免子进程还没响应就误读到旧结果
        final File result = new File(serverDir, RESULT_FILE);
        if (result.isFile()) {
            //noinspection ResultOfMethodCallIgnored
            result.delete();
        }
        OutputStream out = null;
        try {
            out = new FileOutputStream(new File(serverDir, REQUEST_FILE));
            out.write(String.valueOf(System.currentTimeMillis()).getBytes("UTF-8"));
            out.flush();
            Log.i(TAG, "已写入停止请求: " + serverDir);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "写停止请求失败: " + t);
            return false;
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    /**
     * 子进程调用：检查有没有新的停止请求，有就消费掉。
     *
     * <p>★ 「消费」= 删掉请求文件。这样同一个请求不会被处理两次
     * （轮询周期 500ms，不删的话一次点击会被当成很多次）。
     *
     * @return true = 有一个待处理的停止请求（且已被消费）
     */
    public static boolean consumeRequest(File serverDir) {
        if (serverDir == null) {
            return false;
        }
        final File req = new File(serverDir, REQUEST_FILE);
        if (!req.isFile()) {
            return false;
        }
        final boolean deleted = req.delete();
        Log.i(TAG, "消费停止请求（删除=" + deleted + "）");
        return true;
    }

    /** 子进程调用：报告停止结果。 */
    public static void reportResult(File serverDir, boolean ok, String detail) {
        if (serverDir == null || !serverDir.isDirectory()) {
            return;
        }
        OutputStream out = null;
        try {
            out = new FileOutputStream(new File(serverDir, RESULT_FILE));
            final String text = (ok ? "ok" : "failed") + ":" + (detail == null ? "" : detail);
            out.write(text.getBytes("UTF-8"));
            out.flush();
        } catch (Throwable t) {
            Log.w(TAG, "写停止结果失败: " + t);
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    /**
     * 主进程调用：读停止结果（子进程写完才有）。
     *
     * @return null = 还没结果；否则 "ok" / "failed:原因"
     */
    public static String readResult(File serverDir) {
        if (serverDir == null) {
            return null;
        }
        final File f = new File(serverDir, RESULT_FILE);
        if (!f.isFile()) {
            return null;
        }
        try {
            final byte[] buf = new byte[(int) Math.min(f.length(), 4096)];
            final java.io.FileInputStream in = new java.io.FileInputStream(f);
            try {
                final int n = in.read(buf);
                return n > 0 ? new String(buf, 0, n, "UTF-8") : "";
            } finally {
                in.close();
            }
        } catch (Throwable t) {
            return null;
        }
    }

    /** 清理残留信号文件（服务端正常退出时调用）。 */
    public static void clear(File serverDir) {
        if (serverDir == null) {
            return;
        }
        //noinspection ResultOfMethodCallIgnored
        new File(serverDir, REQUEST_FILE).delete();
        //noinspection ResultOfMethodCallIgnored
        new File(serverDir, RESULT_FILE).delete();
    }
}
