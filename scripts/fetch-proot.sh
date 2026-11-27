#!/usr/bin/env bash
# Downloads the ARM64 proot build (+ loader + libtalloc) from the Termux package repository and
# places them in app/src/main/jniLibs/arm64-v8a so Gradle packages them as native libraries.
set -euo pipefail

BASE="https://packages.termux.dev/apt/termux-main"
OUT="$(cd "$(dirname "$0")/.." && pwd)/app/src/main/jniLibs/arm64-v8a"
WORK="$(mktemp -d)"
mkdir -p "$OUT"
cd "$WORK"

curl -fsSL "$BASE/dists/stable/main/binary-aarch64/Packages" -o Packages

find_deb() {
  awk -v pkg="$1" 'BEGIN{RS="";FS="\n"}
    { name=""; file="";
      for(i=1;i<=NF;i++){ if($i ~ /^Package: /) name=substr($i,10); if($i ~ /^Filename: /) file=substr($i,11) }
      if(name==pkg){print file; exit} }' Packages
}

for p in proot libtalloc; do
  f="$(find_deb "$p")"
  [ -n "$f" ] || { echo "ERROR: package $p not found in Termux repo index"; exit 1; }
  echo "Fetching $f"
  curl -fsSL "$BASE/$f" -o "$p.deb"
  mkdir "x-$p"
  ( cd "x-$p" && ar x "../$p.deb" && tar -xf data.tar.* )
done

PROOT="$(find x-proot -type f -name proot -path '*/bin/*' | head -1)"
LOADER="$(find x-proot -type f -name loader -path '*libexec/proot*' | head -1)"
TALLOC="$(find x-libtalloc -type f -name 'libtalloc.so*' | head -1)"
for v in PROOT LOADER TALLOC; do
  [ -n "${!v}" ] || { echo "ERROR: could not locate $v in extracted packages"; exit 1; }
done

cp "$PROOT"  "$OUT/libproot.so"
cp "$LOADER" "$OUT/libproot-loader.so"
cp "$TALLOC" "$OUT/libtalloc.so"
chmod 755 "$OUT"/*.so

echo "--- dynamic dependencies of proot (must be Android system libs + libtalloc only) ---"
readelf -d "$OUT/libproot.so" | grep NEEDED || true
if readelf -d "$OUT/libproot.so" | grep NEEDED | grep -vE 'libc\.so|libdl\.so|libm\.so|liblog\.so|libtalloc\.so'; then
  echo "ERROR: proot needs an extra library that is not bundled yet. Add it to this script."
  exit 1
fi
ls -l "$OUT"
