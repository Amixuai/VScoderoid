#!/bin/bash
# First-run provisioning inside Debian 13 (runs under proot). Idempotent.
# Lines starting with "##STEP from to label" drive the progress bar in the app.
set -u
export DEBIAN_FRONTEND=noninteractive
M=/var/lib/vscoderoid
DL=/opt/vscoderoid/dl
mkdir -p "$M" "$DL"

say()   { echo "[core] $*"; }
step()  { echo "##STEP $1 $2 $3"; }
retry() { local i; for i in 1 2 3; do "$@" && return 0; say "retry $i: $*"; sleep 5; done; return 1; }
# apt with machine-readable progress on fd 3 (dlstatus:/pmstatus: lines read by the app)
apt_run() { apt-get -o APT::Status-Fd=3 "$@" 3>&1; }

step 0 5 "Updating package lists"
retry apt_run update || { say "apt update failed"; exit 1; }

step 5 55 "Installing base tools (compilers, git, Python)"
retry apt_run install -y --no-install-recommends \
  ca-certificates curl wget git openssh-client rsync zip unzip xz-utils bzip2 zstd tar \
  ripgrep fd-find build-essential gdb cmake ninja-build pkg-config \
  python3 python3-pip python3-venv python3-dev \
  sqlite3 libsqlite3-dev libssl-dev zlib1g-dev \
  procps iproute2 iputils-ping dnsutils netcat-openbsd less nano jq file \
  || { say "base package install failed"; exit 1; }
ln -sf "$(command -v fdfind)" /usr/local/bin/fd 2>/dev/null || true

# ---- Node.js (official ARM64 build; the app normally downloads it with a progress bar) --------
step 55 65 "Installing Node.js"
if ! command -v node >/dev/null 2>&1; then
  if [ ! -f "$DL/node.tar.xz" ]; then
    say "Node.js archive missing, downloading"
    NB=https://nodejs.org/dist/latest-v22.x
    retry curl -fsSL "$NB/SHASUMS256.txt" -o /tmp/node.sums || exit 1
    fn=$(awk '/linux-arm64\.tar\.xz$/{print $2}' /tmp/node.sums)
    sum=$(awk '/linux-arm64\.tar\.xz$/{print $1}' /tmp/node.sums)
    [ -n "$fn" ] || { say "could not find Node.js ARM64 archive"; exit 1; }
    retry curl -fsSL "$NB/$fn" -o "$DL/node.tar.xz" || exit 1
    echo "$sum  $DL/node.tar.xz" | sha256sum -c - || { say "Node.js checksum mismatch"; rm -f "$DL/node.tar.xz"; exit 1; }
  fi
  tar -xJf "$DL/node.tar.xz" -C /usr/local --strip-components=1 --no-same-owner \
      --exclude='*/CHANGELOG.md' --exclude='*/README.md' --exclude='*/LICENSE' \
      || { say "Node.js unpack failed"; rm -f "$DL/node.tar.xz"; exit 1; }
  rm -f "$DL/node.tar.xz" /tmp/node.sums
fi
npm config set bin-links false --global || true

# ---- global git defaults suitable for shared storage ------------------------------------------
git config --global core.symlinks false
git config --global core.fileMode false
git config --global init.defaultBranch main
git config --global --add safe.directory '*'

# ---- code-server (real VS Code: extension host, terminal, debugger UI) -------------------------
step 65 95 "Installing code-server (VS Code)"
if ! command -v code-server >/dev/null 2>&1; then
  if [ -f "$DL/code-server.tar.gz" ]; then
    d=$(tar -tzf "$DL/code-server.tar.gz" | head -1 | cut -d/ -f1)
    mkdir -p /usr/local/lib
    tar -xzf "$DL/code-server.tar.gz" -C /usr/local/lib --no-same-owner \
      || { say "code-server unpack failed"; rm -f "$DL/code-server.tar.gz"; exit 1; }
    ln -sfn "/usr/local/lib/$d/bin/code-server" /usr/local/bin/code-server
    rm -f "$DL/code-server.tar.gz"
  else
    say "code-server archive missing, using official installer"
    retry curl -fsSL https://code-server.dev/install.sh -o /tmp/cs-install.sh || exit 1
    retry sh /tmp/cs-install.sh --method=standalone --prefix=/usr/local || exit 1
    rm -f /tmp/cs-install.sh
  fi
fi
command -v code-server >/dev/null 2>&1 || { say "code-server missing after install"; exit 1; }

# ---- editor settings: stored in the public workspace so they survive reinstall ------------------
step 95 100 "Finishing setup"
S=/workspace/.vscoderoid-settings
U=/root/.local/share/code-server/User
mkdir -p "$S" "$U"
if [ ! -e "$S/settings.json" ]; then
cat > "$S/settings.json" <<'JSON'
{
  "telemetry.telemetryLevel": "off",
  "workbench.startupEditor": "none",
  "security.workspace.trust.enabled": false,
  "editor.fontSize": 14,
  "editor.minimap.enabled": false,
  "editor.formatOnSave": false,
  "files.autoSave": "afterDelay",
  "terminal.integrated.fontSize": 13,
  "terminal.integrated.defaultProfile.linux": "bash",
  "clangd.path": "/usr/bin/clangd",
  "java.jdt.ls.java.home": "/usr/lib/jvm/java-21-openjdk-arm64",
  "git.openRepositoryInParentFolders": "always",
  "extensions.autoUpdate": false,
  "extensions.ignoreRecommendations": true
}
JSON
fi
[ -e "$S/keybindings.json" ] || echo '[]' > "$S/keybindings.json"
for f in settings.json keybindings.json; do ln -sfn "$S/$f" "$U/$f"; done

touch "$M/core.done"
say "core setup complete"
