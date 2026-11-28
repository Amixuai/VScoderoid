# 120-tool audit (what this build does with each item)

Legend: INCLUDED = installed/used. VIA = provided by another component. NOT USED = deliberately not in this
architecture. NOT YET = possible later, not in this build.

| # | Items | Status |
|---|-------|--------|
| 1 | Android ARM64 | INCLUDED (arm64-v8a only) |
| 2 | Kotlin | INCLUDED (app code) |
| 3 | Termux | NOT USED. Replaced by bundled PRoot; user installs nothing |
| 4 | PRoot | INCLUDED (ARM64 build bundled as native lib at CI time) |
| 5 | PRoot-Distro | VIA own installer (official Debian rootfs from the Debian project repo; gzip integrity only, no separate checksum; Node.js archive is SHA-256 verified) |
| 6-9 | Debian 13 ARM64, APT, DPKG, Bash | INCLUDED |
| 10 | Termux:X11 | NOT USED (no X server in this build) |
| 11 | SurfaceView | NOT USED (WebView renders the UI). TextureView: NOT USED |
| 12-17 | MotionEvent, X11 input bridge, IME, InputConnection, EditorInfo, InputMethodManager | VIA Android WebView (touch, mouse, soft/hardware keyboard handled natively) |
| 18 | Developer Keyboard | INCLUDED as a key bar: Esc, Tab, Ctrl, Alt, arrows, Home/End/PgUp/PgDn, symbols, ^C ^D ^Z ^L ^R ^S ^P |
| 19 | XKB | NOT USED (browser keymaps) |
| 20-21 | Clipboard bridge, density/DPI | VIA WebView |
| 22-27, 109 | SAF family | NOT YET. Direct all-files access is used instead; SAF fallback only matters if that permission is refused |
| 28-30 | MANAGE_EXTERNAL_STORAGE, storage bridge, bind mount | INCLUDED (`.Vscoderoid` -> `/workspace`); read/write/rename/delete self-test on every start |
| 31 | Symlinks | LIMITED on shared storage (see README) |
| 32 | File watcher | Android FileObserver check at start (logged); VS Code watcher runs inside Debian |
| 33-43 | Openbox, D-Bus, AT-SPI2, GTK, XDG portal, xdg-utils, MIME db, fontconfig, FreeType, PulseAudio, libinput | NOT USED (no Linux desktop). Fonts come from Android WebView. Audio: NOT YET |
| 44-50 | Mesa, Vulkan, Turnip, Zink, VirGL, llvmpipe, X11 utils | NOT USED (WebView uses Android's own GPU path) |
| 51-52, 54, 59 | Electron, Chromium, VSCodium, standalone Chromium | NOT USED. Replaced by code-server (VS Code core) + Android WebView (Chromium). Previews open in a popup WebView |
| 53, 73-74 | Node.js, npm, npx | INCLUDED (official ARM64 build) |
| 55-58 | Open VSX, Extension Host, LSP, DAP | INCLUDED via code-server + extensions |
| 60-69 | GCC, G++, Clang, LLVM, GDB, LLDB, CMake, Ninja, Make, pkg-config | INCLUDED (GCC/GDB/CMake/Ninja/Make core; Clang/LLVM/LLDB/clangd stage 2) |
| 70-72 | Python, pip, venv | INCLUDED |
| 75-77 | JDK 21, Gradle 8.9, Maven | INCLUDED (stage 2) |
| 78-80 | Go, Rust, Cargo | INCLUDED (stage 2, Debian packages) |
| 81-83 | PHP, Ruby, Perl | INCLUDED (PHP/Ruby stage 2, Perl in base) |
| 84-85 | SQLite, PostgreSQL client | INCLUDED (client only; no server) |
| 86-89 | Git, OpenSSH, ssh-agent, credential helper | Git/OpenSSH/ssh-agent INCLUDED. Credential helper: not configured, use SSH keys |
| 90-95 | ripgrep, fd, tar, unzip, zip, rsync | INCLUDED |
| 96-99 | Box64, Box86, FEX-Emu, QEMU user | NOT YET (ARM64-native first; add only if a workload needs x86 binaries) |
| 100-103 | Android NDK, JNI, Android SDK, Android Gradle plugin | NOT YET. Google's SDK build tools are x86-64 only, so building Android apps on-device needs a separate ARM64 solution |
| 104, 107 | Coroutines, WorkManager | NOT USED (plain threads / foreground service) |
| 105-106, 108 | Foreground service, WakeLock, lifecycle | INCLUDED (wake lock only during installs, auto-expires) |
| 110 | File descriptor bridge | NOT USED (no SAF bridge in this build) |
| 111-112 | LSP/DAP server collections | VIA extensions + clangd, typescript-language-server |
| 113 | Tree-sitter | NOT USED (VS Code uses TextMate grammars) |
| 114 | Shell integration | VIA VS Code terminal |
| 115 | Crash/process monitoring | Log file + error screen with Retry (no dashboard) |
| 116 | File lock management | NOT USED (OS-level only) |
| 117 | SQLite JDBC | NOT BUNDLED (add through Maven/Gradle when a project needs it) |
| 118-119 | Compression libs, TLS | INCLUDED (zlib, xz, zstd, bzip2, OpenSSL, ca-certificates) |
| 120 | Network diagnostics | INCLUDED (ip, ping, dig, nc, traceroute) |

Extra beyond the PDF: C#/.NET (best effort), Kotlin compiler, TypeScript. No extensions are installed automatically.

## Not tested
Nothing here has been run on a phone or compiled in the authoring environment. Every "INCLUDED" means
"wired up in the code and scripts". Real status comes from your first CI run and device logs.
