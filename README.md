# Vscoderoid

VS Code on Android (ARM64, no root): a real Debian 13 environment running inside the app via a bundled
PRoot, with **code-server** (the VS Code core: Monaco editor, Extension Host, integrated terminal,
debugger UI, Open VSX) shown in an Android WebView. No Termux, no manual downloads, no commands for the user.

## Build (no coding needed)
1. Create a GitHub repo and upload everything in this folder (keep the `.github` folder).
2. Open **Actions → Build APK → Run workflow** (it also runs on every push).
3. When it is green, download the artifact `Vscoderoid-debug-apk`, unzip, install the APK.
4. If it is red, send the failing step's log text back. If the app itself shows an error, tap "Share log" and send that.

The workflow downloads the ARM64 `proot` + loader + `libtalloc` + `libandroid-shmem` from the Termux package repository and
bundles them in the APK as native libraries (Android 10+ only allows running binaries from there).

## First run (automatic)
1. Allow "all files access" (projects live in `/storage/emulated/0/.Vscoderoid`, `.nomedia` inside).
2. The app downloads the official Debian 13 ARM64 rootfs (progress bar with MB, MB/s and time left) and unpacks it (second progress bar).
3. Core stage: git, ssh, GCC/G++, GDB, CMake, Ninja, Make, Python (+pip, venv), Node.js (official ARM64 build),
   ripgrep, fd, sqlite, curl, rsync, zip… and code-server.
4. The editor opens. Stage 2 keeps installing in the background (notification shows it): Clang/LLDB/clangd,
   JDK 21, Maven, Gradle, Go, Rust/Cargo, PHP, Ruby, Kotlin, TypeScript + language server, .NET (best effort)
   No extension is ever installed automatically; install what you want from the Extensions view (Open VSX).

Expected total size: roughly 2.5–3.5 GB once stage 2 finishes (the APK itself is small).

## Where things live
- Projects: `/storage/emulated/0/.Vscoderoid` (visible inside Debian as `/workspace`). No sub-folders are forced.
- Editor settings + keybindings: `/workspace/.vscoderoid-settings` (one hidden folder, survives reinstall).
- Debian system, extensions, toolchains: app-private storage (recreated automatically after reinstall).

## Known limits (shared-storage rules, not bugs we can remove)
- `/workspace` is Android shared storage: **no symlinks and no executable bit**.
  - Build output that you want to *run* must go outside it, e.g. `cmake -B /root/build`, `gcc x.c -o /root/a.out`
    (Cargo is already redirected to `/root/.cargo-target`).
  - Python venv: `python3 -m venv --copies .venv`. npm is preconfigured with `bin-links=false`
    (use `node node_modules/<pkg>/…` or `npx`); git uses `core.symlinks=false`.
- PRoot is not a VM: no FUSE, no real mounts, no systemd/Docker.
- Android 12+ can kill many background child processes ("phantom process killer"). If the editor dies in the
  background, tell us the Android version/phone; there is no app-side fix that works on every phone.
- Desktop Linux GUI apps (GTK, X11) are not included in this architecture. See docs/AUDIT.md.

## Engine
code-server (Coder) = the real VS Code web workbench and Extension Host, served from inside Debian and shown in an
Android WebView. It is not VSCodium Desktop (Electron), not OpenVSCode Server, not a custom editor.

## Opening folders
- The editor opens `/workspace` (= `/storage/emulated/0/.Vscoderoid`) and remembers the last folder you opened.
- Whole phone storage is visible inside Debian as `/sdcard` (SD cards under `/storage/<id>`), so File > Open Folder
  can browse it.
- The **Folder** key at the left of the key bar opens the Android folder picker and opens the chosen folder.
  Android hides some folders from its picker (storage root, Download, Android/data, hidden folders); use
  File > Open Folder and type `/workspace` or `/sdcard/...` for those.
