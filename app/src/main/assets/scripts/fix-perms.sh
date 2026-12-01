#!/bin/sh
# Run by apt after every install: some files (for example /usr/bin/cmake) arrive without the execute bit.
for d in /usr/bin /usr/sbin /usr/local/bin /usr/local/sbin; do
  [ -d "$d" ] && find "$d" -maxdepth 1 -type f ! -perm -u+x -exec chmod 755 {} + 2>/dev/null
done
exit 0
