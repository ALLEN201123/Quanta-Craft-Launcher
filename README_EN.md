<div align="center">
    <img width="88" src="icon.png"></img>
</div>

> **📦 This project is archived** (QCL 1, final version 1.7.6).
> Development continues in the second generation: [**QCL2 · Quanta Craft Launcher 2**](https://github.com/ALLEN201123/QCL2).
> QCL2 includes a "migrate from QCL 1" tool that brings over game versions, saves and resources; this repository and its Releases remain available for reference.

<h1 align="center">QCL · Quanta Craft Launcher</h1>
<h3 align="center">An Android launcher for Minecraft: Java Edition</h3>

<div align="center">

[![License](https://badgen.net/badge/License/GPL-3.0/blue)](LICENSE)
![Platform](https://badgen.net/badge/Platform/Android%208.0%2B/green)
![Version](https://badgen.net/badge/Version/1.7.6%20%2F%20378/orange)
![Java](https://badgen.net/badge/Java/8%2F17%2F21%2F25/red)

</div>

🌍 **Language**
[简体中文](./README.md) | English

---

> ✨ **About**
> Quanta Craft Launcher (QCL) is an Android launcher for Minecraft: Java Edition. It focuses on making **ancient versions (pre-classic → beta → RC)** installable and launchable, while supporting the latest 26.x versions as well. Since 1.1.1 the launch / render / input / Java-runtime pipeline has been self-built, with [FCL](https://github.com/FCL-Team/FoldCraftLauncher) as a reference.

---

## 🚀 Features

✅ **All versions**
- From **pre-classic / classic / indev / infdev / alpha / beta / RC** up to **26.x**
- Ships **258 archived ancient builds** from the archaeological community (builds that were never archived cannot be provided)
- Loaders: Forge / NeoForge / Fabric / Quilt / Cleanroom / Legacy Fabric / ModLoader / Babric

⚙️ **Highlights**
- **Bundled Java runtimes** (Java 8 / 17 / 21 / 25), auto-selected by device ABI and version requirement
- **Switchable renderers** (hold the launch button): Krypton Wrapper (default) / Holy-GL4ES / Zink / VirGL / Freedreno / VGPU / MobileGlues (bundled)
- **Virtual mouse + custom control layout**; separated aiming and mining touch handling (1.7.5 rewrote the view pipeline)
- **Save management**, including indev / infdev save round-trip, import and export
- **Download center**: versions, mods, resource packs, modpacks, shaders and worlds
- **On-device server hosting**: create / start / view logs / control a server (separate `:server` process)
- **Accounts**: Microsoft login, offline accounts, third-party external login (authlib-injector)
- **Theming**: custom wallpaper, light / dark themes, accent colors, 3D skin preview

---

## 🎮 Screenshots

<div align="center">
  <a href=".github/images/qcl-home-day.png"><img src=".github/images/qcl-home-day.png" width="30%" alt="QCL light home screen"></a>
  <a href=".github/images/qcl-home-night.png"><img src=".github/images/qcl-home-night.png" width="30%" alt="QCL dark home screen"></a>
  <a href=".github/images/qcl-indev-zh-menu.png"><img src=".github/images/qcl-indev-zh-menu.png" width="30%" alt="Minecraft Indev main menu in Simplified Chinese"></a>
</div>

<p align="center"><sub>Light home · Dark home (QCL 1.7.6 UI previews) · Minecraft Indev Chinese main menu (captured with an earlier QCL version)</sub></p>

---

## 📥 Download

Get installers from [GitHub Releases](https://github.com/ALLEN201123/Quanta-Craft-Launcher/releases/latest) and **pick the APK for your device architecture**:

| ABI | Target |
|---|---|
| **arm64** | Most 64-bit Android phones (recommended) |
| **arm** | Older 32-bit devices |
| **x86_64** | 64-bit x86 emulators (MuMu, etc.) |
| **x86** | 32-bit x86 emulators |
| **universal** | When unsure (larger; emulators may pick the wrong ABI) |

- Latest stable release: **[1.7.6](https://github.com/ALLEN201123/Quanta-Craft-Launcher/releases/tag/v1.7.6)** (versionCode 378)
- Package `com.qcl.launcher`, Android 8.0+ (minSdk 26); back up important worlds before upgrading

---

## 📝 Release notes

### 1.7.6 (current stable)

- Reworked home: navigation, announcements and launch area; two-column navigation on short displays
- Refreshed light/dark colors, version list, settings, dialogs and button states
- Fixed lost download progress, cancelling affecting other task groups, and stale listeners
- Instance renames keep extra JSON / JAR and saves; fixed stale list write-back when switching folders
- Loader detection follows the actual launch config; small-screen download filters scroll
- Classic layout keeps its central 3D character and bottom version picker

### 1.7.5

- Fixed large camera jumps when leaving the pause screen or opening/closing the inventory
- Hold to mine with one finger and swipe to look with another; movement of the mining finger no longer adds to the swipe
- Fixed pointer reordering, stuck joystick input, repeated custom button presses, duplicate hardware keyboard events and stale gestures
- Improved error handling during startup, surface recreation and renderer initialization

> Per-version changelogs are published on [GitHub Releases](https://github.com/ALLEN201123/Quanta-Craft-Launcher/releases); this page does not list every version.

### Recent highlights

- **[1.7.6](https://github.com/ALLEN201123/Quanta-Craft-Launcher/releases/tag/v1.7.6)**: Redesigned mobile UI and download manager. Now available.
- **1.7.5**: camera & multitouch fixes
- **1.7.3**: FCL-style download panel, install-success dialog for archived versions, auto-refresh and color fixes for the version list
- **1.7.2**: fixed corrupted colors on ancient versions (gl4es / Krypton `GL_C3F_V3F` vertex count)
- **1.7.0**: fixed 11w49a / 11w50a / 12w01a launch (language code casing), support for 26.4
- **1.6.6**: on-device server hosting (vanilla / Paper / Purpur / Fabric / Quilt / Forge / NeoForge), multiplayer and console

---

## ❓ FAQ

**Why are there multiple APKs?**
Different devices have different ABIs. Pick the matching single-ABI build; emulator users should pick x86_64.

**Where do I see what changed in each version?**
[GitHub Releases](https://github.com/ALLEN201123/Quanta-Craft-Launcher/releases).

---

## 🛠 Build

```bash
export JAVA_HOME=/path/to/jdk-17
./gradlew :QCL:assembleRelease -Darch=arm64
# output: QCL/build_alt/outputs/apk/release/QCL-release-<version>-<abi>.apk
```

- Toolchain: Gradle 7.3.3 / **JDK 17** / NDK 27.3.13750724 / compileSdk 34 / minSdk 26
- Signing: release builds read signing inputs from environment variables (`QCL_SIGN_STORE` / `QCL_SIGN_STORE_PASS` / `QCL_SIGN_ALIAS` / `QCL_SIGN_KEY_PASS`); the keystore is not committed
- Runtimes: `QCL/src/main/assets/app_runtime/java/` bundles Java 8 / 17 / 21 / 25

---

## 📜 License

Licensed under **[GNU GPL-3.0](LICENSE)**. Distributing an APK requires providing the corresponding source.

Third-party components and their licenses are listed in [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).

---

## 🤝 Credits

- [HMCL](https://github.com/HMCL-dev/HMCL) / [HMCL-PE](https://github.com/Tungs-HMCL/HMCL-PE): historical origin (code base of 1.1.0 and earlier)
- [PojavLauncher](https://github.com/PojavLauncherTeam/PojavLauncher) / [Amethyst-Android](https://github.com/AngelAuraMC/Amethyst-Android): JVM launch and LWJGL port
- [Boat](https://github.com/AOF-Dev/Boat): another launch backend and lwjgl2 port
- [FoldCraftLauncher (FCL)](https://github.com/FCL-Team/FoldCraftLauncher): reference for the launch / render / input / runtime architecture since 1.1.1
- [Terracotta](https://github.com/burningtnt/Terracotta) + [EasyTier](https://github.com/EasyTier/EasyTier): multiplayer networking
- [GL4ES](https://github.com/ptitSeb/gl4es) / [NG-GL4ES](https://github.com/ShirosakiMio/NG-GL4ES): OpenGL → GLES translation
- [authlib-injector](https://github.com/yushijinhun/authlib-injector): third-party authentication
- [BMCLAPI](https://bmclapi2.bangbang93.com/): download mirror

---

## ⚠️ Disclaimer

- QCL is an independent third-party project, not affiliated with, endorsed by, or authorized by Mojang Studios or Microsoft.
- Multiplayer (Terracotta) is restricted to mainland China.
