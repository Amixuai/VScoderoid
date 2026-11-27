#!/bin/bash
# First-run provisioning inside Debian 13 (runs under proot). Idempotent.
set -u
export DEBIAN_FRONTEND=noninteractive
M=/var/lib/vscoderoid
mkdir -p "$M"

say()   { echo "[core] $*"; }
retry() { local i; for i in 1 2 3; do "$@" && return 0; say "retry $i: $*"; sleep 5; done; return 1; }

say "apt update"
retry apt-get update || { say "apt update failed"; exit 1; }

say "base packages"
retry apt-get install -y --no-install-recommends \
  ca-certificates curl wget git openssh-client rsync zip unzip xz-utils bzip2 zstd tar \
  ripgrep fd-find build-essential gdb cmake ninja-build pkg-config \
  python3 python3-pip python3-venv python3-dev \
  sqlite3 libsqlite3-dev libssl-dev zlib1g-dev \
  procps iproute2 iputils-ping dnsutils netcat-openbsd less nano jq file \
  || { say "base package install failed"; exit 1; }
ln -sf "$(command -v fdfind)" /usr/local/bin/fd 2>/dev/null || true

# ---- Node.js (official ARM64 build from nodejs.org, checksum verified) --------------------------
if ! command -v node >/dev/null 2>&1; then
  say "Node.js"
  NB=https://nodejs.org/dist/latest-v22.x
  retry curl -fsSL "$NB/SHASUMS256.txt" -o /tmp/node.sums || exit 1
  fn=$(awk '/linux-arm64\.tar\.xz$/{print $2}' /tmp/node.sums)
  sum=$(awk '/linux-arm64\.tar\.xz$/{print $1}' /tmp/node.sums)
  [ -n "$fn" ] || { say "could not find Node.js ARM64 archive"; exit 1; }
  retry curl -fsSL "$NB/$fn" -o /tmp/node.tar.xz || exit 1
  echo "$sum  /tmp/node.tar.xz" | sha256sum -c - || { say "Node.js checksum mismatch"; exit 1; }
  tar -xJf /tmp/node.tar.xz -C /usr/local --strip-components=1 --no-same-owner \
      --exclude='*/CHANGELOG.md' --exclude='*/README.md' --exclude='*/LICENSE'
  rm -f /tmp/node.tar.xz /tmp/node.sums
fi
npm config set bin-links false --global || true

# ---- global git defaults suitable for shared storage ------------------------------------------
git config --global core.symlinks false
git config --global core.fileMode false
git config --global init.defaultBranch main
git config --global --add safe.directory '*'

# ---- code-server (real VS Code: extension host, terminal, debugger UI) -------------------------
if ! command -v code-server >/dev/null 2>&1; then
  say "code-server (official standalone release)"
  retry curl -fsSL https://code-server.dev/install.sh -o /tmp/cs-install.sh || exit 1
  retry sh /tmp/cs-install.sh --method=standalone --prefix=/usr/local || exit 1
  rm -f /tmp/cs-install.sh
fi
command -v code-server >/dev/null 2>&1 || { say "code-server missing after install"; exit 1; }

# ---- editor settings: stored in the public workspace so they survive reinstall ------------------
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
  "extensions.autoUpdate": false
}
JSON
fi
[ -e "$S/keybindings.json" ] || echo '[]' > "$S/keybindings.json"
for f in settings.json keybindings.json; do ln -sfn "$S/$f" "$U/$f"; done

touch "$M/core.done"
say "core setup complete"
