<p align="center">
  <img src="https://cdn.jsdelivr.net/gh/ALLEN201123/Quanta-Craft-Launcher@1.5.0/icon.png" width="160" alt="QCL 图标"/>
</p>

# QCL · Quanta Craft Launcher

> **支持下载所有考古社区已归档远古版本，并支持到最新的 26.x。**

**Quanta Craft Launcher (QCL, 量子方块启动器)** is an Android launcher for Minecraft: Java Edition.
Since 1.1.1 the launch / render / input / Java-runtime pipeline is **self-built**, with
[FoldCraftLauncher (FCL)](https://github.com/FCL-Team/FoldCraftLauncher) as the reference;
versions 1.1.0 and earlier were based on [HMCL-PE](https://github.com/Tungs-HMCL/HMCL-PE).
Maintainer: **Rod123456** (bilibili UID 550905358).

**English summary:** QCL focuses on *ancient* Minecraft versions (pre-classic / classic / indev / infdev /
alpha / beta / RC) — **the only Android launcher that currently supports downloading every *archived* ancient
version** (258 archived builds; builds the community never archived are not downloadable). Each archived build
is installed with its dependencies and assets fetched automatically. It also supports modern
versions up to 26.x (Java 25). Pojav launch backend with native SDL3 windowing,
automatic 32/64-bit runtime detection, dynamic memory clamping, a launch-log overlay, a crash screen, and
multiplayer powered by Terracotta (China mainland only). Licensed under **GNU GPL-3.0** — see
[`LICENSE`](LICENSE) and [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).

> 中文说明在下方。The Chinese documentation follows.

---


> Android 版 Minecraft: Java Edition 启动器。**1.1.1 起启动链路 / 输入桥 / Java 运行时链路自研**，
> 图形侧**窗口、Surface、EGL 上下文、帧节奏**也自研（**渲染器本身当前仍是第三方库**，见下文「渲染器」一节）；
> 以 [FCL（FoldCraftLauncher）](https://github.com/FCL-Team/FoldCraftLauncher) 为参照；
> **1.1.0 及更早版本基于 [HMCL-PE](https://github.com/Tungs-HMCL/HMCL-PE)**（Tungs），其代码核心已在 1.1.1 中移除。
> 作者：**Rod123456**（bilibili UID 550905358）—— 喜欢研究 Minecraft 1.0 以前的所有远古版本，视频也主要围绕这些老版本。
>
> **支持下载所有考古社区已归档远古版本，并支持到最新的 26.x。**

---

## 这是什么

QCL 是一个安卓平台的 Minecraft Java 版启动器，界面按自己的「QCL 灰色半透明」风格重做，重点解决
**远古版本（pre-classic / classic / indev / infdev / alpha / beta / RC）能不能装、能不能启动**的问题，
同时支持到最新的 26.x（2026 年官方改历年命名）。

## 主要特性

### 启动链路
- **32/64 位运行时自动检测**：跟随设备与应用实际 ABI 自动选择（可在设置里手动强制）
- **内存安全**：按运行时位数给默认值（64 位 2GB / 32 位 1GB），并按**当前剩余内存**动态夹取，避免 VM 初始化失败把启动器一起带走
- **启动后端**：Pojav（1.1.1 起原生 SDL3 图形窗口，支持 26.3+）。
  ⚠️ **Boat 后端已移除** —— 1.1.x 起源码、资源、manifest 声明都已删除，启动器里也没有切换入口了。
- **长按启动键**可切换渲染器（Krypton Wrapper / Holy-GL4ES / Zink / VirGL / Freedreno / VGPU / MobileGlues；默认 Krypton，全版本通吃）
- **启动日志悬浮窗**：默认开启，实时显示 JVM 与游戏输出，进入游戏主界面自动关闭（可在游戏内悬浮窗开关）

### 渲染器
QCL 自己写的是**窗口 / Surface / EGL 上下文 / 输入桥 / 帧节奏**这一层；
真正把 OpenGL 调用翻译成设备 GLES 的**渲染器本身，目前全部是第三方库**（长按启动键切换）：

| 名称 | 库 | 说明 |
|---|---|---|
| **Krypton Wrapper**（默认） | `libng_gl4es.so` | OpenGL 3.1+，全版本通吃；官方支持到 26.3-snapshot-3 |
| **Holy-GL4ES** | `libgl4es_114.so` | OpenGL 2.1，老版本更稳 |
| **Zink** | `libglxshim.so` | OpenGL 4.6（Mesa zink on Vulkan），支持到 26.3-snapshot-3 |
| **VirGL** | `libOSMesa_81.so` | 软渲染（VirGLRenderer） |
| **Freedreno** | `libOSMesa_8.so` | OpenGL 4.6，仅高通 adreno616-a660 |
| **VGPU** | `libvgpu.so` | OpenGL 2.1+ |
| **MobileGlues**（已内置） | `libmobileglues.so` | 随 APK 打包（约 7.8 MB，含四 ABI），选中即可用、无需另装插件 APK；26.3+ 由 QCL 自动追加 `--graphicsBackend vulkan` |

**自研渲染器（进行中）**
- QCL 计划**自研一个自己的渲染器**，并**明确不以 MobileGlues 为模仿对象、不复制其实现思路**。
- 起因（如实记录）：我们此前向 `MobileGL-Dev/MobileGlues` 提交过 PR（#59，26.3 崩溃的空指针保护），
  被维护者驳回并要求「修根因、别再提补丁式 PR」，随后该问题由官方自行处理。
  由此我们决定**不再向该仓库提交任何东西**，兼容性只做到「**能识别、能加载它**」，
  一切以其自身实现为参照，QCL 走自己的路。
- **进度：尚未发布，因此渲染器列表里暂时没有这一项** —— 不做装上却不能用的假选项。
- **自研渲染器的第一件事：把这个颜色链路做对。** 远古版本（Classic 等）曾出现天空/场景被大块
  红紫青色块覆盖的现象，**1.7.2 已定位并修复** —— 根因是回落到 gl4es 渲染器时，上游 gl4es 的
  `glInterleavedArrays` 把 `GL_C3F_V3F` 的顶点数写成了 4（应为 3），导致 stride 与偏移算错 4 字节
  （详见下文「当前进展（1.7.2）」）。自研渲染器仍然会把这个颜色链路做对，作为长期路线。
  QCL 重新编译了内置的 gl4es 渲染器并修掉了这个 typo。

### 当前进展（1.7.4）—— 微软 AppID 审核合规整改 / Microsoft AppID compliance update

#### English (for Microsoft AppID review)

The 1.7.4 release is a compliance update addressing every review criterion from the Minecraft
AppID allow-list assessment, and keeps the 1.7.1 restrictions in place:

- **Ownership verification before gameplay**: Microsoft account sign-in runs through the official
  Microsoft chain (OAuth → Xbox Live → XSTS → Minecraft Services doesOwnGame). Minecraft
  ownership is verified before gameplay. Offline or local-username profiles are not used as an
  alternative path for users who have not verified ownership (the 1.7.1 restriction is kept).
- **Authorised authentication & application identity**: no alternative authentication services
  (such as authlib-injector configurations) are used to bypass authentication, ownership
  verification, or application-access restrictions; no borrowed application IDs are used
  (the 1.7.1 restriction is kept). The OAuth client_id is injected at build time
  (OAuthClient / QCL/build.gradle oauth_api_key, from the OAUTH_API_KEY environment
  variable or local.properties); no plain-text application identity is kept in the repository.
- **Player & account information**: we do not collect, expose, or misuse passwords, session
  tokens, cookies, recovery information, or verification codes. Sign-in is performed on
  Microsoft's official login page and official token endpoints.
- **No harmful or abusive activity**: the launcher does not enable account theft, griefing,
  server crashing, or intentional bypass of security or enforcement controls.
- **Minecraft intellectual property & cosmetic restrictions**: modified copies of Minecraft code
  or assets are no longer distributed in the installer — the Chinese-patch jars that modified
  Minecraft class files have been **removed** from the package. Official capes are not sold or
  resold, and third-party or custom capes are not provided; capes shown are only those
  legitimately owned by the signed-in player, obtained through Microsoft's official profile API
  (pi.minecraftservices.com).
- **Independent third party**: Quanta Craft Launcher is an independent third-party application
  and is not affiliated with, endorsed by, or authorised by Mojang Studios or Microsoft.
- **Accurate, reviewable information**: this document and the repository describe the actual
  application, authentication flow, and functionality.

**Changes in 1.7.4**: OAuth client_id injected at build time; 1.7.1 restrictions kept (genuine
Microsoft sign-in before offline profiles, no alternative authentication services, servers default
to online mode); the Chinese-patch jars that modified Minecraft class files have been removed; the
1.7.2 colour fix and 1.7.3 download-panel / version-list fixes are kept.

#### 中文

本版针对 Minecraft AppID allow-list 审核反馈的条目完成整改，并保留 1.7.1 的限制：

- **所有权校验**：微软账号登录全程经由微软官方认证链路（OAuth → Xbox Live → XSTS →
  Minecraft Services 的 doesOwnGame 校验），验证 Minecraft 正版所有权后才允许进入游戏；
  离线或本地档案不作为未验证所有权用户的替代路径（保留 1.7.1 的限制）。
- **授权认证与应用标识**：不使用 authlib-injector 等替代认证服务绕过认证、所有权校验或
  应用访问限制；不借用他人应用 ID（保留 1.7.1 的限制）。OAuth client_id 改为构建期注入
  （OAuthClient / QCL/build.gradle 的 oauth_api_key，来自环境变量 OAUTH_API_KEY 或
  local.properties），源码与仓库中不保留明文应用标识。
- **玩家与账号信息安全**：不收集、不暴露、不滥用密码、会话令牌、Cookie、恢复信息或验证码；
  登录全程经由微软官方登录页与官方令牌端点完成。
- **不提供有害或滥用功能**：不启用账号盗用、恶意破坏、压服或绕过安全控制的功能。
- **尊重 Minecraft 知识产权与外观限制**：安装包不再分发修改 Minecraft 代码或资源的副本
  —— 修改 Minecraft class 文件的中文补丁 jar 已从包内**移除**，启动器安装后不再修改
  Minecraft class 文件。不销售、不转售官方披风，不提供第三方或自定义披风；披风仅来自
  微软官方接口（pi.minecraftservices.com）返回的、登录账号本人合法拥有的披风。
- **明确独立第三方身份**：Quanta Craft Launcher 是独立第三方应用，与 Mojang Studios、Microsoft
  没有任何关联、背书或官方授权。
- **信息准确、可审核**：本说明、README 与仓库内容保持一致，描述应用实际的功能与认证流程。

**1.7.4 的变更**：OAuth client_id 改为构建期注入；保留 1.7.1 的限制（先登录微软正版账号
才能使用离线档案、不提供替代认证服务、开服默认开启正版验证）；移除修改 Minecraft class
文件的中文补丁 jar；保留 1.7.2 的色块修复与 1.7.3 的下载面板 / 版本列表修复。

### 当前进展（1.7.3）

- **下载进度改成 FCL 同款「下载管理」面板**：不再弹出模态下载对话框（`GameInstallDialog` /
  `DownloadDialog` 不再 `super.show()`），下载进度显示在右侧栏「下载管理」面板里，
  每条任务带标题 / 3dp 进度条 / 百分比 / 取消 ✕，下载进行中盖住右侧的账号 / 版本 / 启动按钮。
- **归档版（远古版）装完不弹「安装成功」**：根因是 `LegacyArchiveInstallTask` 在后台线程
  直接回调 `callback.onFinish(id)`，`showInstallSuccess()` 在非 UI 线程创建 `AlertDialog` 被吞；
  改为 `activity.runOnUiThread(...)` 回调。
- **装完不自动刷新版本列表**：`showInstallSuccess()` 里立即起线程 `refreshVersionList()`，
  不再等玩家点「安装成功」框的按钮。
- **列表条目染色不一致**：新增 `ThemeTintWatcher`，给遍历到的每个 `ViewGroup` 挂
  `OnHierarchyChangeListener`，之后新加进来 / 复用的行一挂上就按同一主题色补染。
- **离线账号点「启动游戏」弹崩溃页（1.7.1 门禁的 NPE）**：`LaunchCheckDialog.onFinish`
  先判 `exc != null` → `throwException(exc)`，不再掉进重新登录分支触发 `Objects.requireNonNull` NPE。

### 当前进展（1.7.2）

- **远古版本（Classic 等）的色块 / 天空三角乱色修好了。**
  根因在上游 gl4es 的 `glInterleavedArrays`：`GL_C3F_V3F` 的顶点数被写成 `4`（应为 `3`），
  导致 stride 与偏移各错 4 字节 → 逐顶点错位 → 垃圾颜色 + 巨型三角。
  本版重编了内置的 4 个 ABI 的 `libgl4es_114.so`（v1.1.6 源码），只改这一行。
- 受影响的只有 `[c0.0.13a, in-20100124-2310]` 这段用 `GL_C3F_V3F` 的版本；
  `in-20100125` 起游戏改用 `C4UB`，本来就不受影响。

### 当前进展（1.7.0）

- **11w49a / 11w50a / 12w01a 能启动了。** 这三版快照以前会长时间卡在
  Mojang 图标、实际已崩 —— 根因不在游戏本体，在启动器写 `options.txt`
  的 `lang` 值时**大小写弄反了**：这几版只认大写的 `zh_CN.lang`，
  而启动器写的是小写 `zh_cn`，游戏读不到语言文件就崩。

  旧逻辑有一道「太老的版本不动」的闸门，阈值写的是「1.1 以前」。
  但 `11w49a`~`12w01a` 这几个快照**排在 1.1 正式版之前**，于是被当成
  「太老」直接跳过，语言码根本没被规范化过。

  现在闸门按**版本族**分别判断：

  | 版本区间 | 处理 |
  |---|---|
  | 11w49a 之前的快照 | 不动（语言系统尚未改制） |
  | 11w49a ~ 1.11 之前 | 地区码转**大写**（`zh_CN`） |
  | 1.11 及以后（含 26.x） | 地区码转**小写**（`zh_cn`） |
  | alpha / beta / indev / infdev / classic | 不动（语言系统尚未改制） |

  顺带根治一个长期隐患：`b1.10` 这类 beta 版本号以前会被正则误解析成
  正式版 `1.10`。现在远古版本一律不动，不再依赖「beta 恰好也要大写」这个巧合。

  > 「语言码大小写」这个坑 QCL 前后踩过三次：1.1 卡 Mojang 图标（1.5.4 修好）、
  > 1.1 被版本号解析误判（10 月修好）、这次是同一处闸门误伤 11w49a 那批快照。
  > 现已按电脑版 `qcl-pc` 早就写对的**四档判定**重做，两边不再各写各的。

- **支持 Minecraft 26.4。** 26.4 正式版已于 **2026-12-08** 发布，
  此前多处只写到 26.3，把 26.4 漏在外面。这次补齐四处：

  | 位置 | 原状态 |
  |---|---|
  | 下载页版本列表 | 有（读服务端清单，无需改） |
  | NeoForge 加载器下拉 | ❌ 从 26.3 起，补 `26.4` + 兜底清单（26.4 现有 3 个构建） |
  | 模组 / 资源包 / 整合包版本筛选 | ❌ 从 26.3 起，补 `26.4` |
  | 实验室 · 种子查询器 | ❌ 从 26.3 起，补 `26.4` / `26_4`（chunkbase 已有 `java_26_4`） |

- **测试钩子。** 新增 `LangSelfTest`（28 例），默认**关闭**，
  仅 `setprop debug.qcl.selftest 1` 后进主界面才会把结果打到
  `logcat -s QCLSelfTest`。用于以后回归语言码判定，对正常使用零影响。

### 当前进展（1.6.9）

- **控制台不再一屏红字。** 以前一进控制台先刷几十行
  `at oshi.hardware...` / `at com.sun.jna.Native...`，第一反应都是「崩了」——
  **其实没有**。那些是读 CPU/内存型号的库在 Android 上加载不了（没有 glibc），
  MC 只拿它写启动信息，读不到照样 `Done!`。
  现在折叠成一行中文说明，**只折叠堆栈本身**，服务端真实输出一行不丢。

  ⚠️ 折叠规则收得很窄，并做过断言测试：
  - `looksLikeJnaNoise` 只认 `com.sun.jna` / `oshi.*` / `libjnidispatch` /
    `libc.so.6` 这些**必然是 JNA 引起**的串；
  - `isStackFrame` 只认 `at ` / `... N more` / `Caused by:`；
  - **`looksLikeRealError` 优先级更高**：任何带 `/ERROR]` `/WARN]` `/FATAL]` /
    `Exception` / `Error:` 的行会立刻退出折叠状态，**它后面的堆栈原样保留**。

  这是踩过坑的：第一版实现把「ERROR 行之后的堆栈」也吃掉了 ——
  玩家看到「出错了」却看不到错在哪，比不折叠更糟。现在用两级状态机区分
  「JNA 块」和「真实堆栈」，自测场景覆盖 `ReportedException` /
  `NullPointerException` / 模组堆栈，全部保留。
- **控制台能好好往上翻了。** 两个老毛病：
  - **太慢**：`ScrollingMovementMethod` 只有 1:1 跟手、没有惯性，几百行要翻十几次；
  - **被拽回底部**：新日志一到就无条件 `scrollTo(bottom)`，历史根本看不成。

  现在自己接管 touch：跟手系数 1.6、抬手 fling 衰减 0.9；
  并且 `following` 状态机 —— **玩家往上翻后不再抢滚动条**，
  滑回底部才恢复跟随。
- **服务器卡片可换背景。** 底部按钮栏「控制台」右边新增 **「卡片外观」**
  （长按卡片也能进）：
  - 底色不透明度 0~255（0 = 原玻璃拟态，255 = 纯色）；
  - 自定义背景图（相册选）+ 图片不透明度 + 铺满方式（裁剪/完整）。

  每台服务器独立配置，存在该服务器的 `qcl-server.json`
  （`cardAlpha` / `cardImagePath` / `cardImageAlpha` / `cardImageScale`），
  搬目录也带得走。卡片结构从 `LinearLayout` 改为
  `FrameLayout[bgImage, content]`，圆角用 outline provider 统一裁
  （不塞进 `setBackground`，因为 `LayerDrawable` 的圆角 mask 在部分 ROM 上不生效）。
- **日志真会清了。** 1.6.8 说「重启会清」其实没清干净 ——
  清理挂在一个「第一条日志」的 CAS 判定上，而那个判定在
  `currentServerDir` 还没赋值时就被消耗掉了（此时 `appendLog` 因无目录直接
  return，不写文件），等真能写时已经变成追加。
  现在改成**拿到目录第一件事就 `delete + createNewFile`**，与时序无关。
  实测灌 200 行假旧日志，启动后只剩本轮内容。
- **撤掉「头像帽子层」开关。** 1.6.7 加的那个开关没必要 ——
  FCL 的 `toAvatar` 本来就是固定双层。`Avatar.showHat` 改回
  `static final true`，面板少一个开关，头像恢复常驻双层。


### 当前进展（1.6.8）

- **开服崩溃的真凶抓到了：真机 W^X。** 1.6.6 / 1.6.7 的开服功能
  **在真机上从来就没成功过** —— 模拟器能开，真机一点就崩，
  跟手机型号、MC 版本都无关。

  Android 10 起有个安全策略叫 **W^X**（写和执行不能同时给）：
  应用声明 `targetSdk >= 29` 时，系统**禁止执行应用数据目录
  （`/data/data/<包名>/`）里的任何可执行文件**。QCL 的 JRE 正好解压在那里。

  1.6.6 为了「服务端跑独立进程」用了
  `/system/bin/sh -c "exec <JRE>/bin/java ..."` —— 真机上必然被拒。

  | 环境 | SELinux | exec `bin/java` |
  |---|---|---|
  | MuMu 等模拟器 | `Permissive` | 能跑 |
  | 真机 | `Enforcing` | 被拦死 |

  上一版把原因判成「执行权限不够」+「缺 `libc++_shared.so`」，
  补了 `chmod`、复制了 so、改了 `LD_LIBRARY_PATH` —— **全部无用**，
  因为卡在 `execve` 本身，与依赖解析无关。
  （`ServerHostActivity` 原注释其实早已写明：
  「native 层 `fork + execve` 同样被拦」「`libpojavexec` 走 `JLI_Launch`，
  从不 exec，所以不碰 W^X」——1.6.6 改成 exec 是走了回头路。）
- **修法：改回进程内 JVM。** 服务端走
  `JREUtils.launchAPIInstaller` → `VMLauncher.launchJVM`（**JNI**），
  由启动器自己把 JVM 拉起来，**全程不 exec 任何东西**，因此完全不碰 W^X。
  服务端仍然跑在独立的 `:server` 进程里，不占启动器内存，开服同时能进游戏。

  以前不敢用进程内 JVM 的三个顾虑都不成立了：
  - `libpojavexec` 初始化崩溃 —— 1.6.6 已修（改惰性符号解析）；
  - 「一个进程只能启一次 JVM」—— 本来就跑在 `:server` 里，停服即 `finish()`；
  - 拿不到 stdin —— JVM 就在本进程，命令队列直接写进去。

  ⚠️ `launchAPIInstaller` 内部会 `arrayList.remove(0)`，
  调用方必须先 `add(0, "java")` 占位，否则参数整体错位。
- **顺带修：进程内模式漏传临时目录。** MC 会报
  `Failed to get the temporary directory; falling back to: /tmp`，
  而 Android 没有 `/tmp` —— 世界存档的临时文件（region 重写、`level.dat`）
  写失败，表现为存档慢、偶发崩档。
  现在显式传 `-Djava.io.tmpdir=<serverDir>/tmp`，且必须插在 `-jar` 之前
  （JVM 只解析第一个非选项参数之前的 `-D`）。
- **实测**：`Done (0.993s)!`，端口 25565 监听，客户端状态查询返回
  1.21.11 / 在线 0-20，tmpdir 警告消失。


### 当前进展（1.6.7）

- **开服终于真的能启动了 —— 这是本版最要紧的一修。** 1.6.6 把服务端改成
  `exec` 独立子进程之后，大量反馈一点启动就崩：
  ```
  /system/bin/sh: .../bin/java: Permission denied      退出码 126
  （修权限后）library "libc++_shared.so" not found
  ```
  **这跟 MC 版本没关系** —— 报错发生在 JVM 还没起来的阶段，
  换 26.3 / 1.21.11 / b1.7.3 都一样。真因三层：
  - JRE 的 `bin/java` 权限是 `600`（没有执行位）；
  - 它是 **NDK 编译的启动器桩**（7048 B 的 ELF shared object），链接 `libc++_shared.so`；
  - 那个 so **只在 APK 的 `lib/<abi>/` 里**，而 exec 出来的子进程是全新进程，
    不继承应用的 native library 路径 —— 以前用进程内 JVM 时由系统自动带，所以没暴露。
  修法：`ensureExecutable()` 去掉「已可执行就早退」改为全量补执行位；
  `setNativeLibraryDir()` 把 `libc++_shared.so` 复制进 JRE 的 `lib/` 与 `lib/<arch>/`；
  `LD_LIBRARY_PATH` 追加 APK 的 `nativeLibraryDir`。实测到 `Done (0.592s)!`。
- **服务端内存可以自己调了。** 创建服务器对话框新增内存滑条：
  **512 MB ~ 8192 MB，步进 128 MB，默认 1024 MB**。
  `ServerConfig.maxMemoryMb` 以前声明了但**没有任何 UI 入口**，一直写死 1024。
  给太大容易被系统当内存大户杀掉，给太小服务端内存不足 —— 滑条下方有说明。
- **右侧账号头像有双层皮肤了。** 以前那个小头像**只有一张脸**、没有帽子层。
  现在照 FCL `TexturesLoader.toAvatar` 合成：
  - 脸层：皮肤 `(8,8)` 起 8×8 → 内缩 `pixelSize/18` 画到中心；
  - 帽层：皮肤 `(40,8)` 起 8×8 → **铺满整张头像**，叠在外圈；
  - `Paint.setFilterBitmap(false)` —— MC 皮肤是像素画，开插值只会糊。

  **双层质感就来自「脸内缩 + 帽层铺满」**；两层都铺满的话帽子会把脸完全盖住，
  看起来只剩一层（这个坑踩过）。
- **动作面板新增独立开关「头像帽子层」。** 跟「3D 皮肤层」**互不影响** ——
  FCL 里这两件事本来就无关（它的 `toAvatar` 是无条件画两层的）。
  关闭后右侧头像只剩脸，打开恢复，**立即生效**。
  刷新不生效的根因：合成时用 `faceView.getWidth()`，而面板 Dialog 打开时
  主界面 View 还没完成 layout，宽度为 0 ⇒ 合成出 0×0 空图；
  改为缓存首次测到的尺寸 + `invalidate()` 强制重绘。
- **账号皮肤弹窗的腿修好了。** 1.6.6 加了 11 个动作之后，弹窗里的人物出现
  「一只脚在前、一只脚在后」「腿和身体不连接」「一直重复做奇怪动作」。
  根因是 `SkinRenderer.init` 把**带前缀的动画 id**（`proc:walking`）
  直接喂给了只认裸 clip 名的 `GltfModel.playAnimation()`，
  找不到该 clip ⇒ clip 状态机卡在异常状态。
  现在改为走 `playAnimation()` 的前缀分派（`proc:` 建实例 + `clip:idle` 打底）。
- **3D 皮肤层的第二层判定改回 FCL 1.3.4.9 的 `== 255`**
  （旧注释引用的 `>= 26` 是 2026-10 的旧值，FCL 已经改过）。


### 当前进展（1.6.6）

- **QCL 也能开服务器了 —— 这是本版最大的一块。** 左栏「服务器」页可建服、开服、
  看日志、敲命令、一键停止，全部在手机上完成，不需要电脑也不需要 Root。
  - 支持核心：原版、Paper、Purpur、Fabric、Quilt、Forge、NeoForge；
    版本列表从各核心官网**实时拉取**，含快照与全部已归档远古版。
  - 服务端跑在 **`:server` 独立进程**（`ServerProcessLauncher` 用
    `/system/bin/sh -c "exec java ..."` 起子进程），不占启动器自己的 JVM ——
    所以「开着服的同时进游戏」是成立的，实测开服期间主进程内存从 309MB 涨到 710MB，
    而 `:server` 的 167MB 一动不动。
  - **正版验证由玩家自己选**：创建对话框有「正版验证」勾选框，**默认关闭（离线模式）**，
    局域网和朋友直连即可进入；想只让正版账号进就勾上。
    `enforce-secure-profile`（1.19+）会跟着一起切 —— 只关 `online-mode` 是不够的，
    离线账号照样会被踢。
- **控制台命令真正生效了。** 以前敲 `stop` / `op` / `list` 毫无反应：命令被写进主进程
  自建的管道，而服务端跑在另一个进程的子进程里，两边 fd 隔离，写进去全部石沉大海。
  现在改成跨进程文件队列（`ServerCommandQueue`），由 `:server` 进程定时 drain 后喂进真 stdin。
  实测 `> list` → `There are 0 of a max of 20 players online`。
- **停止会正常存档。** 走 stdin `stop`，服务端先保存 world / nether / end 三个维度再退出；
  实测退出码 0，约 1 秒完成。停止后卡片显示「已停止」而不再是「运行中」——
  根因是 `:server` 进程在 JVM 退出后仍存活（设计如此，等玩家按返回），
  心跳线程还在刷运行标记，现在 JVM 一退出就停心跳。
- **卡片不再误报「已崩溃」。** 旧判据取自主进程里的 `runtime` 对象，而 exec 模式下它永远是 null，
  于是只要服务端在跑就显示崩溃。现在只看运行标记 `.qcl-running`（含 10 分钟僵尸清理）。
- **控制台能看完整历史日志。** 进场一次性读完（上限 8MB），不再等十几秒才吐完；
  启动时那几屏 JNA / oshi 红色堆栈会加一行中文说明（「读不到 CPU/内存信息，不影响开服」），
  **原始内容一行不删**，想排查随时能看。
- **内网穿透（五种方案）**：STUN 打洞（零账号零成本，P2P 直连延迟最低）、
  bore（公共免费实例）、自建 frps、樱花 frp、魅 frp（后两者需服务方实名）。
  实测 STUN 拿到公网映射并建 TCP 隧道：
  `✅ STUN 隧道已通：tcp://36.102.69.145:3742 → 127.0.0.1:25565`。
  穿透成功后**公网地址常驻显示在服务器卡片上**，点一下即复制（以前只弹一次 Toast，
  几秒就没了，玩家根本来不及记）。
- **3D 人物动作补齐到 11 个（照 FCL 移植）**：长按或双指点击人物打开动作面板，
  可选 待机 / 走路 / 奔跑 / 举手奔跑 / 举手蹦跳 \😭/ / 飞行 / 游泳 / 潜行 /
  挥手 / 挥击 / 邦友的酒；默认「走路」（与 FCL `AppSettings` 一致）。
  面板里另有「3D 皮肤层」开关；点按模型有弹性压扁回弹。
  这一块踩了很多坑，值得记一笔：
  - glTF 资产因 `blockbench_export` 节点自带 `rotY=180°`，坐标系与 FCL 差一个
    绕 Y 的 180° 旋转 ⇒ `glTF = (-x, y+16, -z)`，旋转映射为 `Rx(-θ)`、`Ry(θ)`、`Rz(-θ)`；
  - 欧拉角合成顺序必须是 `Rx·Ry·Rz`（与 FCL 的 `Matrix.rotateM` 右乘一致），
    写成 YXZ 会让「举手奔跑」的手臂穿进脑袋；
  - **没被动画写过值的骨骼也要显式归零** —— glTF 的 rest 里四肢自带 10° 外撇，
    不归零就会出现「一只脚在前、一只脚在后」；
  - `Body` 需要补 `-0.64` 像素的基准下沉，否则腰上会露一条横贯全身的缝；
  - `apply()` 改完 `localMatrix` 后**必须重算 `worldMatrix`**，否则绘制读的还是旧值，
    表现为「不管选哪个动作都不动」；
  - `resetPose()` 不重置 `restScale`，「邦友的酒」的 Q 弹压扁会残留到下一个动作 ⇒ 每帧显式恢复；
  - FCL 1.3.4.9 新增的 `cameraPullback` 要接进 `cameraDistance()`，
    否则蹦跳举手时头顶会被推出取景上沿切掉半截。
- **版本列表排序重做。** 旧实现按文件夹名排，玩家把 `1.0` 改成 `10` 或 `001.0`
  就会跑到 `26.4` 前面；现在按「官方 `releaseTime` → 官方 `id` → 文件夹名」三级依据。
  远古版判定也重划为「**1.0 及之前**」（`c0.x` / `in-` / `inf-` / `a1.x` / `b1.x` /
  1.0 及其 rc、pre），`1.0.1` 起算现代版（含 26.x、快照、`1.20.5-pre2` 这类）。
  现代版按时间倒序，远古版按世代正序 `c → in → inf → a → b`
  （旧实现按名字倒序，导致 `inf` 排到 Beta / Alpha 前面）。
- **重命名版本实例会同步改 json 内部的 `id` 与 `inheritsFrom`。**
  旧实现只改文件名，json 里的 `id` 还是旧值 ⇒ 启动器按 `id` 拼不到 jar，游戏起不来。
- **其他修复**：移除启动时的 JNA / oshi 报错堆积（改用内置的 Android 版 JNA，
  桌面版依赖 glibc 的 `libc.so.6`，Android 上必然 `UnsatisfiedLinkError`）；
  服务器卡片配色与全站统一。
- **顺带修掉三个藏了很久的 bug**：
  - `ServerProperties.save()` 只写 `server.properties.qcl-tmp` 就返回，
    **从不 rename 成目标文件** ⇒ 单独调用它等于什么都没改（现已在方法上写明警告，
    调用方统一改用 `saveAtomic()`）；
  - `ServerProperties(File)` 把构造参数**直接当文件**用，传目录进去会让 rename 目标
    变成目录并报 `EISDIR`（改用 `String` 构造器，内部拼 `/server.properties`）；
  - `ServerConfig.onlineMode` 字段声明了但**从未被任何代码使用** ——
    创建界面没有开关、`server.properties` 也不按它写，整条链路是断的。

### 当前进展（1.5.9）

- **公告「展开 / 收起」按钮恢复可用 + 修首次显示拉得巨长** —— 上一版「撤销折叠」改过头了：showAnnouncementAt() 把正文设成 Integer.MAX_VALUE **并把按钮 setVisibility(GONE)**，于是 XML 里写好的「展开」按钮玩家根本看不见、也点不到（每次翻页还会再 GONE 一次，功能等于彻底废掉）。现在改回正规做法：正文默认 **6 行 + 末尾省略号**、按钮可见并显示「Show more」，点开变全文 + 「Show less」，换公告/翻页回到折叠态。顺带修首次显示的初始化时序：原来 setText() 触发重排后**才**做入场动画，容器带着满高正文进场（玩家看到公告铺满半屏）；现在先落定折叠态、再 
requestLayout()、最后做动画，首帧就是「6 行 + Show more」。

### 当前进展（1.5.8）

- **Minecraft 26.3 终于能启动了**（从 1.5.1 挂到 1.5.7 都没定位）—— 真根因是
  **26.3 自己的默认图形 API 取值**：
  - 26.2 引入了 Vulkan 后端，但 **26.3 的默认图形 API 仍是 `DEFAULT`（= 走 OpenGL 路径）**；
  - 走 OpenGL 时该路径在 SDL3 + 默认后端组合下拿不到可用的 GL 上下文，
    表现为黑屏崩溃 —— **换成 Vulkan 后端即正常**；
  - **26.4 官方把 `Default` 改成等同 `Prefer Vulkan`**，所以同一台手机、同一个渲染器下
    26.4 一直能进 —— 这就是「崩 26.3、不崩 26.4」的全部原因。
  - 修法：从 26.3 起启动时追加**官方支持的启动参数** `--graphicsBackend vulkan`。
    为什么不写 `options.txt`：① 写根目录无效（QCL 默认各版本独立）；② 写 `versions/<ver>/options.txt`
    会被 26.3 在**上次异常关闭后主动重置**（`Detected unexpected shutdown... resetting preferred graphics API
    to Default`）；③ 写进 `onCreate`/`onSurfaceTextureAvailable` 也不行 —— 26.3 走 SDL3，该回调根本不触发。
    启动参数优先级高于游戏内设置、且不受异常关闭重置影响。**26.2 及以下一律不碰**（那些没有 Vulkan 后端）。
  - ✅ **这条修复是正确的、至今有效。**
  - ⚠️ **被更正的是更早那一次没修好的尝试**（26.3 那时还起不来）：当时把崩溃归因到
    `libmobileglues.so` 的 `glGetString` 返回 `NULL`、被调用方 `strlen(NULL)` 触发 SIGSEGV，
    并据此提了 PR。**那个归因是错的** —— 关键变量是图形后端（OpenGL → Vulkan），不是渲染器；
    换 Krypton / Holy-GL4ES / Zink，只要仍走 OpenGL 后端就一样起不来。
    1.5.8 走对了方向（改走 Vulkan）才真正修好，所以「怪 MG」那版没修好、「改走 Vulkan」这版修好了。
- **MobileGlues 已内置**（`QCL/libs/MobileGlues-release.aar`，7.8 MB，含四 ABI 的 `libmobileglues.so`）——
  以前要让 MG 生效得自己装 MG 的插件 APK，现在随启动器打包，选中即可用。
  库解析顺序：**内置（APK 自带）→ 外部插件 APK → `renderer/<id>/` 手放目录**。
- **自动写 MG 配置**（`<files>/mobileglues/config.json`，`enableNoError=2`）——
  键名这里踩过坑：MG 读的是 `enableNoError`（源码 `settings.cpp`），**不是** `ignoreError`；
  日志里那句 `[MobileGlues] Setting: ignoreError = 0` 是内部枚举值（0=None），不是配置键。
  `enableNoError=0` 时不吞 GL 错误 ⇒ `GL_UNIFORM_BUFFER_OFFSET_ALIGNMENT` 取不到 ⇒
  `minUniformOffsetAlignment()` 返回 0 ⇒ `Mth.positiveCeilDiv` 除零 ⇒ `DynamicGpuDataStorageMapped.<init>`
  抛 `ArithmeticException`（这是**另一个**独立的崩溃，和上面的 SIGSEGV 不是一回事）。
  `MG_DIR_PATH` 指向该目录还顺带让 MG 的「不支持的启动器」分支恒假，**因此不需要伪造 `FCL_VERSION_CODE`**。
- **首次进世界转视角「大片移一下」** —— `CallbackBridge.sendCursorPos` 加了 `NaN` 哨兵，
  抓取态变化时重置光标增量基准（原来首帧把**绝对坐标**当成了增量）。
- **新增「查看上次启动日志」**（左侧栏第 7 个按钮）—— 尾部 2000 行、等宽 10sp、明暗自适应；
  用于游戏在等待界面就崩、连崩溃弹窗都弹不出来时导出日志。
- **日志不再过滤掉原生崩溃** —— `logcat` 白名单原来只有 `jrelog`/`LIBGL`，
  JVM 原生崩溃打的 `F/DEBUG`（tombstone）、`F/libc`、`E/AndroidRuntime`、`A/art` 全被 `-s` 滤掉，
  日志在 `-cp` 之后直接断掉；现已补上这些 tag，并把 `-v brief` 换成 `threadtime`。
- **26.4 快照的 JNA 5.19.1 崩溃**（`NoClassDefFoundError: NativeLong`）—— 新增 `JnaNatives`，
  从 `assets/app_runtime/jna/<ver>/natives/<abi>/` 解压，缺失时从 aliyun / 华为云 / repo1 下载 aar 抽取。
- **安装器（Forge / NeoForge / Cleanroom）JVM 起不来时不再卡住** —— `catch Throwable` 返回 255，
  并在日志里明确标注「安装器/JVM 启动失败」。
- **26.3+ 写 `config/fml.toml` 的 `earlyWindowControl=false`**（避免 FML 抢先建窗口）；低版本则删除该键、绝不残留。
- **自定义背景图改 `inJustDecodeBounds` 采样解码**，切换前回收旧 bitmap，解码失败回落
  `ic_background_classic` 而不是崩。
- **公告不再折叠** —— 1.5.7 曾把正文限成 6 行，结果「大部分内容看不见」，已撤销：
  `setMaxLines(Integer.MAX_VALUE)` + `setEllipsize(null)`，内容放不下就滚动，不截断。

- **内置 SimpleFPEWrapper 兼容层：老版本也能用 MobileGlues 了。**
  过去 MG 只能跑 1.17+，因为它只实现 GLES 3.x，**没有固定管线**（`glBegin`/`glEnd`、
  `glMatrixMode` 这类即时模式）—— 而 1.16 及更早（尤其 1.8.9、b1.x 远古版）大量依赖固定管线。
  现在把 SFPEW 当作**叠加在渲染器之上的兼容层**（照 FCL 1.3.4.4 的 #1983 定位）：
  游戏经 `libSimpleFPEWrapper.so` 解析 GL 符号，FPE 调用被翻译成 GLES，MG 只承担 EGL 与驱动。
  **真机实测通过**：`inf-20100618`（infdev 远古版）+ MobileGlues，日志里
  `GL RENDERER: Adreno (TM) 750 | OpenGL ES 3.2 (SFPEW 26.11-dev)` —— 包装层确实接管了。
  - 内置渲染器按硬编码规则处理：Krypton Wrapper / Holy GL4ES / VGPU / Zink **自带固定管线，不叠加**；
    其余（含 MobileGlues）**自动叠加**。外部插件渲染器由「高级设置」开关控制，默认关闭。
  - 装了自带 FPE 实现的模组（Angelica / Actinium）时整层跳过，避免冲突。
  - 伴随 MG 最低版本限制一并移除：MG 的 `minMcVer` 由 `1.17` 改为**空**（支持所有版本），
    **最高版本限制保留** —— 兼容层补的是固定管线，不扩展渲染器的现代 GL 上限。
- **渲染器选择界面重做（卡片式）。** 旧版用 `AlertDialog.setItems` 把
  「名称 / 版本区间 / ★推荐 / 【内置】/ ✓当前 / ⚠不支持 / ⚠缺库」六七项塞进一行纯文本，读起来像乱码。
  现在每条渲染器是一张卡片：名称 + 状态徽章、版本区间 + 一句说明、仅在有问题时出现的红色警告行；
  当前使用的整卡浅蓝高亮并加粗。末尾「⚙ 高级设置」独立成一张灰卡，视觉上不与渲染器混淆。
  **未新增任何布局资源**（全部代码构建），避免搬运漏改的老坑。
- **README 更正：26.3 的启动问题，归因错在 1.1.x 那一串，不在 1.5.8。**
  **1.5.8 的修复是对的** —— 追加官方参数 `--graphicsBackend vulkan` 确实让 26.3 站了起来。
  真正归因错误的是**更早的 1.1.3 → 1.1.8**，那一串把**图形后端的问题（OpenGL → Vulkan）**
  记成了**渲染器的问题**。换 Krypton / Holy-GL4ES / Zink，只要仍走 OpenGL 后端就一样起不来 ——
  关键变量是后端，不是渲染器。

### 当前进展（1.5.7）

- **Legacy Fabric / Legacy Fabric API 加版本限制** —— 这两个加载器只支持 MC **1.3 – 1.13.2**
  （外加部分快照版本与愚人节版本）。以前对任何游戏版本都照常显示这两行，玩家选了个 1.20.1
  之类的新版本点进去，看到的是**一片空白、只剩返回键**，既不知道自己做错了什么，也不知道该换哪版。
  版本表现在按上游真实数据建：`meta.legacyfabric.net/v2/versions/game` **76 个**、
  Modrinth 的 `legacy-fabric-api` **168 个**（两者上限不同 —— 前者到 1.13.2、后者只到 1.12.2，
  所以分开建表不共用）。不支持的版本**整行隐藏**（不是把文字改成"不支持"还留着箭头），
  把游戏版本切到不支持的范围时会顺手清掉之前选的非法 Legacy 版本；给已有实例补装加载器、
  以及点进列表之前都加了二次校验，不支持就直接弹出支持范围，不再让人对着空白页发呆。
- **修好「收藏页取消收藏，大退重进又复活」** —— 删除逻辑一直是对的，
  **是写盘被自己的「防丢数据」守卫拦住了**：`save()` 里那条
  「内存列表为空 && 文件非空 ⇒ `return` 不写盘」，恰好会在玩家把收藏取消到一条不剩时成立，
  于是磁盘文件保持旧内容、重启后全部复活（这也解释了 2026-10-16 那次「双键匹配」修复为什么没救回来）。
  现在只在「从未成功读取过收藏文件」时才拒绝写入，空列表属于玩家真实意图、必须落盘；
  防丢数据改由「加载失败拒写 + 原子写并保留 `.bak` + 写后回读校验」三件事承担。
  另外收藏页那个 ★ 取消收藏改成按 `id` → `source:slug` → `source:modId` **三路兜底**删除
  （历史数据里 `id` 与 `source:modId` 脱节时，原来一条都删不掉却照样刷新界面 —— 看着删了、重启又回来），
  删不掉会明确提示，不再假装成功。

### 当前进展（1.5.6）

- **修好「检查更新时直接崩」**（真机实测：HUAWEI PAR-AL00 / Android 9）—— `BadTokenException`。
  根因：更新检查跑后台线程，要依次试 8 个下载源，网络慢时好几秒；等它回来弹「发现新版本」时
  Activity 可能已销毁（返回键 / 横竖屏 / 被系统回收），窗口 token 失效，`Dialog.show()` 往死窗口
  addView 就抛异常，而旧代码既没判存活也没 try-catch ⇒ 整个进程崩掉。
  修了三道：弹窗前判 `isFinishing()/isDestroyed()`；`show()` 外套 try-catch；`UpdateDialog` 构造也进 try。
- 顺带修掉同类两处：「正在检查更新 / 已是最新版」两个 Toast、下载完 APK 后跳安装界面的 `startActivity`。
- 「26.3 启动不了」这一条已在 **1.5.8 修好**（真根因见下方 1.5.8 一节）。

- **版本列表可直接跳该版本的 Minecraft Wiki 页**（1.5.5 新增）—— 下载页版本列表、首页本地版本列表，每行右侧一个地球图标，点它用浏览器打开该版本的 Wiki 页。
  以前跳不对的根因：Wiki 页面名 ≠ 版本号（Beta/Alpha/Classic/Indev/Infdev 各有规则，快照/预发布/候选版又各有写法，1.0 在 Wiki 上是 1.0.0）。
  ⇒ 内置 **920 条实测对照表**（Mojang 官方版本清单的全部版本，含 26.4 快照、26.x 正式版、1.21.x、全部远古版与归档版），逐条实测命中 920/920。
- **模组 / 整合包搜索新增「英文查询」弹窗**（1.5.5 新增）—— 中文搜不到时点搜索框旁的「英文查询」，弹窗列出翻译表里所有对应的英文名，点一条即换词重搜。
  此前是静默翻译（只取最匹配一条），玩家看不见候选也换不了。模组页与整合包页各有一个入口，用不同的翻译表。
- **下载页筛选栏改成 FCL 式左侧竖排**（1.5.5 新增）—— 模组 / 整合包 / 世界 / 光影 / 资源包五个下载页统一改为左侧常驻竖排，左栏可上下滑动。
- **模组列表新增来源角标**（1.5.5 新增）—— 聚合搜索时 CurseForge 与 Modrinth 并排显示，每行标出来源。
- 修复：左栏内容超出屏幕无法上下滑动、输入框与下拉框文字被压掉半截（输入框 30→40dp、下拉框 30→36dp）。
- 修复：收藏页顶部标题被压（顶部留白 8→14dp）。
- 修复：下载页「收藏」Tab 图标与文字整体偏低（★ 字符 TextView 换成和其它 Tab 同规格的 20dp ImageView）。
- **界面与背景图已大重做**（1.5.0 落地）—— 新排版（左侧图标竖排常驻导航 + 右侧常驻账号与启动栏）、
  新主题与主题色、背景按时间自动切换昼夜，且**壁纸 / 面板底色 / 文字色成套随昼夜翻转**；
  想回到旧样子可在「设置 → 外观 → 排版」切回**旧排版**，**新旧两套都保留**。
- **3D 人物换成 FCL 同款 glTF 管线**（1.5.0 落地）—— 骨骼待机动画、360° 旋转与缩放、纹理实时更新；
  微软账号的皮肤与披风现在会**自动跟随服务端**。


### 已知问题（如实列出）
> 这里只放**当前版本仍未解决**的项，并且分清楚是哪种"没解决"：
> **QCL 还没做到**（我们自己的活，有明确路线）与**这类方案都做不到**（横向对比过的天花板）。
> 已修的问题不在此列 —— 各版改了什么见 Release 说明，README 不逐版记录。

- **点两次 ESC，视角偶发偏移（时好时坏）** —— 属于 **QCL 这边还没查清的缺陷**，不是行业问题：
  以前怀疑的成因经复核不成立，贸然改会引入新毛病，需要一次**可复现的日志**才能定位。
  1.4.3 修掉的三处视角问题（关菜单猛偏、进游戏第一次滑动大偏、抓取状态延迟 250 毫秒）不受影响。
- **远古版本（Classic 等）颜色异常 —— 1.7.2 已修复。**
  根因：内置 gl4es 的 `glInterleavedArrays` 把 `GL_C3F_V3F` 的顶点数写成 4（应为 3），
  导致 stride 与偏移错 4 字节 → 垃圾颜色。1.7.2 重编 gl4es 修掉这一行；
  阴影三角另属游戏预三角化的数据问题，不改 gl4es 的其它语义。
- **投影工坊的 `.litematic` 导出** —— **有意暂不做**：这种格式的 NBT 结构复杂，现在导出无法保证正确，
  宁可只提示也不生成一个损坏的投影文件（`.schematic` 导出可正常使用，但属旧格式：
  256 高、不带方块状态）。
- **整合包导入的格式覆盖** —— 目前**真正接通的是 MultiMC / Prism**（导入时会自动补下游戏本体、
  处理 jarmods / patch）；CurseForge / Modrinth(`.mrpack`) / MCBBS / 服务器整合包
  **还在补齐中**（这些提供器能识别清单，但安装任务还没接通）；
  FCL 那套实现深度绑定它自己的框架，不能直接搬，得按 QCL 的架构重写。

### 远古版本
- **手机启动器里，目前唯一支持下载全部「已归档」远古版本的版本** —— 内置 **258 条历史归档**（本版新增 74 个早年周快照，11w47a~13w12a）
  （pre-classic / classic / indev / infdev / alpha / beta / RC / 早期周快照几乎全覆盖，来自考古社区归档），点击即可安装
  - ⚠️ 说明：社区没有归档的版本（当年未公开、或归档站已失传）同样无法下载 —— 归档里没有的，这里也没有
- 安装时自动补齐 **jar / 版本 json / 依赖库 / 资源文件**，完成后提示安装成功
- 启动前自动检查并补齐缺失文件（json 损坏也能用模板重建）
- 远古版本（LWJGL2 时代）**补齐了 paulscode SoundSystem 音频链**，进游戏不再无声
- **安卓设备上唯一支持 ModLoader 和 Babric 的启动器**（1.2.3）：
  正式版老版本（1.2.5 ~ 1.6.2）和部分远古版本（Beta / Alpha）可以下载 ModLoader，
  b1.7.3 可以用 Babric —— 别的安卓启动器没有这两样
- **ModLoader（Risugami）**：安装页可直接勾选随本体一起装（1.2.3），
  **版本设置 → 自动安装里也能给已装好的版本就地装/卸**（1.2.5）
  覆盖 1.2.5 ~ 1.6.2 及一串 Beta / Alpha（Alpha 官方只有 .rar，已转 zip 放镜像）；
  b1.7.3 用的是社区的 ModloaderFix 版（原版在现代 Java 下会卡初始化）
- **Babric**（b1.7.3 专用的 Fabric 分支）：一键安装（1.2.3），版本设置 → 自动安装 同样可就地装/卸（1.2.5），仅支持 b1.7.3
- **音效音乐不会因为装了加载器而丢**（1.2.5）：ModLoader / Babric 会自动打开「不检查游戏文件」，
  以前这个开关连音频下载一起跳过 → 远古版本没声音；现在音频照常补，且补不下也不拦启动
- **版本图标**：装了哪个加载器就显示哪个的 logo（1.2.5 起三个页面完全一致，FCL 同款）；
  版本设置里的铅笔可打开图标选择器，MultiMC 风格内置图标 + 自定义图片并存

### 下载
- 国内默认走 **BMCLAPI** 镜像；Mod / 资源包 / 整合包 / **光影** / 世界分页浏览
- **Modrinth / CurseForge 走国内 MCIM 镜像**（接口、图标、模组文件；镜像不通自动回退官方，1.2.7）
- 列表图标有内存+磁盘缓存，拉不到就放弃而不是一直转圈（1.2.7）
- 默认下载源为 **Modrinth**（资源包 / 整合包 / 光影 / 世界均支持切换 CurseForge）
- **支持 Prism / MultiMC 整合包导入**（1.2.3）：导入时自动补下游戏本体，jarmods / patch 全套处理
- **改 class 的老式模组自动注入本体 jar**（1.2.3）：下载后自动识别，有元数据的加载器模组照常放
  mods/；撞了别的模组的 class 会弹窗问继续还是取消；版本设置里有 **Class 查看器**，可查看/删除
- 模组卡片会按你当前版本装的加载器标注「不支持你当前的版本」（1.2.3）
- 排序默认按**下载量**，版本筛选默认**你正在玩的版本**且筛选真的生效（1.2.5 修），搜索旁有刷新按钮（1.2.3）
- 模组详情页第一组就是**适配你当前版本**的那一组，点一下直接进下载框（1.2.5）
- 版本列表覆盖 26.3 → a1.2.0_02（114 个正式版，1.2.3 重建）

### 账号
- **微软账号登录**：可在启动器内添加、切换多个微软账号
- 离线账号：默认**史蒂夫**（宽臂），支持导入自己的 PNG 皮肤
- 头像跟随皮肤变化（导入皮肤取脸部 / 史蒂夫 / 艾利克斯）
- 3D 人物待机与走路动画

### 皮肤与披风（不用跳转官网）
- **微软账号可直接在启动器里换皮**：3D 预览、选本地图片上传、一键重置
- 皮肤模型可在经典（Steve）/ 苗条（Alex）之间切换，也会自动识别当前皮肤属于哪种
- 披风列表：查看 / 激活 / 隐藏

### 版本更新
- 启动时自动检查更新，弹窗显示更新说明，可在启动器内直接下载安装
- **更新包按设备架构自动挑对应的那个**（照 FCL 的做法），不会下错架构
- 也可以选择跳 GitHub 或网盘手动下载；「忽略此更新」会记住该版本号，之后不再提示
- ⚠️ 更新检查读的是仓库 **`main` 分支**上的 `launcher_version.json`，
  不是源码里那份同名文件（那份只是留个格式参考）
- 🇨🇳 国内额外有一个 **Gitee 镜像**（`gitee.com/allne201123/qcl-repo`，照 FCL 的做法）。
  GitHub raw 和 jsDelivr 在国内经常连不上，这个镜像就是给国内用户用的。
  ⚠️ 所以发版时**两处都要更新**（GitHub main 分支 + Gitee 仓库），别只改一处

### 多人联机（Terracotta / 陶瓷联机）
- 基于 [Terracotta](https://github.com/burningtnt/Terracotta)（BurningTNT）
- **游戏外**（启动器主界面 →「多人联机」）开启；**游戏内**（悬浮窗 →「联机模块」）创建/加入房间
- 房主获得邀请码自动复制，访客填入邀请码后获得服务器地址
- ⚠️ **仅限中国大陆地区使用**，境外使用本启动器不承担责任，且可能带来法律风险

### 其它
- 崩溃时弹出**崩溃界面**（左完整日志 / 右错误摘要 / 退出 / 返回启动器），不再直接闪退回主界面
- 版本隔离默认开启，玩家可自行关闭
- **持续性能模式**：manifest 里声明了 `appCategory="game"` + `isGame="true"`（照 FCL），
  让系统游戏助手（vivo 游戏魔盒 / 华为游戏助手等）把 QCL 认成游戏，可呼出系统侧边栏；
  游戏菜单里也有开关，默认开，进游戏会调 `setSustainedPerformanceMode`

## 版本历史与更新说明

**每个版本改了什么，都在 GitHub Releases 里，README 不逐版记录：**

- 全部版本：https://github.com/ALLEN201123/Quanta-Craft-Launcher/releases
- 当前版本：**1.7.4**（versionCode 376）

> 建议先按下面这张表判断自己关心的问题是在哪一版修的，直接查对应 Release 的说明：
>
> | 关注点 | 去看 |
> |---|---|
> | **Minecraft 26.3 终于能启动了（从 1.5.1 起挂了三版）—— 真根因是 26.3 自己的默认图形 API 仍取 Default（走 OpenGL），与渲染器无关：追加官方参数 --graphicsBackend vulkan 即可（写 options.txt 会被上次异常关闭的重置打回，且 SDL3 下 onSurfaceTextureAvailable 根本不触发）。26.4 官方把 Default 改成等同 Prefer Vulkan，所以 26.4 一直能进。此前把原因算在 MobileGlues 的 glGetString 上是错的，已更正** / **MobileGlues 已内置（2.0.1，含四 ABI）** / **自动写 enableNoError=2（键名不是 ignoreError，这是另一个独立的除零崩溃）** / **新增「查看上次启动日志」+ logcat 不再过滤原生崩溃** / **JNA 5.19.1、fml.toml earlyWindowControl、首帧视角甩动、自定义背景降采样、安装器空转** | **1.5.8** |
> | **Legacy Fabric / Legacy Fabric API 加版本限制（只支持 1.3–1.13.2 以及部分快照 · 愚人节版本，不支持的版本直接不显示）** / **修复收藏页取消收藏后大退重进又复活（写盘被"防丢数据"守卫拦住 + ★ 只按单键删除）** | **1.5.7** |
> | **JAR 启动器（独立页面 + 独立进程，可直接跑 .jar，自动判断所需 Java 版本）** / **Java 管理（查看/删除本机 Java）** / **3 个新模组加载器：Cleanroom · Legacy Fabric · Legacy Fabric API**（「安装游戏」界面已补齐，图标取自 FCL；版本选择改为独立列表页，可装旧版本） / **外观「启动等待界面图片」6 格选择器（可单独换图，手机/平板自适应）** / **面板色「重置」按钮** / **游戏版本下载页搜索框（版本号 / 正式版 / 快照版 / 远古版 / 愚人节）** / **5 个下载页全部支持翻页 + 「第 N / M 页」** / **下载模组自动带前置（只装必需，前置的前置递归装，跨版本去重）** / 修复安装 Forge 一直失败 / 修复取消收藏后大退仍显示旧收藏 / 修复自制加载器点了没效果 / 修复混合下载源只有 Modrinth 没有 CurseForge / 修复主题色必须进外观页才生效 / 修复外观里一堆白按钮不跟主题色（含 JAR 启动按钮与弹窗按钮） / 修复改主题色需退出重进 / 修复新手教程气泡不随屏幕比例 / 修复等待界面退后台变黑屏 / 修复已撤销的等待界面轮播又回来 / 修复下载页 7 标签小屏只见 3 个 / 修复设置页 6 标签小屏溢出 / 修复下载列表一屏只看 2~3 个 / 修复筛选控件被 label 挤成竖线、输入框显示不出字 / 修复点「筛选」重载列表 / 修复页码最多只 200 页 / 修复「共 N 页」显示不出 / 修复 JAR 页面空白。**⚠️ 26.3 仍然启动不了，本版未修好（如实说明）** | **1.5.2** |
> | **输入桥与视角偏移（26.4 按钮点不动 / 虚拟键盘失效 / 往左滑往右偏 / 滑到最边缘像被焊住 / 鼠标滑出屏幕 / 开背包关背包点鼠标视角大跳）** / **原生 QCL 视角偏移最后几个坑彻底收尾** / **外观页新增「字体颜色自定义调节」** / **左侧导航栏改纯自适应（大屏占满、小屏自动压缩，不再需要滚动）** / **切到夜间模式自动同步配色（不必再重启）** / **切换新旧排版自动重启** / **旧排版主界面人物不再与按钮重叠** / 修复重命名游戏实例后实例消失 / 修复 Forge 整合包加载器被认成 Fabric / 修复下载中断导致启动失败与进度一直显示 0 B/s / 修复整合包安装弹窗取消按钮在小屏手机上出屏 / 修复下载页·游戏列表·自动安装页打开后整页空白 / 修复目录里没有游戏时点「游戏单独设置」崩溃 / 修复自动安装选 Forge 点了没反应、Forge 版本列表加载不出来 / 修复夜间模式残留白色背景导致白色文字看不见。**⚠️ 26.3 仍然启动不了，本版未修好（如实说明）** | **1.5.1** |
> | 整合包导入 / ModLoader / Babric / 改 class 模组注入与冲突 / Class 查看器 | 1.2.3 |
> | 图标选择器 / 加载器图标（装哪个显示哪个）/ 下载页五页功能统一 | 1.2.4 |
| **界面大重做：新排版（左侧图标竖排常驻导航 + 右侧常驻账号与启动栏）/ 新主题与主题色 / 背景按时间自动切换昼夜，且壁纸·面板底色·文字色成套翻转 / 53 处文字补昼夜色；旧排版与旧主题全部保留，可在「设置 → 外观」随时切回** / **3D 人物换成 FCL 同款 glTF 管线：骨骼待机动画、360° 旋转缩放、纹理实时更新** / **微软账号披风完整接入（此前接口分支被注释、账号也没字段，从未拉取过）；修复披风永远取列表第一件（所以怎么切都是同一件）；「确定」改「上传」；模型选择改为持久化** / **修复「模组名一个中文也没有」（isChinese 用 `==` 比较 Locale 导致永远判成非中文）；修复中文名与英文重复两遍** / 修复下载页刷新后整页空白并把其它页面一起弄空白 / 移除「加载版本列表失败，点击此处重试」 / 详情页不再加载半天（依赖改并行） / 收藏按钮补点击动效 / 列表切分类统一逐行滑入 / 收藏页进场动画与其它页统一 / **修复整合包进度条根本不动（单文件下载进度从未上报）+ 逐文件一行实时进度** / 修复取消安装按钮没反应 / 修复启动瞬间竖屏导致的闪退 / 修复 26.3·26.4 崩溃 / 防杀后台（前台服务 specialUse） / 版本分类补齐 41 条缺失版本并新增 2.0 愚人节三版 / 中文覆盖做到 0 缺失 | **1.5.0** |
| 模组页整页误标「不支持你当前的版本」/ 列表图标和版本设置不一致 / Babric 留下 0B 文件 | 1.2.5 |
| 手机收不到更新提示（某个镜像源落后一版就把更新挡住了） | 1.2.6 |
| 下载页图标一直白/加载不出来、Modrinth 与 CurseForge 国内访问慢 | 1.2.7 |
| 1.2.6 也收不到更新提示（各 CDN 缓存刷新不同步）/ 更新包在国内下不动 | 1.2.8 |
| 动态背景切后台回来不动 / 下载页详情页加载慢 / 图标加载卡顿 | 1.2.9 |
| **大厅 / 实验室（6 项工具）/ NeoForge 在线安装 / 自研皮肤库（搜索·收藏·模型识别·3D 预览）/ 模组翻译 / 整合包导出** / **老格式皮肤头顶黑块修复** / Alex 细手臂误判修复 / 皮肤库面板配色统一 | 1.4.1 |
| **远古版本（indev·infdev）存档闭环打通**：保存世界能写盘 / 游戏内「载入世界」能列出本地存档（带保存时间）/ 点一下真能进世界（修掉 2010 年的在线校验）/ 涉及的 7 个版本各自打了补丁 · **下载页新增「愚人节版」分类** | 1.4.5 |
| **修复 1.4.3 安装包全部损坏（上传时多套了一层 multipart 外壳，线上文件头不是 APK；已重传并逐个回读校验）** / 远古版本存档扫描容错（`level.dat` 非压缩兼容 + 存档页同时扫游戏目录与版本目录；⚠️ 该版声称的"远古存档不显示"**实际未生效**，真正修好在 1.4.5） | 1.4.4 |
| **视角偏移彻底修复（关菜单/关背包后视角猛偏、进游戏第一次滑动就大偏、鼠标状态反馈延迟 250 毫秒）** / **实验室：种子查询器补 26.x、数据包制作按目标版本自动取 pack_format 并修 1.21+ 目录名与新写法、物品配方查询改读游戏本体全量配方（121→1175 条）** / **版本列表按正式版·远古版分组排序** / NeoForge 安装页补 26.x | 1.4.3 |
| **NeoForge 接入游戏安装页（下载→游戏、版本管理→自动安装）+ NeoForge 与其它加载器互斥** / **虚拟摇杆彻底重做（真模拟摇杆·360°·去蹲下）** / 架构包下载错误修复（此前所有设备都下全架构包） | 1.4.2 |
| **indev/部分原型版本（in-/pc-）无法进入游戏修复** / **classic 全系与部分 indev 画面铺满全屏（applet 容器尺寸动态化）** / 版本设置页自动注入参数提示 | 1.4.0 |
| **独立设置版本切换渲染器不生效** / 设置文件缺失启动闪退防护 / Alpha 界面补漏（世界类型、空世界槽位「空」等 70+ 条） | 1.3.9 |
| **infdev 全系列 27 版本 / indev 全系列 23 版本 / Classic 26 个有菜单版本 全中文**（无菜单的原型版 6 个不翻译）/ 修复 Sodium 崩溃与小地图闪烁 / 修复模组前置重复下载 / 修复 Classic 无法启动（launchwrapper 1.6） | 1.3.8 |
| Beta 补齐 b1.2_02-dev 与 b1.4-1507 / 切页面 3D 人物残留修复 / 新增「主界面显示账号人物」开关 / 默认背景改经典 | 1.3.7 |
| 4 个特殊版本（试玩版、b1.8-pre1、b1.9-pre）启动问题修复 | 1.3.6 |
| 远古版本选项按钮「音乐: 关」等值部分乱码/重叠 | 1.3.5 |
| 远古版本装了加载器后没声音（「不检查游戏文件」曾把音频一起跳过） | 1.2.5 |
| 下载页「游戏版本」默认值不对、筛选没生效 / 模组详情页「加载版本列表失败」 | 1.2.5 |
> | 收不到更新提示 / 想参与开发 | 1.2.2 |
> | clone 下来构建不了 / 令牌被写进日志 | 1.2.1 |
> | 应用内「更新」按钮下错包 | 1.2.0 |
> | infdev 划屏转视角转不动 | 1.1.9 |
> | infdev 进不去 / 远古版本启动 | 1.1.7 / 1.1.8 |
> | 远古版本（JRE8）报 UnsupportedClassVersionError | 1.1.6 |
> | 微软账号登录、本地换皮、更新弹窗 | 1.1.5 |
> | 系统游戏助手不认 QCL | 1.1.4 |
> | MobileGlues（MG）装了没反应 | 1.1.3 |
> | 高版本进世界崩溃 / 远古版本无声 | 1.1.2 |
> | 远古版本无声 | 1.1.1 |
> | 老版本（Java 8）启动即崩、高版本触屏点不动 | 1.1.0 |


### 1.3.5（versionCode 335 · 2026-09-28）

**修复远古版本选项界面「标签: 值」按钮显示错乱** ✓

**症状**：b1.6 ~ 1.0、b1.9 全系的选项界面里，凡「标签 + 冒号 + 值」格式的按钮
（音乐 / 音效 / 鼠标反转 / 灵敏度 / 视场角 / 难度），冒号、空格、数字、百分号等
**西文字符被画成乱字形**，并与标签重叠；纯中文按钮与纯英文界面一直正常。

**根因**：中文补丁的字体渲染器把「中文字形」与「西文字形」放在两张纹理上。绘制时西文字符
先攒进队列、遇到中文字符才真正送显；而中文字符的显示列表内部会绑定自己的点阵纹理。
于是排在中文后面的西文字符（比如「音乐: 关」的冒号）在**错误的纹理**上取字形 → 乱码。

**修复**：每次把西文队列送显前重新绑定西文字体纹理。涉及全部 9 个补丁字体类
（b1.6 系 `se`、b1.7.3 系 `sj`、b1.8 系 `kh`、1.0 `abe`、b1.9 全系 `lf/ls/mc/mb/mf`）。
期间曾因字节码插入顺序错误导致 b1.7.3 启动 VerifyError，已修正并实机复测。

**附带**：补丁标记（`.cnpack_lang`）加上启动器 versionCode —— **启动器升级后自动为
已安装的远古版本重新注入最新补丁**，不再需要删除版本重装。

**已验证**：b1.9-pre5 选项界面（音乐: 100% / 音效: 100% / 鼠标反转: 关 / 灵敏度: 100% /
视场角: 极小 / 难度: 普通）与 b1.7.3 选项界面全部正常；1.20.6 高版本回归无影响。


### 1.3.4（versionCode 334 · 2026-09-28）

**远古版本界面文本「按版本适配」** ✓

各版本游戏自己用的英文就不一样，之前所有版本共用一份中文表，导致低版本会显示新版本的说法。逐个版本核对后按版本适配：

| 版本 | 草 | 石台阶 | 模组 / 材质包 |
|---|---|---|---|
| b1.6 系、b1.7.3 系（含改名版）| 草 | 石台阶 | 模组与材质包 |
| b1.8 / b1.8.1 / b1.9-pre2~pre5 | 草方块 | 圆石台阶 | 模组与材质包 |
| 1.0 / b1.9-pre6 | 草方块 | 圆石台阶 | 材质包 |

做法是**一份主表 + 只列差异键的小覆盖**（`lang_over/over_b16.lang`、`over_b18.lang`），注入时按行合并 —— 不用维护多份完整语言文件。
依据：逐个版本对比原版语言文件，键集合是递增的、旧键都保留，真正含义变过的只有上面这几个。

**补全全部未翻译文本（共 49 处）** ✓

- 游戏内：粒子效果（粒子效果 / 全部 / 减少 / 最少）、高草三态（灌木 / 草 / 蕨）、龙蛋、床提示
- 游戏内成就：1.0 全部成就（钻石！/ 我们需要再深入些 / 见鬼去吧 / 与火共舞 / 本地酿造厂 / 结束了？/ 结束了。/ 附魔师 / 赶尽杀绝 / 图书管理员）+「狙击手的对决」
- 启动器：关于页说明、分类名（诅咒 / 模组加载器 / 体验优化）、鼠标键位（左键 / 右键 / 中键）、检查更新失败等提示

**修复一个注入缺陷** ✓

`1.0.0-rc1` / `1.0.0-rc2-1649` / `1.0.0-rc2-1656` 这些**候选版**曾被误判为正式 1.0，往它们的游戏文件里写入了本不该有的类。现改为精确识别版本号；`b1.8-pre2` 这类预发布版也不再被误处理。

**外观**：新用户默认背景改为「经典图片」，动态轮播改由「网络」选项承载。

### 1.3.3（versionCode 333 · 2026-09-27）

**中文界面新增 b1.9 全系列** ✓

本版把 **b1.9 全系 5 个版本**的中文补丁做通了（此前这些版本完全没有中文）。
这 5 个版本的 FontRenderer 混淆名**逐版不同**，必须逐版对应：

| 版本 | FontRenderer 混淆名 |
|---|---|
| b1.9-pre2 | `lf` |
| b1.9-pre3-1402 | `ls` |
| b1.9-pre4-1415 | `mc` |
| b1.9-pre5 | `mb` |
| b1.9-pre6 | `mf` |

**实机验证** ✓：pre2 / pre5 / pre6 主菜单五个按钮全部正常显示中文（单人游戏 / 多人游戏 / 模组与材质包 / 选项 / 退出游戏），字号与英文协调、居中正确。

**本版修掉的问题** ✓

1. **启动崩溃 `NoClassDefFoundError: co`** —— 注入时 `isPatchedEntry` 漏排除 b1.9/b1.6 分支，把游戏自己的原生类当补丁类删掉了。
2. **中文一个字都不显示** —— 高度算法 `fh = (gw >>> 4) - 1` 在中文（`glyph_sizes` 值为 `0x0F`）时算出 **-1**，字形退化成 1 像素横条。
3. **每个字右边多一条竖线** —— 绘制宽度用了整整一格（16px），采到了隔壁格的像素（原版用 `7.99` 就是防这个）。
4. **字大得离谱、挤成一团** —— 原版字体纹理是 128×128、每格 8×8，中文点阵是 256×256、每格 16×16，**必须缩一半**画成 8×8。
5. **改小后只剩偏旁** —— UV 跟着屏幕尺寸一起减半了。**UV 跨度要恒取整格 16，只有屏幕跨度才是 7.99**。
6. **「选项」按钮旁出现乱字符** —— `menu.options=选项...` 的 3 个 ASCII 句点落在原版纹理的空白格上，采到错误像素。已改为中文省略号（走 CJK 字形页）。
7. **FOV 选项显示成 `options.fov` 键名** —— 语言文件缺 `options.fov` / `options.fov.min`，已补（视场角 / 极小）。

**1.3.5 已修复上面遗留的「值部分重叠」**：根因是中英混排时西文字符在中文点阵纹理上取字形（详见下方 1.3.5 段）。
- b1.9-pre3-1402 / pre4-1415 未做实机启动验证（pre2 / pre5 / pre6 已验证，三者共用同一套补丁逻辑）。

### 1.3.2（versionCode 332 · 2026-09-27）

**中文界面新增 b1.6 全系列** ✓

| 系列 | 版本 | FontRenderer 混淆名 |
|---|---|---|
| **b1.6 系** | b1.6 / b1.6.1 / b1.6.2 / b1.6.3 / b1.6.4 / b1.6.5 / b1.6.6 | `se` |

这 **7 个版本的 `se.class` 字节完全相同**（SHA1 `d5ff012e31b3`）→ **一份补丁通用** ✓

**实机验证** ✓：b1.6.6 主菜单全中文（`单人游戏` / `多人游戏` / `模组与材质包` / `选项...` / `退出游戏`）

**目前支持中文的远古版本**

| 系列 | 版本 | 混淆名 |
|---|---|---|
| b1.7.3 系 | b1.7.3 / b1.7.3ml / b1.7.3bc … | `sj` + `co` + QclLangScreen |
| b1.8 系 | b1.8 / b1.8.1 | `kh` |
| **b1.6 系** | **b1.6 / b1.6.1 ~ b1.6.6** | **`se`（本版新增）** |
| 1.0 正式版 | 1.0 / 1.0.0 | `abe` |
| **b1.9 全系（1.3.3 新增）** | **b1.9-pre2 / pre3-1402 / pre4-1415 / pre5 / pre6** | **`lf` / `ls` / `mc` / `mb` / `mf`（逐版不同）** |

**本版摸清的关键机制**（供后续扩版本参考）✓
- **`font.txt` 不是"字宽表"，它就是「字符表本身」**：
  b1.7.3 的 `ChatAllowedCharacters`、b1.9/1.0 的 `SharedConstants` **都是启动时读 `/font.txt` 拼接出字符表**。
  所以注入我们的 `font.txt`（12241 字节、含 4064 个字符含中文）就等于**换掉了整个字符表** ——
  **绝不能为了"保留原版英文"而不注入它**，那样字符表只剩 144 个 ASCII，中文查不到 → 界面全空白。
- **`isPatchedEntry` 的跳过名单必须带版本**：混淆名每版重新分配（同名不同物）——
  例：`sj` 在 b1.7.3 是 FontRenderer，在 b1.9-pre6 里却是别的原生类，误跳过会 `NoClassDefFoundError`。

**说明**
- 首次启动会在初始化完成后自动注入中文（**不用重装游戏**）✓
- 急着玩的话：在启动器里切换一次语言，或重启一次启动器让它补上 ✓

### 1.3.1（versionCode 331 · 2026-09-24）

**中文界面扩到更多远古版本** ✓
- 新增 **b1.8 / b1.8.1**（两版 FontRenderer 字节完全相同，一份补丁通用）
- 新增 **1.0 正式版**（Mojang 的 id 是 `1.0`，RetroMCP 里叫 `1.0.0`）
- 加上原有 **b1.7.3 系**，目前共 4 个版本是完整中文界面

**实现方式（本版改用正确路线）** ✓
- 用 **RetroMCP 反编译「该版本自己的源码」**再打补丁，不是拿 b1.7.3 的补丁跨版本重映射 ——
  后者会因目标版映射表缺 b1.7.3 的 MCP 方法名而残留未映射符号，运行时直接 `NoSuchMethodError` 冻结
- 每个补丁都过双重校验：① `func_` 残留必须为 0 ② 与原版逐方法对比必须**全覆盖**

**修复的严重问题** ✓
- **混淆名「同名不同物」导致原生类被误删**：同一个文件名在不同版本是完全不同的类
  （`sj` 在 b1.7.3 是 FontRenderer，在 b1.8 是 WorldGenCactus；`co` 在 b1.7.3 是 GuiOptions，在 b1.8 是 BlockStone）。
  旧逻辑按文件名无条件跳过，会把目标版本自己的原生类删掉 → `NoClassDefFoundError` → 游戏起不来。现在跳过逻辑带版本判断。
- **语言文件不再整目录跳过**（保住 1.1 的 `languages.txt`，否则 1.1 语言管理器会 NPE 冻结）
- **「不检查游戏文件」只对支持中文的版本自动开**，不再动其他版本的设置
- **legacy（1.6 以前）资源索引里的占位条目（`READ_ME_I_AM_VERY_IMPORTANT` 等）在任何源都是 404**，
  以前会让整批资源下载判失败；现在跳过不判失败（HMCL 同款做法）

### 1.3.0（versionCode 330 · 2026-09-23）

**远古版本（b1.7.3 系）自带中文** ✓
- 字模用的是 **Mojang 官方中文点阵**（1.5.2 的 `glyph_XX.png` + `glyph_sizes.bin` 原样搬）
- 渲染照官方做法：**16×16 字形只画 8px 高** → 中英等高、不溢出、不糊
- 界面文本全量翻译（341 + 71 条）
- 语言只有两项：**简体中文 / English** —— 可在「启动器设置 → 远古版本汉化语言」改，也能在游戏里的**选项 → 语言…** 改（照 1.5.2 的入口做的，选中后立刻生效）

**自动注入（不用重装游戏）** ✓
- 下载页 / 归档列表安装完即打；**早就装好的版本**，启动器开起来会自己补 ✓
- 版本识别**优先读版本 json 里的真 id**（玩家把目录改名也认得出 ✓）
- 远古版本装完自动打开「不检查游戏文件」→ 不会再覆盖你改过的本体、不会再自动重下音乐音效 ✓

**捆绑的 bug 修复**：点取消还在后台下载 / Finalizer 关 ZipFile 报 EIO 导致崩溃 / 下载页切版本后仍提示不支持 / 模组详情页图标一直白 ✓

## 构建

```bash
export JAVA_HOME=/path/to/jdk-17
./gradlew :QCL:assembleRelease
# 产物：QCL/build/outputs/apk/release/QCL-release.apk
```

- 环境：Gradle 7.3.3 / JDK 17 / NDK 27.3.13750724 / compileSdk 34 / minSdk 26
- 签名：请**自备** keystore（仓库不包含签名密钥），在 `QCL/build.gradle` 中配置

### 运行库（已内置）
`QCL/src/main/assets/app_runtime/java/` 已包含全部常用 Java 运行时，**克隆仓库即可完整构建，不需要再从任何 Release 附件补包**。

每个运行时目录里都是与 FCL 同款的架构分卷（`bin-<架构>.tar.xz` + `universal.tar.xz` + `version`）：

| 仓库目录 | Java 运行时 | 架构分卷 | 目录体积 | 设备端解压到 |
|---|---|---|---|---|
| `jre8/` | Java 8 | arm / arm64 / x86 / x86_64 + universal | 27.3 MB | `default` |
| `jre17/` | Java 17 | arm / arm64 / x86 / x86_64 + universal | 38.3 MB | `JRE17` |
| `jre21/` | Java 21 | arm / arm64 / x86 / x86_64 + universal | 46.3 MB | `JRE21` |
| `jre25/` | Java 25 | arm / arm64 / x86_64 + universal（**无 x86**） | 49.0 MB | `JRE25` |

- 四个运行时的内容与 FCL 的 `FCL/src/main/jreAssets/app_runtime/java/` **逐字节一致**（23 个文件中 22 个 md5 完全相同；唯一差异是 `jre8/version` 的版本计数 `13` → `14`，QCL 用它触发设备端重新解压）。
- **单文件最大 32.8 MB**（`jre25/universal.tar.xz`），远低于 GitHub 单文件 100 MB 硬上限，所以 **23 个文件全部已入库**。
- 早先那个 121 MB 的 `lib/modules` 单文件已不存在 —— 它现在被压缩进 `universal.tar.xz`（32.8 MB）。**`JRE25-runtime.zip` 附件已作废，不需要了。**
- Java 25 没有 x86 分卷（上游未提供）；在 x86 设备上安装器会直接跳过 Java 25。

## 开源许可

- 本项目以 **GNU GPL-3.0** 授权，全文见 [`LICENSE`](LICENSE)。发布（包括 APK）时必须同时提供完整对应源码。
- 第三方组件与各自许可、署名见 `THIRD_PARTY_NOTICES.md`

### 特别鸣谢

1.1.1 起，QCL 的启动 / 渲染 / 输入 / Java 运行时等核心链路，**参照并借用了 FCL（FoldCraftLauncher）的开源代码与设计思路**自研实现，在此特别致谢。

| 项目 | 作者 | 用途 |
|---|---|---|
| HMCL-PE | Tungs（bilibili 18115101） | 本项目的历史来源（1.1.0 及更早版本的代码基础） |
| PojavLauncher | PojavLauncherTeam / Amethyst-Android | JVM 启动与 LWJGL 移植 |
| Terracotta | BurningTNT | 多人联机 |
| LWJGL / GL4ES / OpenAL / OpenJDK | 各自作者 | 图形、音频与运行时 |
| BMCLAPI | bangbang93 | 国内下载镜像 |
| **FoldCraftLauncher (FCL)** | **[FCL-Team](https://github.com/FCL-Team/FoldCraftLauncher)** | **1.1.1 起启动 / 渲染 / 输入 / 运行时方案的参照** |

> ⚠️ 关于 FCL：QCL 在启动 / 渲染 / 输入 / Java 运行时等核心链路的实现上，
> **参照并借用了 FCL 的开源代码与设计思路**。FCL 以 GPL-3.0 授权，其源码与许可详见其官方仓库。
> 在此对其作者与社区致以诚挚谢意。

#### 特别感谢 WEEB123321

QCL 能从 HMCL-PE 里独立出来，WEEB123321 是最初提出这件事的人。他给出的两条理由——
不独立就拿不到赞助（功劳都算在上游头上）、以及法律风险——也正是 QCL 后来坚持自己走的根子。
落地就是两步：**1.0.4 改名**（模块 HMCLPE → QCL、包名 `com.tungsten.hmclpe` → `com.qcl.launcher`、项目定名 Quanta Craft Launcher），
**1.1.1 彻底移除 HMCL-PE 底层**（启动 / 渲染 / 输入 / 运行时改为自研）。

他也给过实打实的技术反馈：PR #1 / issue #1 报出 `distributionUrl` 被写成 `file:///C:/Users/...` 本地绝对路径（别的机器直接构建不了）、
CI 五处失效、`ZipTools` 的 Zip Slip、`PatchMerger` 比较器写错等真问题，后来都逐条修掉了。

另外，他也是社区版 **QCL-CE 的作者**——`WEEB123321/QCL-QCL-CE` 由他本人创建与维护，
是此前**经授权**制作的社区派生版本，包名 `com.qcl.launcher.ce`，可与官方版共存；这里一并致谢。

## 免责声明
本项目不包含 Minecraft 游戏本体与资源，使用需自备正版账号（或自建离线账号）。
多人联机功能仅限中国大陆地区使用。
