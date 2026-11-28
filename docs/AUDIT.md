# 120-tool audit, grouped as the spec asks

Storage cost per item has NOT been measured (no phone or network in the authoring environment). The app records real
numbers on the device; read them with `vscoderoid-info`.

## 1. Automatic core infrastructure
1 Android ARM64, 2 Kotlin, 4 PRoot (bundled ARM64 build), 5 PRoot-Distro (replaced by own installer, official Debian
rootfs), 6-9 Debian 13 / APT / DPKG / Bash, 28-30 all-files access + storage bridge + bind mount, 105-106, 108
foreground service / narrow wake lock (install only) / lifecycle, 3 Termux (NOT needed: replaced by bundled PRoot).

## 2. IDE engine components
code-server (VS Code workbench) with 53 Node.js (bundled inside code-server), 55 Open VSX, 56 Extension Host, 57 LSP and
58 DAP (provided by extensions the user installs), 114 shell integration (VS Code terminal), 18 key bar (Esc, Tab, Ctrl,
Alt, arrows, symbols), 20-21 clipboard / DPI (WebView).

## 3. Linux base components (automatic, minimal)
git (86), OpenSSH client (87-88), curl/wget, zip/unzip (93-94), xz, procps, nano, less, 119 ca-certificates,
84-85 not installed (sqlite/psql are user installs). 70-72 Python + pip + venv and 73-74 Node.js + npm/npx are installed
as runtimes because the spec's own examples use `pip install` and `npm install`. Node.js therefore exists twice
(code-server's bundled copy and the official one for npm): de-duplicating needs a version-matching risk we did not
take blindly; revisit after measuring.

## 4. Graphics and display: not used
10 Termux:X11, 11 SurfaceView, TextureView, 33 Openbox, 34 D-Bus, 35-43 GTK/AT-SPI/portals/fonts/audio/libinput, 44-50 Mesa,
Vulkan, Turnip, Zink, VirGL, llvmpipe. The editor is a web page rendered by Android WebView, which already uses the phone's
GPU compositing. No X server, so nothing to accelerate. Capability not available: Linux GUI desktop apps.

## 5. Runtime and native libraries
Debian's own libc/libstdc++ only. 118 compression: zlib/xz/zstd come with Debian base as needed.

## 6. Manual developer tools (user installs, nothing preinstalled)
60-69 GCC, G++, Clang, LLVM, GDB, LLDB, CMake, Ninja, Make, pkg-config; 75-77 JDK, Gradle, Maven; 78-83 Go, Rust, Cargo,
PHP, Ruby, Perl (Perl ships with Debian); 90-92, 95 ripgrep, fd, rsync; 117 SQLite JDBC; 100-103 Android SDK/NDK
(note: Google's SDK build-tools are x86-64 only, so a working on-device Android SDK needs a separate ARM64 solution);
111-112 LSP/DAP servers; 113 tree-sitter (VS Code uses TextMate grammars). All are installable with the real
`apt` / `pip` / `npm` / `cargo` commands.

## 7. Optional components
22-27, 109-110 SAF bridges: not implemented (direct all-files access is used; SAF would only matter if that permission is
refused). 116 file locks: OS-level only.

## 8. Device-specific / emulation
96-99 Box64, Box86, FEX-Emu, QEMU: not installed (ARM64-native first; add only for a proven x86 need).

## 9. Unnecessary or duplicate
Electron/Chromium/VSCodium (51-52, 54, 59): not used, a second IDE engine would only add storage. 104 Coroutines,
107 WorkManager: not needed. 12-17, 19 input classes: handled by Android WebView itself.

## Not verified (cannot be done without a phone)
Benchmarks (CPU, RAM, GPU, battery, thermal, startup), airplane-mode test, debugging session test, low-RAM test.
Tools provided for you to measure: `vscoderoid-info`, recorded metrics, thermal log, Android Studio Profiler / Perfetto /
Simpleperf on your device.
