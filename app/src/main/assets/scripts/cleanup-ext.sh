#!/bin/bash
# One-time: removes the extensions that earlier builds of this app installed automatically.
M=/var/lib/vscoderoid
for m in "$M"/ext-*.done; do
  [ -e "$m" ] || continue
  id=$(basename "$m" .done); id=${id#ext-}
  echo "[cleanup] removing auto-installed extension $id"
  code-server --uninstall-extension "$id" || true
  rm -f "$m"
done
rm -f "$M"/ext-*.fail
touch "$M/ext-cleanup.done"
