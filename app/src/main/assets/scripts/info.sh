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
