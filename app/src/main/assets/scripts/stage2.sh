#!/bin/bash
# Second stage: compilers, debuggers and language runtimes (no extensions).
# Runs in the background while the editor is already usable. Each step is resumable.
set -u
export DEBIAN_FRONTEND=noninteractive
M=/var/lib/vscoderoid
mkdir -p "$M"
pending=0
TOTAL=11
idx=0

say() { echo "[stage2] $*"; }

step() {  # step <name> <command...>
  local name=$1; shift
  idx=$((idx + 1))
  echo "##STEP $(( (idx - 1) * 100 / TOTAL )) $(( idx * 100 / TOTAL )) Installing $name"
  [ -e "$M/$name.done" ] && return 0
  local fails=0; [ -e "$M/$name.fail" ] && fails=$(cat "$M/$name.fail")
  if [ "$fails" -ge 2 ]; then say "skip $name (failed twice)"; return 0; fi
  say "installing $name"
  if "$@"; then touch "$M/$name.done"; say "$name ok"
  else echo $((fails + 1)) > "$M/$name.fail"; say "$name FAILED"; pending=1; fi
}

apt_in() { apt-get -o APT::Status-Fd=3 install -y --no-install-recommends "$@" 3>&1; }
apt-get update >/dev/null 2>&1 || true

step llvm   apt_in clang clangd lldb lld llvm
step jdk    apt_in openjdk-21-jdk-headless maven
step go     apt_in golang-go
step rust   apt_in rustc cargo
step php    apt_in php-cli php-xml php-mbstring php-curl php-sqlite3
step ruby   apt_in ruby ruby-dev
step extras apt_in postgresql-client libcurl4-openssl-dev libffi-dev libreadline-dev traceroute tree htop

gradle_install() {
  curl -fsSL https://services.gradle.org/distributions/gradle-8.9-bin.zip -o /tmp/gradle.zip &&
  unzip -q -o /tmp/gradle.zip -d /opt && rm -rf /usr/local/gradle && mv /opt/gradle-8.9 /usr/local/gradle &&
  rm -f /tmp/gradle.zip
}
step gradle gradle_install

kotlin_install() {
  curl -fsSL -L https://github.com/JetBrains/kotlin/releases/download/v2.0.21/kotlin-compiler-2.0.21.zip -o /tmp/kotlin.zip &&
  unzip -q -o /tmp/kotlin.zip -d /opt && rm -f /tmp/kotlin.zip
}
step kotlin kotlin_install

step typescript npm install -g typescript typescript-language-server

dotnet_install() {
  curl -fsSL https://dot.net/v1/dotnet-install.sh -o /tmp/dotnet-install.sh &&
  bash /tmp/dotnet-install.sh --channel LTS --install-dir /root/.dotnet
}
step dotnet dotnet_install   # best effort: .NET under proot is not guaranteed to run

# Extensions are never installed automatically: the user installs what they want from the Extensions view.

if [ "$pending" -eq 0 ]; then touch "$M/stage2.done"; say "stage 2 complete"
else say "stage 2 finished with retryable failures; will retry on next start"; fi
