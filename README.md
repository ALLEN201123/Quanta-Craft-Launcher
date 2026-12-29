<div align="center">
    <img width="88" src="icon.png"></img>
</div>

> **📦 本项目已归档**（一代 QCL，1.7.6 为最后版本）。
> 后续开发请前往二代：[**QCL2 · Quanta Craft Launcher 2**](https://github.com/ALLEN201123/QCL2)。
> 二代内置「从一代迁移」，可继承一代的游戏版本、存档与资源；本仓库代码与 Releases 保留仅供查阅。

<h1 align="center">QCL · Quanta Craft Launcher</h1>
<h3 align="center">量子方块启动器 — Android 上的 Minecraft: Java Edition 启动器</h3>

<div align="center">

[![License](https://badgen.net/badge/License/GPL-3.0/blue)](LICENSE)
![Platform](https://badgen.net/badge/Platform/Android%208.0%2B/green)
![Version](https://badgen.net/badge/Version/1.7.6%20%2F%20378/orange)
![Java](https://badgen.net/badge/Java/8%2F17%2F21%2F25/red)

</div>

🌍 **语言**
简体中文 | [English](./README_EN.md)

---

> ✨ **项目简介**
> 「Quanta Craft Launcher（QCL，量子方块启动器）」是一个 Android 平台的 Minecraft: Java Edition 启动器。重点是把**远古版本（pre-classic → beta → RC）能不能装、能不能启动**做透，同时一路支持到最新的 26.x。启动 / 渲染 / 输入 / Java 运行时代码自 1.1.1 起自研，以 [FCL](https://github.com/FCL-Team/FoldCraftLauncher) 为参照。

---

## 🚀 核心特性

✅ **全版本支持**
- 从 **pre-classic / classic / indev / infdev / alpha / beta / RC** 到最新 **26.x** 都能装、能启动
- 内置 **258 条考古社区已归档的远古版本**归档（社区未归档的版本无法提供）
- 支持加载器：Forge / NeoForge / Fabric / Quilt / Cleanroom / Legacy Fabric / ModLoader / Babric

⚙️ **功能亮点**
- **内置多版本 Java 运行时**（Java 8 / 17 / 21 / 25），按设备 ABI 与版本所需自动选择，不需要再自己装 JRE
- **渲染器可切换**（长按启动键）：Krypton Wrapper（默认）/ Holy-GL4ES / Zink / VirGL / Freedreno / VGPU / MobileGlues（已内置）
- **虚拟鼠标 + 自定义按键布局**：按键/摇杆可编辑，瞄准与挖掘分离的多指触摸控制（1.7.5 重做视角链路）
- **存档管理**：远古版本（indev / infdev）存档闭环、存档导入导出
- **下载中心**：版本、模组、资源包、整合包、光影、世界分页浏览与安装
- **开服**：手机上直接创建 / 启动 / 看日志 / 控制服务端（独立 `:server` 进程）
- **账号**：微软正版登录、离线账号、第三方外置登录（authlib-injector）
- **主题**：背景图可自定义、深浅色主题、主题色、3D 皮肤预览

---

## 🎮 使用截图

<div align="center">
  <a href=".github/images/qcl-home-day.png"><img src=".github/images/qcl-home-day.png" width="30%" alt="QCL 浅色首页"></a>
  <a href=".github/images/qcl-home-night.png"><img src=".github/images/qcl-home-night.png" width="30%" alt="QCL 深色首页"></a>
  <a href=".github/images/qcl-indev-zh-menu.png"><img src=".github/images/qcl-indev-zh-menu.png" width="30%" alt="Minecraft Indev 中文主菜单"></a>
</div>

<p align="center"><sub>浅色首页 · 深色首页（QCL 1.7.6 界面预览）· Minecraft Indev 中文主菜单（早期 QCL 运行截图）</sub></p>

---

## 📥 下载

从 [GitHub Releases](https://github.com/ALLEN201123/Quanta-Craft-Launcher/releases/latest) 下载安装包，**按设备架构选包**：

| 架构 | 适用设备 |
|---|---|
| **arm64** | 常见 64 位安卓手机（首选） |
| **arm** | 老 32 位设备 |
| **x86_64** | 64 位 x86 模拟器（MuMu 等） |
| **x86** | 32 位 x86 模拟器 |
| **universal** | 不确定架构时使用（体积较大，模拟器上可能选错 ABI） |

- 最新正式版：**[1.7.6](https://github.com/ALLEN201123/Quanta-Craft-Launcher/releases/tag/v1.7.6)**（versionCode 378）
- 包名 `com.qcl.launcher`，Android 8.0+（minSdk 26）；建议升级前备份重要存档

---

## 📝 更新说明

### 1.7.6（当前正式版）

- 首页重做：分为导航、公告和启动区，矮屏采用双列导航，进入二级页后让出右侧空间
- 日夜配色、版本列表、设置、弹窗与按钮状态调整
- 修复下载进度丢失、取消时误操作其他任务组、旧界面监听残留
- 实例重命名保留额外 JSON / JAR 与存档；修复快速切换目录时旧列表回写
- 按实际启动配置识别加载器；小屏下载筛选可滑动
- 经典排版保留中央 3D 人物与底部版本选择

### 1.7.5

- 修复退出 ESC 暂停界面、打开/关闭背包时镜头突然大幅偏转的问题
- 一指长按挖掘、另一指滑屏转向时，挖掘指的小幅移动不再叠加到视角；松开转向指可继续挖掘
- 修正多指换位、摇杆松开、自定义按键连点、实体键盘重复输入和切回游戏时的残留操作
- 改进游戏启动、窗口恢复和部分渲染后端的错误处理

> 逐版本更新日志统一发布在 [GitHub Releases](https://github.com/ALLEN201123/Quanta-Craft-Launcher/releases)，本页不逐版罗列。

### 近期重要更新

- **[1.7.6](https://github.com/ALLEN201123/Quanta-Craft-Launcher/releases/tag/v1.7.6)**：手机界面与下载管理重做，已正式发布。
- **1.7.5**：视角与多指操作修复（ESC / 背包镜头跳变、挖掘转向分离、输入残留）
- **1.7.3**：下载管理面板 FCL 化、归档版安装成功弹窗、版本列表自动刷新与配色修复
- **1.7.2**：远古版本（Classic 等）色块 / 天空三角乱色修复（重编 gl4es / Krypton 的 `GL_C3F_V3F` 顶点数）
- **1.7.0**：`11w49a` / `11w50a` / `12w01a` 快照启动修复（语言码大小写）、支持 26.4
- **1.6.6**：手机开服（原版 / Paper / Purpur / Fabric / Quilt / Forge / NeoForge）+ 联机 / 控制台

---

## ❓ 常见问题

**Q：为什么有多个 APK？**
A：不同设备 ABI 不同，下载时选对应架构的单架构包，模拟器用户选 x86_64。

**Q：在哪里看每个版本改了什么？**
A：以 [GitHub Releases](https://github.com/ALLEN201123/Quanta-Craft-Launcher/releases) 为准；release 说明里写有该版全部变更。

---

## 🛠 构建

```bash
export JAVA_HOME=/path/to/jdk-17
./gradlew :QCL:assembleRelease -Darch=arm64
# 产物：QCL/build_alt/outputs/apk/release/QCL-release-<版本>-<abi>.apk
```

- 环境：Gradle 7.3.3 / **JDK 17** / NDK 27.3.13750724 / compileSdk 34 / minSdk 26
- 签名：发布构建从环境变量读取签名信息（`QCL_SIGN_STORE` / `QCL_SIGN_STORE_PASS` / `QCL_SIGN_ALIAS` / `QCL_SIGN_KEY_PASS`），签名密钥不入库
- 运行库：`QCL/src/main/assets/app_runtime/java/` 已内置 Java 8 / 17 / 21 / 25 运行时，克隆即可完整构建

---

## 📜 开源协议

本项目采用 **[GNU GPL-3.0](LICENSE)** 授权。分发 APK 时须同时提供对应源码。

第三方组件与各自许可、署名见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)。

---

## 🤝 贡献与致谢

### 相关项目

- [HMCL](https://github.com/HMCL-dev/HMCL) / [HMCL-PE](https://github.com/Tungs-HMCL/HMCL-PE)：历史来源（1.1.0 及更早版本的代码基础）
- [PojavLauncher](https://github.com/PojavLauncherTeam/PojavLauncher) / [Amethyst-Android](https://github.com/AngelAuraMC/Amethyst-Android)：JVM 启动与 LWJGL 移植
- [Boat](https://github.com/AOF-Dev/Boat)：另一套启动后端与 lwjgl2 移植
- [FoldCraftLauncher (FCL)](https://github.com/FCL-Team/FoldCraftLauncher)：1.1.1 起启动 / 渲染 / 输入 / 运行时方案的参照
- [Terracotta](https://github.com/burningtnt/Terracotta) + [EasyTier](https://github.com/EasyTier/EasyTier)：多人联机与组网
- [GL4ES](https://github.com/ptitSeb/gl4es) / [NG-GL4ES](https://github.com/ShirosakiMio/NG-GL4ES)：OpenGL → GLES 转换层
- [authlib-injector](https://github.com/yushijinhun/authlib-injector)：第三方认证
- [BMCLAPI](https://bmclapi2.bangbang93.com/)：国内下载镜像

### 特别感谢 WEEB123321

QCL 能从 HMCL-PE 里独立出来，WEEB123321 是最初提出这件事的人。他也给过实打实的反馈（CI 修复、Zip Slip、PatchMerger 比较器写错等），并维护经授权的社区派生版 QCL-CE，在此一并致谢。

---

## ⚠️ 免责声明

- QCL 是独立第三方项目，与 Mojang Studios、Microsoft 没有关联、背书或官方授权。
- 多人联机功能（Terracotta）仅限中国大陆地区使用。
