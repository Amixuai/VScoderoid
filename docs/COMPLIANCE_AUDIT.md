# VScoderoid - Implementation & Compliance Audit Report

Against the Master Development Specification, Part 01 to Part 10 and the Final Acceptance Criteria  
Date: 28 November 2026  
Repository: Amixuai/VScoderoid

## How to read this report

- **Implemented**: Code exists in the repository AND the user's phone showed it working, or it is a design/rule that holds by inspection.
- **Partially Implemented**: Code exists but was not seen working on a device, or only part of the requirement is covered.
- **Modified**: Built differently from the specification on purpose; the change and the reason are given.
- **Not Implemented**: Nothing exists for it, or it is a test/measurement that was not done.

### Evidence used (all of it)

- The user ran the GitHub Actions build and the APK built (user report).
- The app installed and opened; the storage permission screen and first-run setup completed (user report: 'build ho gaya, open bhi ho gaya, sab chij sahi chala').
- Screenshot (6:29): the VS Code workbench running in the WebView, remote name 127.0.0.1:8080, Extensions view with 21 installed extensions, status bar, and the Android key bar at the bottom.
- Screenshot of an earlier build's error screen: its log line 'Workspace OK at /storage/emulated/0/.Vscoderoid; file watcher events: true' (device proof of the workspace self-test).
- User statements: Open Folder did not use the public folder; extension search was slow but is now fixed.

### Limits of the author

- No Android phone, no internet access, no Gradle and no Kotlin compiler were available to me while writing this report or the code. I never compiled or ran the app myself.
- Therefore 'Implemented' in this report means: the code exists AND the user's phone showed it working. Code that exists but was not seen working is 'Partially Implemented'.
- The newest zip (manual-tools policy, server supervisor, thermal watcher, metrics, R8 release build, Open Folder changes) has not been confirmed on the phone, so everything that depends only on it is not marked 'Implemented'.

### Totals

299 requirements: 57 Implemented, 162 Partially Implemented, 2 Modified, 78 Not Implemented.

## Note A - Part 01 and 02: infrastructure components

| Component | Decision | Why |
|---|---|---|
| Debian 13 ARM64 rootfs | Included | Linux base for terminal, apt, git, Python, Node.js and code-server. |
| PRoot (+ loader, libtalloc, libandroid-shmem) | Included, bundled in the APK as native libraries | Runs Debian without root; Android 10+ only runs binaries from the native library directory. Taken from the Termux package repository at CI time. |
| Termux app / Termux packages | Removed as an app | The user must not install or configure Termux; PRoot is bundled instead. |
| Termux:X11 and any display server | Removed | The UI is a web page in a WebView; an X server would add storage and RAM for no capability the spec requires. Capability lost: Linux GUI apps. |
| Graphics/GPU stack (Mesa, Vulkan, Turnip, Zink, VirGL, llvmpipe) | Removed | Nothing renders through X11. The WebView uses Android's own GPU compositing. |
| code-server | Included (primary engine) | Fixed by the spec: VS Code web workbench, Extension Host, terminal UI, debugger UI. |
| Android WebView | Included (frontend) | Shows code-server over 127.0.0.1. |
| VSCodium Desktop / Electron / Chromium bundle | Not included | Spec forbids a second IDE engine without a proven shortfall in code-server. |
| OpenVSCode Server | Not included | Same reason. |
| Node.js (official ARM64 build) | Included | The spec's example 'npm install express' needs it. Duplicate of code-server's bundled Node (not removed). |
| Python 3 + pip + venv, git, OpenSSH client, curl, zip/unzip | Included | Spec examples (pip install) and Git integration need them. |
| GCC/G++, Clang, CMake, Ninja, JDK, Gradle, Maven, Go, Rust, PHP, Ruby, .NET | Not installed (earlier builds did install them) | Spec Part B: user installs them manually. |
| Box64, Box86, FEX-Emu, QEMU user mode | Not included | ARM64-native first; no proven need. |
| Android SDK/NDK | Not included | Google's SDK build tools are x86-64 only; the spec leaves SDKs to the user. |

## Note B - Part 03: how offline operation is meant to work

- code-server serves the whole workbench from the phone at 127.0.0.1:8080. The WebView talks only to that address; the network security config (`app/src/main/res/xml/network_security_config.xml`) allows clear-text HTTP to 127.0.0.1 and localhost and nothing else.
- code-server is started with --disable-update-check and --disable-telemetry so start-up makes no network calls of its own. Marketplace and package downloads are the user's actions.
- Server state and WebView are handled separately. `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt` superviseServer() waits for the code-server process; if it exits it shows 'Restarting editor', restarts it (up to 5 times, growing delay) and sets the state back to READY. `app/src/main/kotlin/com/vscoderoid/app/MainActivity.kt` render() then logs in again and reloads the last folder. `app/src/main/kotlin/com/vscoderoid/app/MainActivity.kt` onReceivedError() retries a failed main-frame load after 1.5 s so the user does not stay on a browser error page.
- Edits are protected only by VS Code auto-save (files.autoSave afterDelay, written into the default settings by `app/src/main/assets/scripts/core.sh` for new installs). There is no custom hot-exit code.
- Honest limits: the 'Reconnecting' overlay is drawn inside the VS Code web page and the app does not change it. Whether it appears with internet off is unknown because no Airplane Mode test was run. First-time setup needs internet once.

## Note C - Part 04 and 06: measured sizes and readings

- Exact measured values requested by the spec: NONE EXIST. I had no APK, no phone and no profiler, so I will not give numbers. Any figure written here would be an estimate, which the spec forbids.
- What the repository records on the phone: /var/lib/vscoderoid/metrics.txt (apk_bytes, rootfs_bytes, first_setup_seconds, editor_startup_seconds, thermal_status_last), written by `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt` (writeMetric, measureStorageOnce, watchThermal).
- How to read them: open the terminal in the app and run: vscoderoid-info (`app/src/main/assets/scripts/info.sh`). It prints the recorded metrics, live Linux storage by folder, free memory and the biggest processes.
- APK download size: `.github/workflows/build.yml` prints the APK sizes in the step 'APK sizes' (ls -l) for the debug and the optional release build.
- Not collected by anything in the repo: idle/active/peak CPU, peak RAM, GPU rendering, app start-up time, extension search/install time, battery, offline start-up, reconnection recovery. These need Android Studio Profiler, Perfetto or Simpleperf on the phone.
- Please send the output of vscoderoid-info and the APK sizes; then this report can be updated with real numbers.

## Note D - Part 07: workspace storage and Android scoped storage

- Path: /storage/emulated/0/.Vscoderoid (hidden folder, with an empty .nomedia so the media scanner ignores it). Created and tested by `app/src/main/kotlin/com/vscoderoid/app/Workspace.kt` ensure() / selfTest() / watcherWorks() at every start; the device log showed the test passing.
- Inside Debian the folder is /workspace (bind mount in `app/src/main/kotlin/com/vscoderoid/app/Proot.kt`); the whole phone storage is /sdcard and other volumes /storage/<id>.
- Scoped storage challenge 1: since Android 11 an app can reach public storage freely only with the all-files-access permission (MANAGE_EXTERNAL_STORAGE). The app asks for it through Settings (`app/src/main/kotlin/com/vscoderoid/app/MainActivity.kt` askStorage()). This permission is not allowed for most Google Play apps, so the APK is meant for sideloading.
- Scoped storage challenge 2: shared storage (FUSE/sdcardfs) has no symlinks and no executable bit. So programs built inside /workspace cannot run, venv needs --copies, npm bin links are off, and Cargo builds in /root. These are Android rules, not bugs.
- Uninstall: files in public storage are not deleted by Android when an app is uninstalled, so projects should remain. This was NOT tested. After reinstalling, the user must grant all-files access again; the app then reuses the folder. Debian, extensions and tools are app-private and are rebuilt.

## Note E - Part 08: Open VSX and extensions

- Open VSX is code-server's own default marketplace. The repository contains no marketplace code, no cache, no proxy and no extension-host tuning.
- Search/install delays: nothing in this repository addresses them. The user reports they are fixed now; I cannot say why and do not claim the fix.
- Extension host stability: not investigated; no crash handling beyond the supervisor restarting the whole server.
- Install progress and errors: shown by VS Code's own Extensions UI; no custom code.
- Automatic installs: earlier builds installed about 19 extensions without asking. The latest code removes that and `app/src/main/assets/scripts/cleanup-ext.sh` uninstalls those extensions once. Not yet confirmed on the phone.
- Compatibility: not tested. Extensions that need desktop-only APIs, native binaries without linux-arm64 builds, or Microsoft-only licences (for example cpptools, Pylance) may not work; only a test shows which.

## PART 01 - Project vision and core architecture

_Requirements 1.x (vision), 2.x (Part A, automatic Android infrastructure) and 3.x (Part B, manual developer tools)._

### 1.1  Goal: a real, powerful, Laptop-class VS Code development environment on Android

1. **Status:** Partially Implemented
2. **How it was implemented:** code-server (the VS Code workbench) runs inside Debian 13 under PRoot. `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt` (runAll, startServer) launches it through `app/src/main/kotlin/com/vscoderoid/app/Proot.kt` (builder); `app/src/main/kotlin/com/vscoderoid/app/MainActivity.kt` shows it in a WebView at 127.0.0.1:8080.
3. **Rule compliance:** Yes: code-server + WebView + Debian ARM64.
4. **Deviations & technical justification:** Linux GUI desktop apps (X11) are not available and no Android SDK/NDK route exists. Reason: the spec itself fixes the code-server + WebView architecture (Part 02).
5. **Verification & pending work:** Editor loads on the phone. A full workflow (create a project, build it, debug it) was never tested.

### 1.2  Not only a code editor or HTML preview app

1. **Status:** Partially Implemented
2. **How it was implemented:** Real Debian userland (apt, dpkg, bash) in PRoot; code-server's integrated terminal runs inside it. No UI-only features exist: the Android 'Folder' button added earlier was removed from `app/src/main/kotlin/com/vscoderoid/app/MainActivity.kt`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Terminal and apt were not exercised by the user in any report. Not tested on a device.

### 1.3  User can create projects and manage files like on a laptop

1. **Status:** Partially Implemented
2. **How it was implemented:** VS Code Explorer on /workspace; the bind mount of /storage/emulated/0/.Vscoderoid to /workspace is built in `app/src/main/kotlin/com/vscoderoid/app/Proot.kt` (builder). `app/src/main/kotlin/com/vscoderoid/app/MainActivity.kt` (loginAndLoad) opens /workspace or the last opened folder.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** The user reported that Open Folder did not use the public folder; fixes (start folder, /sdcard bind, home shortcuts) are in the latest code and are untested.

### 1.4  User can write code

1. **Status:** Partially Implemented
2. **How it was implemented:** Monaco editor from code-server; settings defaults written by `app/src/main/assets/scripts/core.sh` (step 'Finishing setup').
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Editor visible on the phone; typing and saving were not specifically reported.

### 1.5  User can run terminal commands

1. **Status:** Partially Implemented
2. **How it was implemented:** code-server integrated terminal; processes run inside PRoot via `app/src/main/kotlin/com/vscoderoid/app/Proot.kt` (builder), shell setup in `app/src/main/assets/scripts/bashrc.sh`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** PRoot is not a VM: no FUSE, no systemd, no Docker.
5. **Verification & pending work:** Not tested on a device.

### 1.6  User can install extensions

1. **Status:** Partially Implemented
2. **How it was implemented:** Open VSX is code-server's default marketplace; no repo code is involved. Auto-install was removed (see 3.2).
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** The Extensions view opens on the phone. The user reported slow search earlier and said it is fixed now; nothing in this repo explains or changes that.

### 1.7  User can manage libraries

1. **Status:** Partially Implemented
2. **How it was implemented:** pip and venv installed by `app/src/main/assets/scripts/core.sh` (step 'Installing base tools'); Node.js + npm by step 'Installing Node.js'; /etc/pip.conf (break-system-packages) written by `app/src/main/kotlin/com/vscoderoid/app/RootfsInstaller.kt` (configure); npm bin-links disabled via env in `app/src/main/kotlin/com/vscoderoid/app/Proot.kt`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** npm bin-links are off because /workspace (shared storage) has no symlinks.
5. **Verification & pending work:** Not tested on a device.

### 1.8  User can use compilers

1. **Status:** Partially Implemented
2. **How it was implemented:** No compiler is preinstalled (Part B). The user installs them with apt; package lists are kept by `app/src/main/assets/scripts/core.sh` so apt install works immediately.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** Binaries built inside /workspace cannot be executed (no exec bit on shared storage); build outside it, e.g. /root.
5. **Verification & pending work:** Not tested on a device.

### 1.9  User can do real development and debugging

1. **Status:** Partially Implemented
2. **How it was implemented:** The VS Code debugger UI is part of code-server. No debug adapters are preinstalled by design.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** No debugging session was ever run. Not tested on a device.

### 1.10  Installation model split into automatic infrastructure (Part A) and manual developer tools (Part B)

1. **Status:** Partially Implemented
2. **How it was implemented:** Part A: `app/src/main/kotlin/com/vscoderoid/app/RootfsInstaller.kt`, `app/src/main/kotlin/com/vscoderoid/app/Proot.kt`, `app/src/main/assets/scripts/core.sh`. Part B: no code; the user runs apt/pip/npm. Earlier zips broke Part B (a background stage installed compilers/JDK/Go/Rust and 21 extensions). The latest code removes that stage and adds `app/src/main/assets/scripts/cleanup-ext.sh` to remove those extensions once.
3. **Rule compliance:** Yes in the latest code; No in earlier builds.
4. **Deviations & technical justification:** Reason for the earlier violation: I had planned a ready-made toolchain before the spec changed.
5. **Verification & pending work:** The latest zip has not been confirmed on the phone. Evidence of the old behaviour: screenshot showing 21 installed extensions.

### 2.1  Termux infrastructure

1. **Status:** Modified
2. **How it was implemented:** Termux is not installed. `scripts/fetch-proot.sh` downloads the ARM64 proot, its loader, libtalloc and libandroid-shmem from the Termux package repository at CI time and places them in app/src/main/jniLibs/arm64-v8a, where Gradle packages them as native libraries (`app/build.gradle.kts`: useLegacyPackaging). `app/src/main/kotlin/com/vscoderoid/app/Proot.kt` runs them.
3. **Rule compliance:** Yes: the spec allows removing a component if its capability stays.
4. **Deviations & technical justification:** Termux app replaced by a bundled PRoot; reason: no separate app for the user to install or configure, and Android 10+ only runs binaries from the native library directory.
5. **Verification & pending work:** CI fetched and packaged them and the app ran on the phone (user report).

### 2.2  Debian ARM64

1. **Status:** Implemented
2. **How it was implemented:** `app/src/main/kotlin/com/vscoderoid/app/Env.kt` (ROOTFS_URLS: official debuerreotype trixie arm64v8 rootfs, newest layout first) and `app/src/main/kotlin/com/vscoderoid/app/RootfsInstaller.kt` (ensureRootfs, extract with gzip/xz, configure). Progress via `app/src/main/kotlin/com/vscoderoid/app/Downloader.kt`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** The first release used a download address that returned 404 (Debian changed its layout). Fixed with several fallback addresses; the replacement address came from a search result, not from my own check.
5. **Verification & pending work:** On the phone Debian unpacked and the editor ran from inside it (user report). Which of the four addresses worked was not recorded.

### 2.3  PRoot

1. **Status:** Implemented
2. **How it was implemented:** `app/src/main/kotlin/com/vscoderoid/app/Proot.kt`: builder() (flags --link2symlink, --kill-on-exit, -0, --rootfs, bind mounts), prepare() (libtalloc symlink, fake /proc files), runScript().
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** PRoot comes from the Termux build (see 2.1).
5. **Verification & pending work:** Ran on the phone (user report).

### 2.4  Linux base environment

1. **Status:** Implemented
2. **How it was implemented:** `app/src/main/kotlin/com/vscoderoid/app/RootfsInstaller.kt` configure() writes resolv.conf, hosts, apt and dpkg config, pip.conf; `app/src/main/assets/scripts/core.sh` installs ca-certificates, curl, wget, git, openssh-client, zip/unzip, xz, python3/pip/venv, procps, less, nano.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** The first-run script completed on the phone, otherwise code-server would not exist (user report). Package list in the latest zip is not confirmed.

### 2.5  Termux:X11 (if needed)

1. **Status:** Not Implemented
2. **How it was implemented:** Not included.
3. **Rule compliance:** Yes: not needed, because the UI is a web page in a WebView.
4. **Deviations & technical justification:** Removed on purpose; capability lost: Linux GUI (X11) apps.
5. **Verification & pending work:** Not applicable.

### 2.6  Display server (if needed)

1. **Status:** Not Implemented
2. **How it was implemented:** Not included.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** Same as 2.5.
5. **Verification & pending work:** Not applicable.

### 2.7  Graphics integration

1. **Status:** Not Implemented
2. **How it was implemented:** Not included. The WebView composites using Android's own graphics.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** No Mesa/Vulkan stack is installed.
5. **Verification & pending work:** Not applicable.

### 2.8  GPU acceleration and compatible drivers

1. **Status:** Not Implemented
2. **How it was implemented:** No Turnip/Zink/VirGL/llvmpipe and no GPU detection. The only related setting is android:hardwareAccelerated="true" on MainActivity in `app/src/main/AndroidManifest.xml`.
3. **Rule compliance:** Yes: spec says drivers only if needed.
4. **Deviations & technical justification:** Nothing to accelerate without an X server.
5. **Verification & pending work:** Rendering speed never measured.

### 2.9  Required Linux libraries

1. **Status:** Partially Implemented
2. **How it was implemented:** Only what the installed packages pull in. Development libraries (libssl-dev etc.) are left to the user.
3. **Rule compliance:** Yes (Part B).
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 2.10  Runtime bridges

1. **Status:** Partially Implemented
2. **How it was implemented:** `app/src/main/kotlin/com/vscoderoid/app/Proot.kt`: fake /proc/stat, loadavg, uptime, version, vmstat bound over host /proc; LD_LIBRARY_PATH; NODE_OPTIONS preloads `app/src/main/assets/scripts/node-shim.js`, which stops os.networkInterfaces() from throwing on Android.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** The shim was added after the build the user last tested; effect unconfirmed.

### 2.11  Android-Linux filesystem integration

1. **Status:** Partially Implemented
2. **How it was implemented:** `app/src/main/kotlin/com/vscoderoid/app/Proot.kt` builder(): /workspace, /sdcard and /storage binds; `app/src/main/kotlin/com/vscoderoid/app/Workspace.kt` ensure/selfTest/watcherWorks.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** Shared storage has no symlinks and no exec bit.
5. **Verification & pending work:** Device log showed workspace read/write/rename/delete OK and file-watcher events true (earlier build). The /sdcard and /storage binds are untested.

### 2.12  Integrated terminal infrastructure

1. **Status:** Partially Implemented
2. **How it was implemented:** code-server terminal inside PRoot; environment from `app/src/main/kotlin/com/vscoderoid/app/Proot.kt` and `app/src/main/assets/scripts/bashrc.sh`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 2.13  Keyboard integration

1. **Status:** Partially Implemented
2. **How it was implemented:** Android WebView handles the system keyboard; `app/src/main/kotlin/com/vscoderoid/app/MainActivity.kt` buildKeyBar() adds Esc, Tab, Ctrl, Alt, arrows, Home/End/PgUp/PgDn, symbols and Ctrl shortcuts via dispatchKeyEvent.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** The key bar is visible in a user screenshot; the keys' behaviour was not reported.

### 2.14  Clipboard integration

1. **Status:** Partially Implemented
2. **How it was implemented:** WebView clipboard; code-server is served from 127.0.0.1, which browsers treat as a secure context.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 2.15  Background process management

1. **Status:** Partially Implemented
2. **How it was implemented:** `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt`: foreground service (specialUse), superviseServer() restarts code-server up to 5 times, wake lock only while installing (acquireWake/releaseWake, auto-expiry).
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** Android 12+ can kill background child processes; there is no app-side fix.
5. **Verification & pending work:** Not tested on a device.

### 2.16  Native libraries and runtime components

1. **Status:** Implemented
2. **How it was implemented:** proot, loader, libtalloc, libandroid-shmem in jniLibs (`scripts/fetch-proot.sh`); Node.js and code-server downloaded by `app/src/main/kotlin/com/vscoderoid/app/RootfsInstaller.kt` (prefetchToolArchives) and installed by `app/src/main/assets/scripts/core.sh`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** Node.js exists twice (code-server's bundled copy and the official one for npm).
5. **Verification & pending work:** Ran on the phone.

### 2.17  IDE engine and editor configuration

1. **Status:** Partially Implemented
2. **How it was implemented:** code-server started by `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt` (startServer) with --disable-telemetry --disable-update-check --disable-workspace-trust; config.yaml (password auth, 127.0.0.1) from writeConfig(); settings.json defaults and settings symlinks in `app/src/main/assets/scripts/core.sh`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Engine verified on the phone; the default settings and their persistence in /workspace/.vscoderoid-settings were not.

### 2.18  All needed infrastructure integrated with automatic setup

1. **Status:** Implemented
2. **How it was implemented:** `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt` runAll() -> `app/src/main/kotlin/com/vscoderoid/app/RootfsInstaller.kt` -> `app/src/main/assets/scripts/core.sh`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Seen working on the user's phone: the CI-built APK installed and opened and the editor workbench loaded in the WebView (user report + screenshot). No dedicated test of this item.

### 2.19  User never downloads from websites, opens Termux, installs Debian or configures Linux

1. **Status:** Implemented
2. **How it was implemented:** Everything is done by `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt`/`app/src/main/kotlin/com/vscoderoid/app/RootfsInstaller.kt`/`app/src/main/assets/scripts/core.sh`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** The user never did any of these.

### 2.20  First launch asks for permissions then prepares everything itself

1. **Status:** Implemented
2. **How it was implemented:** `app/src/main/kotlin/com/vscoderoid/app/MainActivity.kt` render() shows the storage permission screen, then starts `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt`; progress screen with bar, MB, MB/s and time left.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** The permission step and setup ran on the phone (user report).

### 2.21  Do not force components without checking the architecture; keep the capability

1. **Status:** Partially Implemented
2. **How it was implemented:** `docs/AUDIT.md` classifies all 120 tools; removed components are listed with reasons.
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** Lost capability: Linux GUI apps. Android SDK/NDK also absent.
5. **Verification & pending work:** Documentation only.

### 2.22  No X11 installed just for its name

1. **Status:** Implemented
2. **How it was implemented:** No X11 package is installed.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not applicable.

### 2.23  GPU drivers, graphics bridges, emulation layers chosen by real need

1. **Status:** Implemented
2. **How it was implemented:** None installed.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not applicable.

### 2.24  Infrastructure installation and configuration is the app's job

1. **Status:** Implemented
2. **How it was implemented:** See 2.18-2.20.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Seen working on the user's phone: the CI-built APK installed and opened and the editor workbench loaded in the WebView (user report + screenshot). No dedicated test of this item.

### 3.1  Part B works like a laptop: the user installs and manages tools

1. **Status:** Partially Implemented
2. **How it was implemented:** No preinstalled developer toolchain in the latest `app/src/main/assets/scripts/core.sh`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** Python and Node.js are installed anyway so that the spec's own examples (pip install, npm install) work.
5. **Verification & pending work:** Latest zip unconfirmed.

### 3.2  Manual: VS Code extensions

1. **Status:** Partially Implemented
2. **How it was implemented:** Auto-install was removed; `app/src/main/assets/scripts/cleanup-ext.sh` removes the ones earlier builds installed. Package lists are kept (`app/src/main/assets/scripts/core.sh`) so apt install works at once.
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds (see 1.10) violated this.
5. **Verification & pending work:** Latest zip unconfirmed; Not tested on a device.

### 3.3  Manual: Python libraries

1. **Status:** Partially Implemented
2. **How it was implemented:** pip is present; installs are the user's. Package lists are kept (`app/src/main/assets/scripts/core.sh`) so apt install works at once.
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds (see 1.10) violated this.
5. **Verification & pending work:** Latest zip unconfirmed; Not tested on a device.

### 3.4  Manual: npm packages

1. **Status:** Partially Implemented
2. **How it was implemented:** npm is present; installs are the user's. Package lists are kept (`app/src/main/assets/scripts/core.sh`) so apt install works at once.
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds (see 1.10) violated this.
5. **Verification & pending work:** Latest zip unconfirmed; Not tested on a device.

### 3.5  Manual: GCC / G++ and other compilers

1. **Status:** Partially Implemented
2. **How it was implemented:** Not preinstalled; earlier zips installed build-essential, Clang and more; removed. Package lists are kept (`app/src/main/assets/scripts/core.sh`) so apt install works at once.
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds (see 1.10) violated this.
5. **Verification & pending work:** Latest zip unconfirmed; Not tested on a device.

### 3.6  Manual: Java JDK

1. **Status:** Partially Implemented
2. **How it was implemented:** Not preinstalled; earlier zips installed OpenJDK; removed. Package lists are kept (`app/src/main/assets/scripts/core.sh`) so apt install works at once.
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds (see 1.10) violated this.
5. **Verification & pending work:** Latest zip unconfirmed; Not tested on a device.

### 3.7  Manual: Rust toolchain

1. **Status:** Partially Implemented
2. **How it was implemented:** Not preinstalled; earlier zips installed rustc/cargo; removed. Package lists are kept (`app/src/main/assets/scripts/core.sh`) so apt install works at once.
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds (see 1.10) violated this.
5. **Verification & pending work:** Latest zip unconfirmed; Not tested on a device.

### 3.8  Manual: Go toolchain

1. **Status:** Partially Implemented
2. **How it was implemented:** Not preinstalled; earlier zips installed golang; removed. Package lists are kept (`app/src/main/assets/scripts/core.sh`) so apt install works at once.
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds (see 1.10) violated this.
5. **Verification & pending work:** Latest zip unconfirmed; Not tested on a device.

### 3.9  Manual: Android SDK / NDK

1. **Status:** Not Implemented
2. **How it was implemented:** No support code. Google's SDK build tools are x86-64 only, so this is likely not workable on-device. Package lists are kept (`app/src/main/assets/scripts/core.sh`) so apt install works at once.
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds (see 1.10) violated this.
5. **Verification & pending work:** Latest zip unconfirmed; Not tested on a device.

### 3.10  Manual: CMake

1. **Status:** Partially Implemented
2. **How it was implemented:** Not preinstalled; earlier zips installed it; removed. Package lists are kept (`app/src/main/assets/scripts/core.sh`) so apt install works at once.
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds (see 1.10) violated this.
5. **Verification & pending work:** Latest zip unconfirmed; Not tested on a device.

### 3.11  Manual: Ninja

1. **Status:** Partially Implemented
2. **How it was implemented:** Not preinstalled; earlier zips installed it; removed. Package lists are kept (`app/src/main/assets/scripts/core.sh`) so apt install works at once.
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds (see 1.10) violated this.
5. **Verification & pending work:** Latest zip unconfirmed; Not tested on a device.

### 3.12  Manual: Maven / Gradle

1. **Status:** Partially Implemented
2. **How it was implemented:** Not preinstalled; earlier zips installed them; removed. Package lists are kept (`app/src/main/assets/scripts/core.sh`) so apt install works at once.
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds (see 1.10) violated this.
5. **Verification & pending work:** Latest zip unconfirmed; Not tested on a device.

### 3.13  Manual: Project dependencies

1. **Status:** Partially Implemented
2. **How it was implemented:** Never installed automatically. Package lists are kept (`app/src/main/assets/scripts/core.sh`) so apt install works at once.
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds (see 1.10) violated this.
5. **Verification & pending work:** Latest zip unconfirmed; Not tested on a device.

### 3.14  Manual: Additional SDKs and libraries

1. **Status:** Partially Implemented
2. **How it was implemented:** Never installed automatically. Package lists are kept (`app/src/main/assets/scripts/core.sh`) so apt install works at once.
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds (see 1.10) violated this.
5. **Verification & pending work:** Latest zip unconfirmed; Not tested on a device.

### 3.15  Real Linux terminal and package managers available

1. **Status:** Partially Implemented
2. **How it was implemented:** apt/dpkg in Debian, pip, npm; cargo after the user installs Rust.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 3.16  Example: pip install requests

1. **Status:** Partially Implemented
2. **How it was implemented:** pip + /etc/pip.conf (`app/src/main/kotlin/com/vscoderoid/app/RootfsInstaller.kt` configure).
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** Packages needing a compiler need gcc installed first.
5. **Verification & pending work:** Not tested on a device.

### 3.17  Example: npm install express

1. **Status:** Partially Implemented
2. **How it was implemented:** npm_config_bin_links=false in `app/src/main/kotlin/com/vscoderoid/app/Proot.kt`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** Binary links are not created.
5. **Verification & pending work:** Not tested on a device.

### 3.18  Example: apt install gcc g++

1. **Status:** Partially Implemented
2. **How it was implemented:** apt works in PRoot with Sandbox::User root (`app/src/main/kotlin/com/vscoderoid/app/RootfsInstaller.kt` configure).
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 3.19  Example: cargo add serde

1. **Status:** Partially Implemented
2. **How it was implemented:** CARGO_TARGET_DIR=/root/.cargo-target in `app/src/main/kotlin/com/vscoderoid/app/Proot.kt`; needs Rust installed by the user.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 3.20  Commands run in the real Linux environment

1. **Status:** Partially Implemented
2. **How it was implemented:** Everything runs inside PRoot (Debian userspace).
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** PRoot is not a VM; kernel features such as FUSE and mounts are missing.
5. **Verification & pending work:** Not tested on a device.

### 3.21  App must not install extensions, libraries or packages without permission

1. **Status:** Partially Implemented
2. **How it was implemented:** Removed stage-2 installer and extension loop; `app/src/main/assets/scripts/cleanup-ext.sh` deletes extensions earlier builds installed.
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds violated it.
5. **Verification & pending work:** Latest zip unconfirmed.

### 3.22  User can install, update and uninstall software

1. **Status:** Partially Implemented
2. **How it was implemented:** Standard apt/pip/npm.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 3.23  Table row: Android-Linux infrastructure = Automatic

1. **Status:** Partially Implemented
2. **How it was implemented:** See `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt`, `app/src/main/kotlin/com/vscoderoid/app/RootfsInstaller.kt`, `app/src/main/assets/scripts/core.sh`, `app/src/main/kotlin/com/vscoderoid/app/Proot.kt`, `app/src/main/kotlin/com/vscoderoid/app/Workspace.kt`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Partly seen on the phone; Not tested on a device.

### 3.24  Table row: Debian base environment = Automatic

1. **Status:** Implemented
2. **How it was implemented:** See `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt`, `app/src/main/kotlin/com/vscoderoid/app/RootfsInstaller.kt`, `app/src/main/assets/scripts/core.sh`, `app/src/main/kotlin/com/vscoderoid/app/Proot.kt`, `app/src/main/kotlin/com/vscoderoid/app/Workspace.kt`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Seen working on the user's phone: the CI-built APK installed and opened and the editor workbench loaded in the WebView (user report + screenshot). No dedicated test of this item.

### 3.25  Table row: PRoot infrastructure = Automatic if needed

1. **Status:** Implemented
2. **How it was implemented:** See `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt`, `app/src/main/kotlin/com/vscoderoid/app/RootfsInstaller.kt`, `app/src/main/assets/scripts/core.sh`, `app/src/main/kotlin/com/vscoderoid/app/Proot.kt`, `app/src/main/kotlin/com/vscoderoid/app/Workspace.kt`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Seen working on the user's phone: the CI-built APK installed and opened and the editor workbench loaded in the WebView (user report + screenshot). No dedicated test of this item.

### 3.26  Table row: Termux:X11 = Automatic if needed

1. **Status:** Not Implemented
2. **How it was implemented:** Not included.
3. **Rule compliance:** Yes: not needed.
4. **Deviations & technical justification:** Capability lost: Linux GUI apps.
5. **Verification & pending work:** Not applicable.

### 3.27  Table row: Display and graphics integration = Automatic if needed

1. **Status:** Not Implemented
2. **How it was implemented:** Not included.
3. **Rule compliance:** Yes: not needed.
4. **Deviations & technical justification:** Capability lost: Linux GUI apps.
5. **Verification & pending work:** Not applicable.

### 3.28  Table row: IDE engine = Automatic

1. **Status:** Implemented
2. **How it was implemented:** See `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt`, `app/src/main/kotlin/com/vscoderoid/app/RootfsInstaller.kt`, `app/src/main/assets/scripts/core.sh`, `app/src/main/kotlin/com/vscoderoid/app/Proot.kt`, `app/src/main/kotlin/com/vscoderoid/app/Workspace.kt`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Seen working on the user's phone: the CI-built APK installed and opened and the editor workbench loaded in the WebView (user report + screenshot). No dedicated test of this item.

### 3.29  Table row: code-server = Automatic

1. **Status:** Implemented
2. **How it was implemented:** See `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt`, `app/src/main/kotlin/com/vscoderoid/app/RootfsInstaller.kt`, `app/src/main/assets/scripts/core.sh`, `app/src/main/kotlin/com/vscoderoid/app/Proot.kt`, `app/src/main/kotlin/com/vscoderoid/app/Workspace.kt`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Seen working on the user's phone: the CI-built APK installed and opened and the editor workbench loaded in the WebView (user report + screenshot). No dedicated test of this item.

### 3.30  Table row: Terminal infrastructure = Automatic

1. **Status:** Partially Implemented
2. **How it was implemented:** See `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt`, `app/src/main/kotlin/com/vscoderoid/app/RootfsInstaller.kt`, `app/src/main/assets/scripts/core.sh`, `app/src/main/kotlin/com/vscoderoid/app/Proot.kt`, `app/src/main/kotlin/com/vscoderoid/app/Workspace.kt`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Partly seen on the phone; Not tested on a device.

### 3.31  Table row: Android storage integration = Automatic

1. **Status:** Partially Implemented
2. **How it was implemented:** See `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt`, `app/src/main/kotlin/com/vscoderoid/app/RootfsInstaller.kt`, `app/src/main/assets/scripts/core.sh`, `app/src/main/kotlin/com/vscoderoid/app/Proot.kt`, `app/src/main/kotlin/com/vscoderoid/app/Workspace.kt`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Partly seen on the phone; Not tested on a device.

### 3.32  Table row: Extensions = Manual

1. **Status:** Partially Implemented
2. **How it was implemented:** No automatic install in the latest code.
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds installed some of these automatically.
5. **Verification & pending work:** Latest zip unconfirmed.

### 3.33  Table row: Programming libraries = Manual

1. **Status:** Partially Implemented
2. **How it was implemented:** No automatic install in the latest code.
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds installed some of these automatically.
5. **Verification & pending work:** Latest zip unconfirmed.

### 3.34  Table row: Project dependencies = Manual

1. **Status:** Partially Implemented
2. **How it was implemented:** No automatic install in the latest code.
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds installed some of these automatically.
5. **Verification & pending work:** Latest zip unconfirmed.

### 3.35  Table row: Additional compilers = Manual

1. **Status:** Partially Implemented
2. **How it was implemented:** No automatic install in the latest code.
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds installed some of these automatically.
5. **Verification & pending work:** Latest zip unconfirmed.

### 3.36  Table row: Additional SDKs = Manual

1. **Status:** Partially Implemented
2. **How it was implemented:** No automatic install in the latest code.
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds installed some of these automatically.
5. **Verification & pending work:** Latest zip unconfirmed.

### 3.37  Table row: Project-specific packages = Manual

1. **Status:** Partially Implemented
2. **How it was implemented:** No automatic install in the latest code.
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds installed some of these automatically.
5. **Verification & pending work:** Latest zip unconfirmed.


## PART 02 - Primary IDE engine selection

_Requirements 4.x. The engine is code-server, served from Debian and shown in an Android WebView._

### 4.1  Primary IDE engine is code-server

1. **Status:** Implemented
2. **How it was implemented:** `app/src/main/assets/scripts/core.sh` installs the official code-server release; `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt` startServer() runs it.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Seen working on the user's phone: the CI-built APK installed and opened and the editor workbench loaded in the WebView (user report + screenshot). No dedicated test of this item.

### 4.2  Runs inside Debian ARM64 and its UI appears in the Android WebView

1. **Status:** Implemented
2. **How it was implemented:** `app/src/main/kotlin/com/vscoderoid/app/Proot.kt` builder() + `app/src/main/kotlin/com/vscoderoid/app/MainActivity.kt` buildWebView().
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Seen working on the user's phone: the CI-built APK installed and opened and the editor workbench loaded in the WebView (user report + screenshot). No dedicated test of this item.

### 4.3  Engine decision: Backend Debian ARM64

1. **Status:** Implemented
2. **How it was implemented:** See 2.2.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Seen working on the user's phone: the CI-built APK installed and opened and the editor workbench loaded in the WebView (user report + screenshot). No dedicated test of this item.

### 4.4  Engine decision: Linux environment PRoot-based

1. **Status:** Implemented
2. **How it was implemented:** See 2.3.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Seen working on the user's phone: the CI-built APK installed and opened and the editor workbench loaded in the WebView (user report + screenshot). No dedicated test of this item.

### 4.5  Engine decision: Frontend Android WebView

1. **Status:** Implemented
2. **How it was implemented:** `app/src/main/kotlin/com/vscoderoid/app/MainActivity.kt` buildWebView(); popups from window.open open in a full-screen dialog WebView (onCreateWindow).
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Seen working on the user's phone: the CI-built APK installed and opened and the editor workbench loaded in the WebView (user report + screenshot). No dedicated test of this item.

### 4.6  Engine decision: connection over localhost

1. **Status:** Implemented
2. **How it was implemented:** code-server binds 127.0.0.1:8080 with a random password (`app/src/main/kotlin/com/vscoderoid/app/IdeService.kt` writeConfig); `app/src/main/kotlin/com/vscoderoid/app/MainActivity.kt` loginAndLoad() logs in from Kotlin and loads the page; `app/src/main/res/xml/network_security_config.xml` allows clear-text HTTP only to 127.0.0.1 and localhost.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** Password login added because any app on the phone could otherwise reach the local port.
5. **Verification & pending work:** Seen working on the user's phone: the CI-built APK installed and opened and the editor workbench loaded in the WebView (user report + screenshot). No dedicated test of this item.

### 4.7  Engine decision: Open VSX as extension marketplace

1. **Status:** Partially Implemented
2. **How it was implemented:** code-server default; no repo code.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** The marketplace was reachable; the user reported it slow earlier and fixed now.

### 4.8  Engine decision: real Linux terminal

1. **Status:** Partially Implemented
2. **How it was implemented:** See 2.12.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 4.9  Engine decision: programming tools installed by the user

1. **Status:** Partially Implemented
2. **How it was implemented:** See Part B (3.x).
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds violated it.
5. **Verification & pending work:** Latest zip unconfirmed.

### 4.10  VSCodium Desktop is not the primary engine

1. **Status:** Implemented
2. **How it was implemented:** Not used.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not applicable.

### 4.11  No second full IDE engine added for show

1. **Status:** Implemented
2. **How it was implemented:** Only code-server.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** Node.js exists twice, but that is a runtime, not a second IDE.
5. **Verification & pending work:** Not applicable.

### 4.12  Mandatory capability: Full editor workbench

1. **Status:** Implemented
2. **How it was implemented:** code-server workbench.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Seen working on the user's phone: the CI-built APK installed and opened and the editor workbench loaded in the WebView (user report + screenshot). No dedicated test of this item.

### 4.13  Mandatory capability: File Explorer

1. **Status:** Partially Implemented
2. **How it was implemented:** code-server; opens /workspace via `app/src/main/kotlin/com/vscoderoid/app/MainActivity.kt` folderUrl().
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Icon visible; the Open Folder start location was reported wrong and the fix is untested.

### 4.14  Mandatory capability: Search and Replace

1. **Status:** Partially Implemented
2. **How it was implemented:** code-server (bundled ripgrep).
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 4.15  Mandatory capability: Source Control / Git

1. **Status:** Partially Implemented
2. **How it was implemented:** git installed by `app/src/main/assets/scripts/core.sh`; code-server Git view.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** The Source Control icon is visible; no git operation was reported.

### 4.16  Mandatory capability: Integrated terminal

1. **Status:** Partially Implemented
2. **How it was implemented:** code-server terminal in PRoot.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 4.17  Mandatory capability: Extension marketplace

1. **Status:** Partially Implemented
2. **How it was implemented:** Open VSX default.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Reachable; slow-search report, user says fixed.

### 4.18  Mandatory capability: IntelliSense

1. **Status:** Partially Implemented
2. **How it was implemented:** Built-in for JS/TS/HTML/CSS; others need extensions the user installs.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 4.19  Mandatory capability: Language Server support

1. **Status:** Partially Implemented
2. **How it was implemented:** Through user-installed extensions and tools.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 4.20  Mandatory capability: Debugging support

1. **Status:** Partially Implemented
2. **How it was implemented:** Debug UI in code-server; adapters are the user's.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** No debugging session tested.

### 4.21  Mandatory capability: Keyboard shortcuts

1. **Status:** Partially Implemented
2. **How it was implemented:** Workbench defaults plus `app/src/main/kotlin/com/vscoderoid/app/MainActivity.kt` key bar.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Key bar visible; shortcut behaviour not reported.

### 4.22  Mandatory capability: Settings and configuration

1. **Status:** Partially Implemented
2. **How it was implemented:** settings.json defaults from `app/src/main/assets/scripts/core.sh`; settings symlinked into /workspace/.vscoderoid-settings.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 4.23  Mandatory capability: Multiple editor tabs

1. **Status:** Partially Implemented
2. **How it was implemented:** Workbench feature.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 4.24  Mandatory capability: Split editor

1. **Status:** Partially Implemented
2. **How it was implemented:** Workbench feature; the layout buttons were visible in a screenshot.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Visible; not used in a report.

### 4.25  Mandatory capability: Integrated development workflow

1. **Status:** Partially Implemented
2. **How it was implemented:** Combination of the above.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 4.26  Mandatory capability: Local development server support

1. **Status:** Partially Implemented
2. **How it was implemented:** code-server's /proxy/<port>/ and the popup WebView (`app/src/main/kotlin/com/vscoderoid/app/MainActivity.kt` onCreateWindow).
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 4.27  These capabilities must be really tested

1. **Status:** Not Implemented
2. **How it was implemented:** No test suite or manual test record exists.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** Reason: no device or network was available to me; the user tested informally.
5. **Verification & pending work:** Pending.

### 4.28  If a desktop extension is limited: find the cause and a technical fix

1. **Status:** Not Implemented
2. **How it was implemented:** No compatibility investigation was done.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** Known cause types: extensions that need desktop-only APIs, native binaries not built for linux-arm64, or Microsoft-licensed ones (for example cpptools, Pylance) that are not on Open VSX.
5. **Verification & pending work:** Pending.

### 4.29  Do not claim all desktop extensions work

1. **Status:** Implemented
2. **How it was implemented:** No such claim is made anywhere in the repo or reports.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not applicable.


## PART 03 - Offline-first architecture

_Requirements 5.x. No offline (Airplane Mode) test has been performed._

### 5.1  Whole editor must work offline (offline-first architecture)

1. **Status:** Partially Implemented
2. **How it was implemented:** Editor assets are served by the local code-server; startup flags --disable-update-check and --disable-telemetry in `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt` startServer(); loopback-only networking.
3. **Rule compliance:** Yes by design.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Never tested offline.

### 5.2  Complete editor UI available on localhost

1. **Status:** Implemented
2. **How it was implemented:** code-server on 127.0.0.1:8080.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Seen working on the user's phone: the CI-built APK installed and opened and the editor workbench loaded in the WebView (user report + screenshot). No dedicated test of this item.

### 5.3  WebView needs no internet connection

1. **Status:** Partially Implemented
2. **How it was implemented:** WebView only talks to 127.0.0.1 (`app/src/main/res/xml/network_security_config.xml`).
3. **Rule compliance:** Yes by design.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Never tested offline.

### 5.4  Editor opens with internet off

1. **Status:** Partially Implemented
2. **How it was implemented:** All editor files are on the phone after first setup.
3. **Rule compliance:** Yes by design.
4. **Deviations & technical justification:** The first setup needs internet once (downloads).
5. **Verification & pending work:** Never tested offline.

### 5.5  Installed extensions work offline

1. **Status:** Partially Implemented
2. **How it was implemented:** Extensions live in the Debian filesystem.
3. **Rule compliance:** Yes by design.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 5.6  Terminal commands work offline

1. **Status:** Partially Implemented
2. **How it was implemented:** Local processes.
3. **Rule compliance:** Yes by design.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 5.7  Local Git operations work

1. **Status:** Partially Implemented
2. **How it was implemented:** git from `app/src/main/assets/scripts/core.sh`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 5.8  Already installed compilers work

1. **Status:** Partially Implemented
2. **How it was implemented:** User installs them; they are local.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 5.9  Local HTML preview works

1. **Status:** Partially Implemented
2. **How it was implemented:** No dedicated preview feature in the app. The user installs a preview extension (for example Live Server) or opens a local server through code-server's /proxy/<port>/ or the popup WebView.
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** No built-in HTML preview was written.
5. **Verification & pending work:** Not tested on a device.

### 5.10  Local development servers work

1. **Status:** Partially Implemented
2. **How it was implemented:** Servers run in PRoot on 127.0.0.1; reachable through the proxy path.
3. **Rule compliance:** Yes by design.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 5.11  Installed libraries and dependencies work

1. **Status:** Partially Implemented
2. **How it was implemented:** Local files.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 5.12  Local project files can be opened and saved

1. **Status:** Partially Implemented
2. **How it was implemented:** `app/src/main/kotlin/com/vscoderoid/app/Workspace.kt` selfTest() proves read/write/rename/delete on the workspace folder; editor saving itself was not reported.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Workspace self-test passed on the phone (earlier build log).

### 5.13  No repeated reconnection dialog when internet is off

1. **Status:** Partially Implemented
2. **How it was implemented:** `app/src/main/kotlin/com/vscoderoid/app/MainActivity.kt` onReceivedError() quietly retries main-frame errors; `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt` superviseServer() restarts the server. Auto-save is on by default.
3. **Rule compliance:** Partly: the workbench's own 'Reconnecting' overlay is inside the web page and was not touched.
4. **Deviations & technical justification:** Nothing was injected into the page.
5. **Verification & pending work:** Never tested offline.

### 5.14  Server state and WebView connection handled separately: detect server state

1. **Status:** Partially Implemented
2. **How it was implemented:** `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt` waitHealthy() polls /healthz at start; superviseServer() waits on the process.
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** No periodic health check while running; a hung but alive server is not detected.
5. **Verification & pending work:** Not tested.

### 5.15  Restart the server when needed

1. **Status:** Partially Implemented
2. **How it was implemented:** `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt` superviseServer(): up to 5 restarts with growing delay.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested.

### 5.16  Reconnect the WebView to localhost

1. **Status:** Partially Implemented
2. **How it was implemented:** `app/src/main/kotlin/com/vscoderoid/app/MainActivity.kt` render(): when the state returns to READY the page is loaded again (loginAndLoad).
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested.

### 5.17  Keep open project and unsaved data safe

1. **Status:** Partially Implemented
2. **How it was implemented:** auto-save afterDelay in default settings (`app/src/main/assets/scripts/core.sh`); the server restart reloads the same folder.
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** No custom hot-exit handling.
5. **Verification & pending work:** Not tested.

### 5.18  No needless reconnection dialog

1. **Status:** Partially Implemented
2. **How it was implemented:** See 5.13.
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** See 5.13.
5. **Verification & pending work:** Not tested.

### 5.19  When internet returns, marketplace, package downloads and GitHub work again

1. **Status:** Partially Implemented
2. **How it was implemented:** No special code needed.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested.

### 5.20  Airplane Mode: editor opens

1. **Status:** Not Implemented
2. **How it was implemented:** Test not performed.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** No device test possible for me.
5. **Verification & pending work:** Pending.

### 5.21  Airplane Mode: code editing works

1. **Status:** Not Implemented
2. **How it was implemented:** Test not performed.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** As above.
5. **Verification & pending work:** Pending.

### 5.22  Airplane Mode: files save

1. **Status:** Not Implemented
2. **How it was implemented:** Test not performed.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** As above.
5. **Verification & pending work:** Pending.

### 5.23  Airplane Mode: terminal works

1. **Status:** Not Implemented
2. **How it was implemented:** Test not performed.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** As above.
5. **Verification & pending work:** Pending.

### 5.24  Airplane Mode: installed extensions work

1. **Status:** Not Implemented
2. **How it was implemented:** Test not performed.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** As above.
5. **Verification & pending work:** Pending.

### 5.25  Airplane Mode: local builds run

1. **Status:** Not Implemented
2. **How it was implemented:** Test not performed.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** As above.
5. **Verification & pending work:** Pending.

### 5.26  Airplane Mode: local preview works

1. **Status:** Not Implemented
2. **How it was implemented:** Test not performed.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** As above.
5. **Verification & pending work:** Pending.

### 5.27  Real testing is mandatory (localhost alone is not proof)

1. **Status:** Not Implemented
2. **How it was implemented:** Not done.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** As above.
5. **Verification & pending work:** Pending.


## PART 04 - Storage optimization

_Requirements 6.x. No storage number has been measured by me: there was no APK, device or network in my environment._

### 6.1  Storage is an important optimization target

1. **Status:** Partially Implemented
2. **How it was implemented:** Single ABI, minimal Debian image, --no-install-recommends, apt-get clean, no preinstalled toolchain.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** No size was measured.

### 6.2  Goal is the smallest real environment, not 2-3 GB

1. **Status:** Partially Implemented
2. **How it was implemented:** As 6.1.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not measured.

### 6.3  Core environment target about 800 MB - 1.5 GB

1. **Status:** Partially Implemented
2. **How it was implemented:** `app/src/main/assets/scripts/core.sh` installs only base tools, Python, Node.js and code-server.
3. **Rule compliance:** Yes (target only).
4. **Deviations & technical justification:** Node.js is duplicated (about the size of one Node runtime).
5. **Verification & pending work:** Not measured. `app/src/main/assets/scripts/info.sh` (vscoderoid-info) prints real sizes on the phone.

### 6.4  The target is not a hard limit

1. **Status:** Implemented
2. **How it was implemented:** No limit enforced.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not applicable.

### 6.5  2-3 GB acceptable when a needed feature requires it

1. **Status:** Implemented
2. **How it was implemented:** No feature was removed for size.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not applicable.

### 6.6  Optimize as far as possible first

1. **Status:** Partially Implemented
2. **How it was implemented:** See 6.1.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** No measure-then-optimize loop was run.
5. **Verification & pending work:** Pending.

### 6.7  Audit the 120+ tool inventory component by component

1. **Status:** Partially Implemented
2. **How it was implemented:** `docs/AUDIT.md` (static audit, grouped into the spec's nine classes).
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** Desk audit only.
5. **Verification & pending work:** Document exists; storage cost per item missing.

### 6.8  Identify the real need of each component

1. **Status:** Implemented
2. **How it was implemented:** `docs/AUDIT.md`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Document only.

### 6.9  Measure the storage cost of each component

1. **Status:** Not Implemented
2. **How it was implemented:** Not measured. `app/src/main/assets/scripts/info.sh` can print sizes on the device; no values were collected.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** No device.
5. **Verification & pending work:** Pending.

### 6.10  Remove duplicate libraries and duplicate runtime

1. **Status:** Partially Implemented
2. **How it was implemented:** Not done for Node.js (code-server bundles its own; the official one provides npm).
3. **Rule compliance:** No.
4. **Deviations & technical justification:** Replacing the official node binary by code-server's needs a matching-version check that was not run.
5. **Verification & pending work:** Pending.

### 6.11  Use a minimal Debian ARM64 base

1. **Status:** Partially Implemented
2. **How it was implemented:** `app/src/main/kotlin/com/vscoderoid/app/Env.kt` tries the slim image first; packages installed with --no-install-recommends.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** Which image actually downloaded was not recorded.
5. **Verification & pending work:** Not measured.

### 6.12  Include only required dependencies

1. **Status:** Partially Implemented
2. **How it was implemented:** `app/src/main/assets/scripts/core.sh` package list.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not measured.

### 6.13  Do not bundle a separate Chromium when Electron is used

1. **Status:** Implemented
2. **How it was implemented:** Electron is not used.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not applicable.

### 6.14  Prefer ARM64-native packages

1. **Status:** Implemented
2. **How it was implemented:** abiFilters arm64-v8a in `app/build.gradle.kts`; linux-arm64 downloads in `app/src/main/kotlin/com/vscoderoid/app/RootfsInstaller.kt`/`app/src/main/assets/scripts/core.sh`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Ran on the phone.

### 6.15  No unnecessary emulation layers

1. **Status:** Implemented
2. **How it was implemented:** Box64/Box86/FEX/QEMU not installed.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not applicable.

### 6.16  Remove unnecessary desktop services and background processes

1. **Status:** Implemented
2. **How it was implemented:** None installed; only code-server runs.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not measured.

### 6.17  Keep temporary files and package cache under control

1. **Status:** Partially Implemented
2. **How it was implemented:** `app/src/main/assets/scripts/core.sh` runs apt-get clean; `app/src/main/kotlin/com/vscoderoid/app/RootfsInstaller.kt` prefetch archives are deleted after use (`app/src/main/assets/scripts/core.sh` rm -f).
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** apt package lists are kept on purpose so apt install works.
5. **Verification & pending work:** Not measured.

### 6.18  No unnecessary duplicate copies of a library

1. **Status:** Partially Implemented
2. **How it was implemented:** See 6.10.
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** Node.js.
5. **Verification & pending work:** Pending.

### 6.19  Remove unused native libraries and resources

1. **Status:** Partially Implemented
2. **How it was implemented:** Release build only (resource shrinking).
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** No unused-library analysis of the Debian image.
5. **Verification & pending work:** Pending.

### 6.20  R8 optimization and resource shrinking for the APK

1. **Status:** Partially Implemented
2. **How it was implemented:** `app/build.gradle.kts` release block: isMinifyEnabled, isShrinkResources, `app/proguard-rules.pro`; `.github/workflows/build.yml` builds it as an optional step with continue-on-error.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** Release build is optional so it cannot block the debug APK.
5. **Verification & pending work:** Whether the release build succeeds is unknown.

### 6.21  ABI splits and native binary stripping

1. **Status:** Modified
2. **How it was implemented:** Single ABI via abiFilters (no splits needed); `app/build.gradle.kts` keepDebugSymbols for .so so the prebuilt proot libraries are not touched.
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** Stripping deliberately not applied to the Termux binaries; they are already stripped upstream (not verified by me).
5. **Verification & pending work:** Not measured.

### 6.22  Emulation layers only when truly required

1. **Status:** Implemented
2. **How it was implemented:** None installed.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not applicable.

### 6.23  Prefer native ARM64 versions of tools

1. **Status:** Implemented
2. **How it was implemented:** See 6.14.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not applicable.

### 6.24  Classify tools into the nine classes

1. **Status:** Implemented
2. **How it was implemented:** `docs/AUDIT.md`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Document only.

### 6.25  Do not remove an important tool just to save storage

1. **Status:** Implemented
2. **How it was implemented:** Compilers were removed because Part B makes them manual, not for size.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not applicable.

### 6.26  Compare lighter alternatives by compatibility and capability

1. **Status:** Not Implemented
2. **How it was implemented:** No comparison was done.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.


## PART 05 - CPU, RAM, GPU and battery optimization

_Requirements 7.x. Nothing here has been measured._

### 7.1  App should be optimizable over time like good apps and games

1. **Status:** Partially Implemented
2. **How it was implemented:** Measurement hooks: `app/src/main/assets/scripts/info.sh`, metrics in `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt` (writeMetric).
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** No optimisation round has been run.
5. **Verification & pending work:** Pending.

### 7.2  CPU: keep idle background processes low

1. **Status:** Partially Implemented
2. **How it was implemented:** Only code-server runs; no installer stage after setup.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not measured.

### 7.3  CPU: avoid unnecessary polling

1. **Status:** Partially Implemented
2. **How it was implemented:** /healthz is polled only during start-up; the supervisor blocks on process exit.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not measured.

### 7.4  CPU: reduce unnecessary wake-ups

1. **Status:** Partially Implemented
2. **How it was implemented:** No timers or periodic jobs in the app.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not measured.

### 7.5  CPU: keep background services off when not needed

1. **Status:** Partially Implemented
2. **How it was implemented:** The foreground service runs until the user taps Stop.
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** No auto-stop when idle.
5. **Verification & pending work:** Not measured.

### 7.6  CPU: use available CPU effectively for builds

1. **Status:** Not Implemented
2. **How it was implemented:** Nothing special; PRoot runs with default scheduling.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not measured.

### 7.7  CPU: idle extension host must not do needless work

1. **Status:** Not Implemented
2. **How it was implemented:** No control over the extension host.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not measured.

### 7.8  RAM: low-RAM mode

1. **Status:** Not Implemented
2. **How it was implemented:** Not implemented. Only default settings that cut file watching (`app/src/main/assets/scripts/core.sh` files.watcherExclude).
3. **Rule compliance:** No.
4. **Deviations & technical justification:** A heap cap on Node would also limit user builds.
5. **Verification & pending work:** Pending.

### 7.9  RAM: keep unnecessary processes off

1. **Status:** Partially Implemented
2. **How it was implemented:** See 7.2.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not measured.

### 7.10  RAM: suspend idle language servers

1. **Status:** Not Implemented
2. **How it was implemented:** Not implemented.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 7.11  RAM: check for memory leaks

1. **Status:** Not Implemented
2. **How it was implemented:** Not done.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 7.12  RAM: control background tasks

1. **Status:** Partially Implemented
2. **How it was implemented:** See 7.2.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not measured.

### 7.13  RAM: monitor memory use on large projects

1. **Status:** Partially Implemented
2. **How it was implemented:** `app/src/main/assets/scripts/info.sh` shows free memory and the largest processes on demand.
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** No continuous monitoring.
5. **Verification & pending work:** Not measured.

### 7.14  GPU: detect GPU and device compatibility

1. **Status:** Not Implemented
2. **How it was implemented:** Not implemented.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** Not applicable without a GPU stack.
5. **Verification & pending work:** None.

### 7.15  GPU: use compatible hardware acceleration

1. **Status:** Partially Implemented
2. **How it was implemented:** WebView/Chromium uses Android GPU compositing; hardwareAccelerated=true in `app/src/main/AndroidManifest.xml`.
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** No app-level control.
5. **Verification & pending work:** Not measured.

### 7.16  GPU: choose between GPU and software rendering

1. **Status:** Not Implemented
2. **How it was implemented:** Not implemented.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** None.

### 7.17  GPU: pick drivers by device compatibility

1. **Status:** Not Implemented
2. **How it was implemented:** No drivers are used.
3. **Rule compliance:** Yes (not needed).
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not applicable.

### 7.18  GPU: Turnip/Zink/VirGL only when needed and tested

1. **Status:** Implemented
2. **How it was implemented:** Not used.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not applicable.

### 7.19  GPU: llvmpipe as software fallback

1. **Status:** Not Implemented
2. **How it was implemented:** No Mesa stack.
3. **Rule compliance:** Yes (not needed).
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not applicable.

### 7.20  Thermal: take device temperature into account

1. **Status:** Partially Implemented
2. **How it was implemented:** `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt` watchThermal() (Android 10+): logs thermal status and shows a notification warning from level SEVERE.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** Not available below Android 10.
5. **Verification & pending work:** Not tested.

### 7.21  Thermal: detect throttling state

1. **Status:** Partially Implemented
2. **How it was implemented:** Same as 7.20; last level stored in metrics.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested.

### 7.22  Thermal: control resource use during long builds

1. **Status:** Not Implemented
2. **How it was implemented:** Not implemented.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 7.23  Thermal: stop needless CPU/GPU work when idle

1. **Status:** Partially Implemented
2. **How it was implemented:** See 7.2.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not measured.

### 7.24  Battery: reduce background CPU

1. **Status:** Partially Implemented
2. **How it was implemented:** See 7.2.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not measured.

### 7.25  Battery: avoid needless wake locks

1. **Status:** Partially Implemented
2. **How it was implemented:** `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt` acquireWake() only during setup, released after, 2-hour auto-expiry.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested.

### 7.26  Battery: keep idle services controlled

1. **Status:** Partially Implemented
2. **How it was implemented:** One foreground service with a Stop action.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not measured.

### 7.27  Battery: real consumption test

1. **Status:** Not Implemented
2. **How it was implemented:** Not done.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 7.28  Optimization must not mean always using less CPU; use full hardware when needed

1. **Status:** Partially Implemented
2. **How it was implemented:** Nothing throttles builds.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not measured.

### 7.29  Never reduce powerful features to look faster

1. **Status:** Partially Implemented
2. **How it was implemented:** No development feature was cut for speed.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** Linux GUI capability is absent because of the architecture, not for speed.
5. **Verification & pending work:** Not applicable.


## PART 06 - Profiling and benchmarking

_Requirements 8.x. No benchmark has been run and no measured value exists. The repository only contains tools to collect them._

### 8.1  Real testing and benchmarks are mandatory

1. **Status:** Not Implemented
2. **How it was implemented:** Not done.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** No device and no profiler available to me.
5. **Verification & pending work:** Pending.

### 8.2  Use Android Studio Profiler, Perfetto and Simpleperf

1. **Status:** Not Implemented
2. **How it was implemented:** Not used.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** As above.
5. **Verification & pending work:** Pending.

### 8.3  Benchmark before and after each important optimization

1. **Status:** Not Implemented
2. **How it was implemented:** No before/after data exists.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** As above.
5. **Verification & pending work:** Pending.

### 8.4  Measure: Idle CPU usage

1. **Status:** Not Implemented
2. **How it was implemented:** Not collected. The fake /proc/stat inside PRoot makes in-guest CPU sampling meaningless; use Android tools.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** Real values are required by the spec and are missing.
5. **Verification & pending work:** Pending.

### 8.5  Measure: Active editing CPU usage

1. **Status:** Not Implemented
2. **How it was implemented:** Not collected.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** Real values are required by the spec and are missing.
5. **Verification & pending work:** Pending.

### 8.6  Measure: Peak build CPU usage

1. **Status:** Not Implemented
2. **How it was implemented:** Not collected.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** Real values are required by the spec and are missing.
5. **Verification & pending work:** Pending.

### 8.7  Measure: Idle RAM usage

1. **Status:** Partially Implemented
2. **How it was implemented:** `app/src/main/assets/scripts/info.sh` prints free memory and process memory on demand; no value recorded.
3. **Rule compliance:** Partly
4. **Deviations & technical justification:** Real values are required by the spec and are missing.
5. **Verification & pending work:** Pending: run vscoderoid-info and send the output.

### 8.8  Measure: Peak RAM usage

1. **Status:** Not Implemented
2. **How it was implemented:** Not collected.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** Real values are required by the spec and are missing.
5. **Verification & pending work:** Pending.

### 8.9  Measure: GPU rendering performance

1. **Status:** Not Implemented
2. **How it was implemented:** Not collected.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** Real values are required by the spec and are missing.
5. **Verification & pending work:** Pending.

### 8.10  Measure: App startup time

1. **Status:** Not Implemented
2. **How it was implemented:** Not recorded.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** Real values are required by the spec and are missing.
5. **Verification & pending work:** Pending.

### 8.11  Measure: Editor startup time

1. **Status:** Partially Implemented
2. **How it was implemented:** `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt` writes editor_startup_seconds to /var/lib/vscoderoid/metrics.txt on every start; no value has been read.
3. **Rule compliance:** Partly
4. **Deviations & technical justification:** Real values are required by the spec and are missing.
5. **Verification & pending work:** Pending: run vscoderoid-info and send the output.

### 8.12  Measure: Extension search time

1. **Status:** Not Implemented
2. **How it was implemented:** Not collected.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** Real values are required by the spec and are missing.
5. **Verification & pending work:** Pending.

### 8.13  Measure: Extension installation time

1. **Status:** Not Implemented
2. **How it was implemented:** Not collected.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** Real values are required by the spec and are missing.
5. **Verification & pending work:** Pending.

### 8.14  Measure: Battery consumption

1. **Status:** Not Implemented
2. **How it was implemented:** Not collected.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** Real values are required by the spec and are missing.
5. **Verification & pending work:** Pending.

### 8.15  Measure: Thermal throttling

1. **Status:** Partially Implemented
2. **How it was implemented:** Detected and logged (`app/src/main/kotlin/com/vscoderoid/app/IdeService.kt` watchThermal); no readings collected.
3. **Rule compliance:** Partly
4. **Deviations & technical justification:** Real values are required by the spec and are missing.
5. **Verification & pending work:** Pending: run vscoderoid-info and send the output.

### 8.16  Measure: Total APK download size

1. **Status:** Partially Implemented
2. **How it was implemented:** `.github/workflows/build.yml` prints the APK sizes (ls -l) in the 'APK sizes' step; I did not see the output.
3. **Rule compliance:** Partly
4. **Deviations & technical justification:** Real values are required by the spec and are missing.
5. **Verification & pending work:** Pending: run vscoderoid-info and send the output.

### 8.17  Measure: Installed APK size

1. **Status:** Partially Implemented
2. **How it was implemented:** `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt` measureStorageOnce() records apk_bytes (APK file size only, not installed size); no value read.
3. **Rule compliance:** Partly
4. **Deviations & technical justification:** Real values are required by the spec and are missing.
5. **Verification & pending work:** Pending: run vscoderoid-info and send the output.

### 8.18  Measure: Total Linux environment storage

1. **Status:** Partially Implemented
2. **How it was implemented:** `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt` measureStorageOnce() records rootfs_bytes; `app/src/main/assets/scripts/info.sh` shows live sizes; no value read.
3. **Rule compliance:** Partly
4. **Deviations & technical justification:** Real values are required by the spec and are missing.
5. **Verification & pending work:** Pending: run vscoderoid-info and send the output.

### 8.19  Measure: First-time setup time

1. **Status:** Partially Implemented
2. **How it was implemented:** `app/src/main/kotlin/com/vscoderoid/app/IdeService.kt` records first_setup_seconds; no value read.
3. **Rule compliance:** Partly
4. **Deviations & technical justification:** Real values are required by the spec and are missing.
5. **Verification & pending work:** Pending: run vscoderoid-info and send the output.

### 8.20  Measure: Offline startup time

1. **Status:** Not Implemented
2. **How it was implemented:** Not collected.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** Real values are required by the spec and are missing.
5. **Verification & pending work:** Pending.

### 8.21  Measure: Reconnection recovery time

1. **Status:** Not Implemented
2. **How it was implemented:** Not collected.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** Real values are required by the spec and are missing.
5. **Verification & pending work:** Pending.

### 8.22  Test scenario: Fresh installation

1. **Status:** Partially Implemented
2. **How it was implemented:** Done informally by the user on the phone; nothing recorded.
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** No timing or log was kept.
5. **Verification & pending work:** Informal only.

### 8.23  Test scenario: First-time setup

1. **Status:** Partially Implemented
2. **How it was implemented:** Done informally by the user on the phone; nothing recorded.
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** No timing or log was kept.
5. **Verification & pending work:** Informal only.

### 8.24  Test scenario: Idle editor

1. **Status:** Not Implemented
2. **How it was implemented:** Not run.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 8.25  Test scenario: Normal code editing

1. **Status:** Not Implemented
2. **How it was implemented:** Not run.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 8.26  Test scenario: Multiple editor tabs

1. **Status:** Not Implemented
2. **How it was implemented:** Not run.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 8.27  Test scenario: Extension search

1. **Status:** Not Implemented
2. **How it was implemented:** Not run.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 8.28  Test scenario: Extension installation

1. **Status:** Not Implemented
2. **How it was implemented:** Not run.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 8.29  Test scenario: Terminal commands

1. **Status:** Not Implemented
2. **How it was implemented:** Not run.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 8.30  Test scenario: Local HTML preview

1. **Status:** Not Implemented
2. **How it was implemented:** Not run.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 8.31  Test scenario: Python project

1. **Status:** Not Implemented
2. **How it was implemented:** Not run.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 8.32  Test scenario: JavaScript project

1. **Status:** Not Implemented
2. **How it was implemented:** Not run.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 8.33  Test scenario: C/C++ project

1. **Status:** Not Implemented
2. **How it was implemented:** Not run.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 8.34  Test scenario: Git operations

1. **Status:** Not Implemented
2. **How it was implemented:** Not run.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 8.35  Test scenario: Project build

1. **Status:** Not Implemented
2. **How it was implemented:** Not run.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 8.36  Test scenario: Internet disabled

1. **Status:** Not Implemented
2. **How it was implemented:** Not run.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 8.37  Test scenario: Low-RAM situation

1. **Status:** Not Implemented
2. **How it was implemented:** Not run.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 8.38  Test scenario: Resuming the app from the background

1. **Status:** Not Implemented
2. **How it was implemented:** Not run.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 8.39  No performance report based on guesses or marketing claims

1. **Status:** Implemented
2. **How it was implemented:** This report gives no estimates and marks every unmeasured item as unmeasured.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not applicable.


## PART 07 - Storage and project management

_Requirements 9.x._

### 9.1  Projects live in /storage/emulated/0/.Vscoderoid/

1. **Status:** Implemented
2. **How it was implemented:** `app/src/main/kotlin/com/vscoderoid/app/Env.kt` workspace(); `app/src/main/kotlin/com/vscoderoid/app/Workspace.kt` ensure() creates the folder and an empty .nomedia file.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** The device log showed 'Workspace OK at /storage/emulated/0/.Vscoderoid' (earlier build).

### 9.2  It is the main user workspace

1. **Status:** Partially Implemented
2. **How it was implemented:** Bound to /workspace in `app/src/main/kotlin/com/vscoderoid/app/Proot.kt`; the editor opens it by default (`app/src/main/kotlin/com/vscoderoid/app/MainActivity.kt` folderUrl).
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Workspace creation verified; the editor opening it was not clearly reported (the user saw '/' in the title earlier).

### 9.3  User projects are kept safe inside it

1. **Status:** Partially Implemented
2. **How it was implemented:** App code writes only its own temp test files there (see 9.8).
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested.

### 9.4  App private data and user projects kept apart

1. **Status:** Implemented
2. **How it was implemented:** Debian, extensions, logs, password: app-private filesDir (`app/src/main/kotlin/com/vscoderoid/app/Env.kt`); projects: public folder.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** By code inspection.

### 9.5  Projects survive uninstall and are recognised after reinstall

1. **Status:** Partially Implemented
2. **How it was implemented:** The folder is public storage created through normal file APIs, so Android does not remove it on uninstall; on reinstall `app/src/main/kotlin/com/vscoderoid/app/Workspace.kt` ensure() reuses it. Editor settings are symlinked into /workspace/.vscoderoid-settings (`app/src/main/assets/scripts/core.sh`).
3. **Rule compliance:** Yes by design.
4. **Deviations & technical justification:** Debian, extensions and toolchains are app-private and must be set up again.
5. **Verification & pending work:** Uninstall/reinstall never tested.

### 9.6  Correct Android permissions and storage access

1. **Status:** Implemented
2. **How it was implemented:** `app/src/main/AndroidManifest.xml`: MANAGE_EXTERNAL_STORAGE; `app/src/main/kotlin/com/vscoderoid/app/MainActivity.kt` askStorage() opens Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION on Android 11+, runtime WRITE_EXTERNAL_STORAGE up to Android 10 (requestLegacyExternalStorage).
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** The permission screen worked on the user's phone.

### 9.7  Explain real Android storage restrictions if behaviour is limited

1. **Status:** Implemented
2. **How it was implemented:** See the 'Storage and scoped storage' note in this report and README.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not applicable.

### 9.8  Never delete, move or overwrite project files without the user's permission

1. **Status:** Partially Implemented
2. **How it was implemented:** Code review: the app creates and deletes only .vscoderoid-selftest-a/-b and .vscoderoid-watch-test (`app/src/main/kotlin/com/vscoderoid/app/Workspace.kt`); it creates /workspace/.vscoderoid-settings (settings.json, keybindings.json) only if absent (`app/src/main/assets/scripts/core.sh`); deleteTree() in `app/src/main/kotlin/com/vscoderoid/app/RootfsInstaller.kt` only touches the rootfs; `app/src/main/assets/scripts/cleanup-ext.sh` only removes extensions.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** The app creates one hidden settings folder inside the workspace.
5. **Verification & pending work:** Not tested.


## PART 08 - Extensions and development workflow

_Requirements 10.x. The user states the extension problems are already fixed; this repository has no code aimed at them, so I cannot attribute the fix and do not claim it._

### 10.1  User searches and installs extensions themselves

1. **Status:** Partially Implemented
2. **How it was implemented:** code-server Extensions view; automatic installs removed.
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds installed 19 extensions without asking (screenshot showed 21).
5. **Verification & pending work:** User reports it works; latest zip unconfirmed.

### 10.2  Open VSX integration available

1. **Status:** Partially Implemented
2. **How it was implemented:** code-server default marketplace; nothing in the repo changes it.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Reachable on the phone.

### 10.3  Fix: extension search delay

1. **Status:** Not Implemented
2. **How it was implemented:** No code in the repo addresses it.
3. **Rule compliance:** Not applicable.
4. **Deviations & technical justification:** User says it is resolved; cause unknown to me.
5. **Verification & pending work:** User-reported only.

### 10.4  Fix: extension installation delay

1. **Status:** Not Implemented
2. **How it was implemented:** No code in the repo addresses it.
3. **Rule compliance:** Not applicable.
4. **Deviations & technical justification:** As above.
5. **Verification & pending work:** User-reported only.

### 10.5  Fix: marketplace connection failures

1. **Status:** Not Implemented
2. **How it was implemented:** No code in the repo addresses it.
3. **Rule compliance:** Not applicable.
4. **Deviations & technical justification:** As above.
5. **Verification & pending work:** Not tested.

### 10.6  Fix: repeated reconnection dialog

1. **Status:** Partially Implemented
2. **How it was implemented:** See 5.13.
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** See 5.13.
5. **Verification & pending work:** Not tested.

### 10.7  Fix: extension host crashes

1. **Status:** Not Implemented
2. **How it was implemented:** No code in the repo addresses it.
3. **Rule compliance:** Not applicable.
4. **Deviations & technical justification:** Not applicable.
5. **Verification & pending work:** Not tested.

### 10.8  Fix: extension compatibility problems

1. **Status:** Not Implemented
2. **How it was implemented:** No investigation done (see 4.28).
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 10.9  Fix: extension update problems

1. **Status:** Not Implemented
2. **How it was implemented:** Only the default setting extensions.autoUpdate=false in `app/src/main/assets/scripts/core.sh` (for new installs).
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested.

### 10.10  Show real progress and errors while installing extensions

1. **Status:** Partially Implemented
2. **How it was implemented:** VS Code's own Extensions UI; no custom code.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested.

### 10.11  User can install, disable, update and uninstall extensions

1. **Status:** Partially Implemented
2. **How it was implemented:** VS Code Extensions UI.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** The Extensions view opens on the phone; operations not reported.

### 10.12  Real Linux package managers and terminal for libraries, compilers and SDKs

1. **Status:** Partially Implemented
2. **How it was implemented:** See 3.15.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 10.13  Project dependencies are never installed automatically

1. **Status:** Partially Implemented
2. **How it was implemented:** No code installs project dependencies.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested.


## PART 09 - Developer freedom and architecture rules

_Requirements 11.x._

### 11.1  Freedom to choose the best technical solution within the goals

1. **Status:** Implemented
2. **How it was implemented:** Decisions recorded in README and `docs/AUDIT.md`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not applicable.

### 11.2  Primary engine stays code-server

1. **Status:** Implemented
2. **How it was implemented:** See 4.1.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not applicable.

### 11.3  Use VSCodium Desktop, OpenVSCode Server, Electron, WebView only when truly needed

1. **Status:** Implemented
2. **How it was implemented:** Only WebView is used (needed to show code-server).
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not applicable.

### 11.4  Do not cut capabilities just to make implementation easy

1. **Status:** Partially Implemented
2. **How it was implemented:** Capabilities missing: Linux GUI apps, on-device Android SDK.
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** Both follow from the engine decision, not from convenience.
5. **Verification & pending work:** Not applicable.

### 11.5  Explain reason, benefit, harm and storage/performance impact before a major architecture change

1. **Status:** Partially Implemented
2. **How it was implemented:** The change from the PDF's Electron/X11 plan to code-server was explained in the chat before building; the spec now fixes it.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not applicable.

### 11.6  No duplicate engines for one job

1. **Status:** Implemented
2. **How it was implemented:** One IDE engine.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** Duplicate Node runtime noted in 6.10.
5. **Verification & pending work:** Not applicable.

### 11.7  Aim: strong, stable, optimized environment

1. **Status:** Partially Implemented
2. **How it was implemented:** See Parts 04-06.
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** Stability and optimisation are untested.
5. **Verification & pending work:** Pending.


## PART 10 - Final acceptance criteria

_Requirements 12.x. Each bullet of the acceptance list._

### 12.1  Automatic: first launch sets up the needed infrastructure

1. **Status:** Implemented
2. **How it was implemented:** See Parts 01, 02 and 07.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Seen working on the user's phone: the CI-built APK installed and opened and the editor workbench loaded in the WebView (user report + screenshot). No dedicated test of this item.

### 12.2  Automatic: no separate Termux configuration

1. **Status:** Implemented
2. **How it was implemented:** See Parts 01, 02 and 07.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** The user did none.

### 12.3  Automatic: Debian and Linux environment ready

1. **Status:** Implemented
2. **How it was implemented:** See Parts 01, 02 and 07.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Seen working on the user's phone: the CI-built APK installed and opened and the editor workbench loaded in the WebView (user report + screenshot). No dedicated test of this item.

### 12.4  Automatic: needed runtime components ready

1. **Status:** Partially Implemented
2. **How it was implemented:** See Parts 01, 02 and 07.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Python, Node.js, git ready by the latest `app/src/main/assets/scripts/core.sh`; latest zip unconfirmed.

### 12.5  Automatic: code-server ready

1. **Status:** Implemented
2. **How it was implemented:** See Parts 01, 02 and 07.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Seen working on the user's phone: the CI-built APK installed and opened and the editor workbench loaded in the WebView (user report + screenshot). No dedicated test of this item.

### 12.6  Automatic: localhost connection works

1. **Status:** Implemented
2. **How it was implemented:** See Parts 01, 02 and 07.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Seen working on the user's phone: the CI-built APK installed and opened and the editor workbench loaded in the WebView (user report + screenshot). No dedicated test of this item.

### 12.7  Automatic: Android storage integration works

1. **Status:** Partially Implemented
2. **How it was implemented:** See Parts 01, 02 and 07.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Workspace verified on the phone; /sdcard and /storage binds untested.

### 12.8  Development: Full editor workbench available

1. **Status:** Implemented
2. **How it was implemented:** code-server workbench.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Seen working on the user's phone: the CI-built APK installed and opened and the editor workbench loaded in the WebView (user report + screenshot). No dedicated test of this item.

### 12.9  Development: File Explorer works

1. **Status:** Partially Implemented
2. **How it was implemented:** See 4.12-4.26.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 12.10  Development: Search and Replace works

1. **Status:** Partially Implemented
2. **How it was implemented:** See 4.12-4.26.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 12.11  Development: Git integration works

1. **Status:** Partially Implemented
2. **How it was implemented:** See 4.12-4.26.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 12.12  Development: Integrated terminal works

1. **Status:** Partially Implemented
2. **How it was implemented:** See 4.12-4.26.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 12.13  Development: Extension search and installation work

1. **Status:** Partially Implemented
2. **How it was implemented:** See 4.12-4.26.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 12.14  Development: IntelliSense works

1. **Status:** Partially Implemented
2. **How it was implemented:** See 4.12-4.26.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 12.15  Development: Language servers work

1. **Status:** Partially Implemented
2. **How it was implemented:** See 4.12-4.26.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 12.16  Development: Debugging verified by a real test

1. **Status:** Not Implemented
2. **How it was implemented:** No debugging test was run.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 12.17  Development: Keyboard shortcuts and clipboard work

1. **Status:** Partially Implemented
2. **How it was implemented:** See 4.12-4.26.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 12.18  Development: Local development servers work

1. **Status:** Partially Implemented
2. **How it was implemented:** See 4.12-4.26.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not tested on a device.

### 12.19  User-controlled: User installs extensions

1. **Status:** Partially Implemented
2. **How it was implemented:** See Part B (3.x).
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds installed compilers and extensions.
5. **Verification & pending work:** Latest zip unconfirmed.

### 12.20  User-controlled: User installs libraries

1. **Status:** Partially Implemented
2. **How it was implemented:** See Part B (3.x).
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds installed compilers and extensions.
5. **Verification & pending work:** Latest zip unconfirmed.

### 12.21  User-controlled: User installs compilers as needed

1. **Status:** Partially Implemented
2. **How it was implemented:** See Part B (3.x).
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds installed compilers and extensions.
5. **Verification & pending work:** Latest zip unconfirmed.

### 12.22  User-controlled: User installs SDKs

1. **Status:** Partially Implemented
2. **How it was implemented:** See Part B (3.x).
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds installed compilers and extensions.
5. **Verification & pending work:** Latest zip unconfirmed.

### 12.23  User-controlled: User manages project dependencies

1. **Status:** Partially Implemented
2. **How it was implemented:** See Part B (3.x).
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds installed compilers and extensions.
5. **Verification & pending work:** Latest zip unconfirmed.

### 12.24  User-controlled: Real Linux commands execute

1. **Status:** Partially Implemented
2. **How it was implemented:** See Part B (3.x).
3. **Rule compliance:** Yes in the latest code.
4. **Deviations & technical justification:** Earlier builds installed compilers and extensions.
5. **Verification & pending work:** Latest zip unconfirmed.

### 12.25  Offline: Editor opens without internet

1. **Status:** Not Implemented
2. **How it was implemented:** Not tested offline (see 5.20-5.27).
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 12.26  Offline: Installed extensions work

1. **Status:** Not Implemented
2. **How it was implemented:** Not tested offline (see 5.20-5.27).
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 12.27  Offline: Terminal works

1. **Status:** Not Implemented
2. **How it was implemented:** Not tested offline (see 5.20-5.27).
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 12.28  Offline: Local files save

1. **Status:** Not Implemented
2. **How it was implemented:** Not tested offline (see 5.20-5.27).
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 12.29  Offline: Local projects build

1. **Status:** Not Implemented
2. **How it was implemented:** Not tested offline (see 5.20-5.27).
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 12.30  Offline: Local preview works

1. **Status:** Not Implemented
2. **How it was implemented:** Not tested offline (see 5.20-5.27).
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 12.31  Offline: No needless reconnection dialog

1. **Status:** Not Implemented
2. **How it was implemented:** Not tested offline (see 5.20-5.27).
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Pending.

### 12.32  Storage and performance: Core environment optimised toward 800 MB - 1.5 GB

1. **Status:** Partially Implemented
2. **How it was implemented:** See Parts 04-06.
3. **Rule compliance:** Partly
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not measured.

### 12.33  Storage and performance: 2-3 GB acceptable when needed

1. **Status:** Implemented
2. **How it was implemented:** See Parts 04-06.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** No feature removed for size.

### 12.34  Storage and performance: Required features not reduced

1. **Status:** Partially Implemented
2. **How it was implemented:** See Parts 04-06.
3. **Rule compliance:** Partly
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** See 7.29.

### 12.35  Storage and performance: CPU, RAM, GPU and battery benchmarks available

1. **Status:** Not Implemented
2. **How it was implemented:** See Parts 04-06.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** None exist.

### 12.36  Storage and performance: APK size and installed storage measured separately

1. **Status:** Not Implemented
2. **How it was implemented:** See Parts 04-06.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Recording code exists; no values.

### 12.37  Storage and performance: Before/after optimisation reports available

1. **Status:** Not Implemented
2. **How it was implemented:** See Parts 04-06.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** None exist.

### 12.38  Completion: No unfinished infrastructure setup

1. **Status:** Partially Implemented
2. **How it was implemented:** Repository and `.github/workflows/build.yml`.
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Known gaps are listed in the summary.

### 12.39  Completion: No fake features

1. **Status:** Implemented
2. **How it was implemented:** Repository and `.github/workflows/build.yml`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** No UI-only controls remain; the key bar sends real key events.

### 12.40  Completion: No feature shown only in the UI and called implemented

1. **Status:** Implemented
2. **How it was implemented:** Repository and `.github/workflows/build.yml`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Statuses in this report follow that rule.

### 12.41  Completion: All required components really work

1. **Status:** Not Implemented
2. **How it was implemented:** Repository and `.github/workflows/build.yml`.
3. **Rule compliance:** No.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Not verified.

### 12.42  Completion: Complete source code and correct folder structure

1. **Status:** Implemented
2. **How it was implemented:** Repository and `.github/workflows/build.yml`.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** This repository.

### 12.43  Completion: All files and dependencies included

1. **Status:** Partially Implemented
2. **How it was implemented:** Repository and `.github/workflows/build.yml`.
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** proot libraries are fetched at CI time; Debian, Node.js and code-server are downloaded at first run.

### 12.44  Completion: Build and test results available

1. **Status:** Partially Implemented
2. **How it was implemented:** Repository and `.github/workflows/build.yml`.
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** CI builds exist; no test results.

### F.1  Final directive: The app handles Android complexity and Linux infrastructure itself

1. **Status:** Implemented
2. **How it was implemented:** See the relevant parts.
3. **Rule compliance:** Yes.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Seen working on the user's phone: the CI-built APK installed and opened and the editor workbench loaded in the WebView (user report + screenshot). No dedicated test of this item.

### F.2  Final directive: The user gets a ready IDE, Linux environment and integrated terminal

1. **Status:** Partially Implemented
2. **How it was implemented:** See the relevant parts.
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Terminal not verified.

### F.3  Final directive: Extensions, libraries, compilers, SDKs and dependencies are the user's

1. **Status:** Partially Implemented
2. **How it was implemented:** See the relevant parts.
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Latest zip unconfirmed.

### F.4  Final directive: Whole local development environment works without internet

1. **Status:** Not Implemented
2. **How it was implemented:** See the relevant parts.
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Never tested offline.

### F.5  Final directive: Storage, CPU, RAM, GPU and battery optimisation is a priority

1. **Status:** Partially Implemented
2. **How it was implemented:** See the relevant parts.
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** Hooks only, no measurements.

### F.6  Final directive: Never cut features, extension compatibility or real Linux functionality in the name of optimisation

1. **Status:** Partially Implemented
2. **How it was implemented:** See the relevant parts.
3. **Rule compliance:** Partly.
4. **Deviations & technical justification:** None.
5. **Verification & pending work:** See 7.29.


## Final summary

### (A) Completed & verified features

**Seen working on the user's phone:**

- 2.2 Debian ARM64
- 2.3 PRoot
- 2.4 Linux base environment
- 2.16 Native libraries and runtime components
- 2.18 All needed infrastructure integrated with automatic setup
- 2.19 User never downloads from websites, opens Termux, installs Debian or configures Linux
- 2.20 First launch asks for permissions then prepares everything itself
- 2.24 Infrastructure installation and configuration is the app's job
- 3.24 Table row: Debian base environment = Automatic
- 3.25 Table row: PRoot infrastructure = Automatic if needed
- 3.28 Table row: IDE engine = Automatic
- 3.29 Table row: code-server = Automatic
- 4.1 Primary IDE engine is code-server
- 4.2 Runs inside Debian ARM64 and its UI appears in the Android WebView
- 4.3 Engine decision: Backend Debian ARM64
- 4.4 Engine decision: Linux environment PRoot-based
- 4.5 Engine decision: Frontend Android WebView
- 4.6 Engine decision: connection over localhost
- 4.12 Mandatory capability: Full editor workbench
- 5.2 Complete editor UI available on localhost
- 6.14 Prefer ARM64-native packages
- 9.1 Projects live in /storage/emulated/0/.Vscoderoid/
- 9.6 Correct Android permissions and storage access
- 12.1 Automatic: first launch sets up the needed infrastructure
- 12.2 Automatic: no separate Termux configuration
- 12.3 Automatic: Debian and Linux environment ready
- 12.5 Automatic: code-server ready
- 12.6 Automatic: localhost connection works
- 12.8 Development: Full editor workbench available
- F.1 Final directive: The app handles Android complexity and Linux infrastructure itself

**Verified only by reading the code or because it is a rule (no device needed):**

- 2.22 No X11 installed just for its name
- 2.23 GPU drivers, graphics bridges, emulation layers chosen by real need
- 4.10 VSCodium Desktop is not the primary engine
- 4.11 No second full IDE engine added for show
- 4.29 Do not claim all desktop extensions work
- 6.4 The target is not a hard limit
- 6.5 2-3 GB acceptable when a needed feature requires it
- 6.8 Identify the real need of each component
- 6.13 Do not bundle a separate Chromium when Electron is used
- 6.15 No unnecessary emulation layers
- 6.16 Remove unnecessary desktop services and background processes
- 6.22 Emulation layers only when truly required
- 6.23 Prefer native ARM64 versions of tools
- 6.24 Classify tools into the nine classes
- 6.25 Do not remove an important tool just to save storage
- 7.18 GPU: Turnip/Zink/VirGL only when needed and tested
- 8.39 No performance report based on guesses or marketing claims
- 9.4 App private data and user projects kept apart
- 9.7 Explain real Android storage restrictions if behaviour is limited
- 11.1 Freedom to choose the best technical solution within the goals
- 11.2 Primary engine stays code-server
- 11.3 Use VSCodium Desktop, OpenVSCode Server, Electron, WebView only when truly needed
- 11.6 No duplicate engines for one job
- 12.33 Storage and performance: 2-3 GB acceptable when needed
- 12.39 Completion: No fake features
- 12.40 Completion: No feature shown only in the UI and called implemented
- 12.42 Completion: Complete source code and correct folder structure

### (B) Incomplete / pending / broken features

**Reported broken by the user (fix written, not confirmed):**

- Open Folder did not use the public folder. Changes: editor opens /workspace by default, /sdcard and /storage binds, ~/workspace and ~/sdcard shortcuts.
- Extensions were installed without permission (21 shown). Changes: installer removed, cleanup-ext.sh uninstalls them once.
- Compilers and toolchains were installed automatically. Change: removed.

**Not implemented:**

- 2.5 Termux:X11 (if needed)
- 2.6 Display server (if needed)
- 2.7 Graphics integration
- 2.8 GPU acceleration and compatible drivers
- 3.9 Manual: Android SDK / NDK
- 3.26 Table row: Termux:X11 = Automatic if needed
- 3.27 Table row: Display and graphics integration = Automatic if needed
- 4.27 These capabilities must be really tested
- 4.28 If a desktop extension is limited: find the cause and a technical fix
- 5.20 Airplane Mode: editor opens
- 5.21 Airplane Mode: code editing works
- 5.22 Airplane Mode: files save
- 5.23 Airplane Mode: terminal works
- 5.24 Airplane Mode: installed extensions work
- 5.25 Airplane Mode: local builds run
- 5.26 Airplane Mode: local preview works
- 5.27 Real testing is mandatory (localhost alone is not proof)
- 6.9 Measure the storage cost of each component
- 6.26 Compare lighter alternatives by compatibility and capability
- 7.6 CPU: use available CPU effectively for builds
- 7.7 CPU: idle extension host must not do needless work
- 7.8 RAM: low-RAM mode
- 7.10 RAM: suspend idle language servers
- 7.11 RAM: check for memory leaks
- 7.14 GPU: detect GPU and device compatibility
- 7.16 GPU: choose between GPU and software rendering
- 7.17 GPU: pick drivers by device compatibility
- 7.19 GPU: llvmpipe as software fallback
- 7.22 Thermal: control resource use during long builds
- 7.27 Battery: real consumption test
- 8.1 Real testing and benchmarks are mandatory
- 8.2 Use Android Studio Profiler, Perfetto and Simpleperf
- 8.3 Benchmark before and after each important optimization
- 8.4 Measure: Idle CPU usage
- 8.5 Measure: Active editing CPU usage
- 8.6 Measure: Peak build CPU usage
- 8.8 Measure: Peak RAM usage
- 8.9 Measure: GPU rendering performance
- 8.10 Measure: App startup time
- 8.12 Measure: Extension search time
- 8.13 Measure: Extension installation time
- 8.14 Measure: Battery consumption
- 8.20 Measure: Offline startup time
- 8.21 Measure: Reconnection recovery time
- 8.24 Test scenario: Idle editor
- 8.25 Test scenario: Normal code editing
- 8.26 Test scenario: Multiple editor tabs
- 8.27 Test scenario: Extension search
- 8.28 Test scenario: Extension installation
- 8.29 Test scenario: Terminal commands
- 8.30 Test scenario: Local HTML preview
- 8.31 Test scenario: Python project
- 8.32 Test scenario: JavaScript project
- 8.33 Test scenario: C/C++ project
- 8.34 Test scenario: Git operations
- 8.35 Test scenario: Project build
- 8.36 Test scenario: Internet disabled
- 8.37 Test scenario: Low-RAM situation
- 8.38 Test scenario: Resuming the app from the background
- 10.3 Fix: extension search delay
- 10.4 Fix: extension installation delay
- 10.5 Fix: marketplace connection failures
- 10.7 Fix: extension host crashes
- 10.8 Fix: extension compatibility problems
- 10.9 Fix: extension update problems
- 12.16 Development: Debugging verified by a real test
- 12.25 Offline: Editor opens without internet
- 12.26 Offline: Installed extensions work
- 12.27 Offline: Terminal works
- 12.28 Offline: Local files save
- 12.29 Offline: Local projects build
- 12.30 Offline: Local preview works
- 12.31 Offline: No needless reconnection dialog
- 12.35 Storage and performance: CPU, RAM, GPU and battery benchmarks available
- 12.36 Storage and performance: APK size and installed storage measured separately
- 12.37 Storage and performance: Before/after optimisation reports available
- 12.41 Completion: All required components really work
- F.4 Final directive: Whole local development environment works without internet

**Modified:**

- 2.1 Termux infrastructure
- 6.21 ABI splits and native binary stripping

**Partially implemented:** 162 items, each listed above with its own 'Verification & pending work'. The most important open items:

- Real terminal, git, apt, pip, npm and compiler use on the phone
- Debugging session test
- Airplane Mode test of the whole editor
- Uninstall/reinstall check of /storage/emulated/0/.Vscoderoid
- All measurements: APK/Linux sizes, CPU, RAM, GPU, battery, thermal
- Latest zip (manual-tools policy, supervisor, thermal watcher, metrics, R8 release build) confirmed on the phone
- Node.js duplicate (code-server's bundled copy and the official one)
- Android 12+ background process killing
