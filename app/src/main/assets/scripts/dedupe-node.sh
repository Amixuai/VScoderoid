#!/bin/bash
# One Node.js runtime: `node` is code-server's own binary (npm and npx keep working from the official package files).
M=/var/lib/vscoderoid
mkdir -p "$M"
[ -e "$M/node-shared.done" ] && exit 0
CSN=$(ls -d /usr/local/lib/code-server-*/lib/node 2>/dev/null | head -1)
if [ -z "$CSN" ] || [ ! -x "$CSN" ]; then echo "[dedupe] code-server node not found, nothing changed"; exit 0; fi
if [ -L /usr/local/bin/node ]; then touch "$M/node-shared.done"; exit 0; fi
mv /usr/local/bin/node /usr/local/bin/node.official 2>/dev/null
ln -s "$CSN" /usr/local/bin/node
if node --version >/dev/null 2>&1 && npm --version >/dev/null 2>&1; then
  rm -f /usr/local/bin/node.official
  touch "$M/node-shared.done"
  echo "[dedupe] node is now shared with code-server"
else
  rm -f /usr/local/bin/node
  mv /usr/local/bin/node.official /usr/local/bin/node 2>/dev/null
  echo "[dedupe] shared node did not work; kept the official one"
fi
exit 0
