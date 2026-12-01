# Vscoderoid

VS Code on Android (ARM64, no root). **code-server** (the VS Code web workbench and Extension Host) runs inside a
real Debian 13 environment (bundled PRoot, no Termux) and is shown in an Android WebView over localhost.

## Build
1. Upload this folder to a GitHub repo (keep `.github`). 2. Actions -> Build APK -> Run workflow.
3. Install the artifact `Vscoderoid-debug-apk`. (`Vscoderoid-release-apk` is an optional smaller build with R8 and
   resource shrinking; if it is missing the debug APK is still fine.)

## What the app installs by itself (Part A) and what you install (Part B)
| Automatic (first launch, internet needed once) | You install when you need it |
|---|---|
| Debian 13 ARM64 base, APT/DPKG, bash | Extensions (Extensions view, Open VSX) |
| code-server (VS Code) + integrated terminal | GCC/G++, Clang, CMake, Ninja, Make: `apt install ...` |
| git, ssh client, curl, wget, zip/unzip | JDK, Maven, Gradle, Rust, Go, PHP, Ruby, .NET, Android SDK/NDK |
| Python 3 + pip + venv, Node.js + npm | Python libraries (`pip install`), npm packages, cargo crates |
| Android storage integration, keyboard bar | Project dependencies |

Nothing else is installed without you asking. Package lists are kept, so `apt install gcc g++` works immediately.

## Files
- Projects: `/storage/emulated/0/.Vscoderoid` = `/workspace` in Debian. The editor opens it and remembers the last
  folder you opened. Whole phone storage is `/sdcard`; `~/workspace` and `~/sdcard` are shortcuts in the home folder.
- Editor settings/keybindings: `/workspace/.vscoderoid-settings` (one hidden folder, survives reinstall).
- Shared-storage rules: no symlinks, no executable bit on `/workspace`. Build programs you want to run outside it
  (`gcc x.c -o /root/a.out`), `python3 -m venv --copies .venv`. npm uses `bin-links=false`, Cargo builds in `/root/.cargo-target`.

## Offline and recovery
After the first setup nothing needs internet: the editor is served from 127.0.0.1. If the editor server stops, the app
restarts it (up to 5 times) and the page reloads by itself; auto-save is on so edits are not lost.

## Measuring (no guesses)
Type `vscoderoid-info` in the terminal: storage by component, memory, biggest processes, plus numbers the app records
(`first_setup_seconds`, `editor_startup_seconds`, `apk_bytes`, `rootfs_bytes`, last thermal level).

## Known limits
PRoot is not a VM (no FUSE, no systemd, no Docker). Android 12+ may kill background processes. No Linux desktop/X11
apps. See docs/AUDIT.md for the full 120-tool audit and what is not verified.

## Storage modes (update 3)
- Default workspace: `/storage/emulated/0/.VScoderoid-Pro` (with `.nomedia`), shown as `/workspace` in Debian.
  Older builds used `.Vscoderoid`; those projects are still reachable as `/sdcard/.Vscoderoid` (type the path in Open Folder).
- The app asks for normal storage access (not "All files access"). If you decline, choose "Continue without storage access":
  projects then live inside the app and nothing is requested.
- Open Folder starts Android's folder picker. A folder the app can write to opens directly (no copy, no links).
  Any other folder (SD card, or when access was declined) is copied into the app and synced back automatically;
  dependency folders (node_modules, .venv, target, build, ...) stay inside the app only. Picking a folder never changes
  the default workspace.
- Editor settings are private to the app (`/root/.local/share/code-server/User`), theme `Dark+`.
