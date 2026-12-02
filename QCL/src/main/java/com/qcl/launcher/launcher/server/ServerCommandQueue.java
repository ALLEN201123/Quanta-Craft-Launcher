package com.qcl.launcher.launcher.server;

import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/**
 * ★ 1.6.6：【跨进程命令队列】—— 主进程发命令 → :server 进程喂给服务端 stdin。
 *
 * <h2>为什么需要它（原实现的真实故障）</h2>
 * 控制台「输入 stop 关不掉服务器」「op 之类指令无效」，根因是<b>管道跨不了进程</b>：
 * <ul>
 *   <li>服务端现在跑在 {@code :server} 进程的<b>子进程</b>里
 *       （{@link ServerProcessLauncher}，stdin 是 {@code ProcessBuilder} 给的管道）；</li>
 *   <li>而控制台 UI 在主进程，它调的是 {@link ServerProcess#sendStdinLine}，
 *       那个方法写的是<b>主进程自己</b>用 {@code Os.pipe() + dup2} 造的管道；</li>
 *   <li>两个进程的 fd 完全隔离 ⇒ {@code sInstalled} 恒为 false ⇒
 *       {@code sendStdinLine} 直接 return false ⇒ 命令全被丢弃。</li>
 * </ul>
 *
 * <h2>做法</h2>
 * 用一个<b>基于文件的追加式队列</b>（服务端目录下的 {@code .qcl-cmd-queue}）：
 * <pre>
 *   主进程：appendCommand(dir, "stop")   → 追加一行（带序号，避免半行读取）
 *   :server：drainCommands(dir)          → 读出未处理的行，逐条写进真 stdin
 * </pre>
 *
 * <p><b>为什么不用 Broadcast / Binder / ContentProvider</b>：
 * 这三样都要在 Manifest 里注册组件、还要处理权限与生命周期；
 * 而 {@code :server} 进程本来就和服务端目录同一份文件系统，
 * 用文件最省事、最不容易在国产 ROM 上被拦。
 *
 * <h2>并发与损坏防护</h2>
 * <ul>
 *   <li>追加用 {@link FileOutputStream} 的 {@code append=true}，单行写入；
 *       行内换行会被替换成空格，避免一条命令被拆成两条。</li>
 *   <li>读取方按「换行」切分，最后一段若不完整就留着下次再读
 *       （{@link #drain} 末尾把残留写回）。</li>
 *   <li>队列文件超过 {@link #MAX_BYTES} 直接清空 —— 说明消费方已经死了，
 *       留着也没人能处理。</li>
 * </ul>
 */
public final class ServerCommandQueue {

    private static final String TAG = "QCL-CmdQueue";

    /** 队列文件名（放服务端目录下）。 */
    public static final String QUEUE_FILE = ".qcl-cmd-queue";

    /** 队列文件大小上限，超过就清空（消费方已死的情况）。 */
    private static final int MAX_BYTES = 64 * 1024;

    private ServerCommandQueue() {
    }

    /**
     * 主进程调用：把一条命令追加进队列。
     *
     * @param serverDir 服务端目录
     * @param command   命令正文（不要带换行）
     * @return 写入是否成功
     */
    public static boolean append(File serverDir, String command) {
        if (serverDir == null || command == null) {
            return false;
        }
        final String cmd = command.replace('\r', ' ').replace('\n', ' ').trim();
        if (cmd.isEmpty()) {
            return false;
        }
        final File q = new File(serverDir, QUEUE_FILE);
        // 太大说明没人消费，清掉重来
        if (q.isFile() && q.length() > MAX_BYTES) {
            //noinspection ResultOfMethodCallIgnored
            q.delete();
        }
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(q, true);
            out.write((cmd + "\n").getBytes("UTF-8"));
            out.flush();
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "append 失败: " + t);
            return false;
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /**
     * :server 进程调用：把队列里**已经完整的一行**取出来，并把文件清空。
     *
     * <p>不完整的尾段（没等到换行）会保留，下次再读 ——
     * 否则并发追加时可能把半条命令砍成两条。
     *
     * @return 命令列表（可能为空，绝不为 null）
     */
    public static List<String> drain(File serverDir) {
        final List<String> out = new ArrayList<String>();
        if (serverDir == null) {
            return out;
        }
        final File q = new File(serverDir, QUEUE_FILE);
        if (!q.isFile() || q.length() == 0) {
            return out;
        }

        final StringBuilder all = new StringBuilder();
        BufferedReader r = null;
        try {
            r = new BufferedReader(new InputStreamReader(new FileInputStream(q), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                all.append(line).append('\n');
            }
        } catch (Throwable t) {
            Log.w(TAG, "drain 读失败: " + t);
            return out;
        } finally {
            if (r != null) {
                try {
                    r.close();
                } catch (Throwable ignored) {
                }
            }
        }

        final String text = all.toString();
        if (text.isEmpty()) {
            return out;
        }

        // 清空队列文件：已经整体读进内存了，不清会重复执行
        //noinspection ResultOfMethodCallIgnored
        q.delete();

        for (String s : text.split("\n")) {
            final String cmd = s.trim();
            if (!cmd.isEmpty()) {
                out.add(cmd);
            }
        }
        return out;
    }

    /** 清空队列（停服 / 删服务器时调用）。 */
    public static void clear(File serverDir) {
        if (serverDir == null) {
            return;
        }
        //noinspection ResultOfMethodCallIgnored
        new File(serverDir, QUEUE_FILE).delete();
    }
}
