#!/bin/bash
# vscoderoid-info: prints real numbers measured on this phone (storage, memory, startup time).
M=/var/lib/vscoderoid
echo "== Recorded by the app =="
[ -f "$M/metrics.txt" ] && cat "$M/metrics.txt" || echo "(nothing recorded yet)"
[ -f "$M/rootfs-source.txt" ] && { echo; echo "== Debian download source =="; cat "$M/rootfs-source.txt"; }
echo
echo "== Linux environment size, live (MB) =="
du -scm /usr /var /etc /opt /root /srv /home 2>/dev/null | tail -1
for d in /usr/local/lib /usr/lib /usr/share /var/lib/apt /var/cache/apt /root /opt; do
  [ -d "$d" ] && du -sm "$d" 2>/dev/null
done
echo
echo "== Memory =="
free -m 2>/dev/null || grep -E 'MemTotal|MemAvailable' /proc/meminfo
echo
echo "== Biggest processes by memory =="
ps -eo pid,pcpu,pmem,rss,comm --sort=-rss 2>/dev/null | head -10

echo
echo "== Storage by part (MB) =="
echo "APK (Android side): see apk_bytes above; installed size is in Settings > Apps > Vscoderoid"
part() { printf '%-34s %s\n' "$1" "$(du -scm $2 2>/dev/null | tail -1 | cut -f1)"; }
part "Editor (code-server + its Node)" "/usr/local/lib/code-server-*"
part "npm / global Node packages" "/usr/local/lib/node_modules /usr/local/include"
part "Extensions" "/root/.local/share/code-server/extensions"
part "Languages you installed" "/usr/lib/jvm /usr/lib/go* /usr/lib/gcc /usr/lib/rustlib /root/.cargo /root/.rustup /root/go /root/.m2 /root/.gradle"
part "Debian system + base tools (rest)" "/usr/bin /usr/lib/x86_64-linux-gnu /usr/lib/aarch64-linux-gnu /usr/share /var/lib/dpkg /var/lib/apt /etc"
echo "Node binaries (should be 1 real file):"; ls -l /usr/local/bin/node 2>/dev/null; ls /usr/local/bin/node.official 2>/dev/null
