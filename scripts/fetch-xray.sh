#!/usr/bin/env bash
# Downloads Xray-core for Android and puts it at app/src/main/jniLibs/<abi>/libxray.so
# Usage: scripts/fetch-xray.sh [version, e.g. v26.11.9]  (default: latest)
set -euo pipefail
cd "$(dirname "$0")/.."
VER="${1:-latest}"
if [ "$VER" = latest ]; then BASE="https://github.com/XTLS/Xray-core/releases/latest/download"
else BASE="https://github.com/XTLS/Xray-core/releases/download/$VER"; fi
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
for pair in "arm64-v8a:arm64-v8a" "x86_64:amd64"; do
  abi=${pair%%:*}; asset=${pair##*:}
  echo ">> $abi  ($asset)"
  curl -fsSL -o "$tmp/$abi.zip" "$BASE/Xray-android-$asset.zip"
  curl -fsSL -o "$tmp/$abi.dgst" "$BASE/Xray-android-$asset.zip.dgst"
  want=$(sed -n 's/^SHA2-256= *//p' "$tmp/$abi.dgst" | tr -d '[:space:]')
  got=$(sha256sum "$tmp/$abi.zip" | cut -d' ' -f1)
  [ -n "$want" ] && [ "$want" = "$got" ] || { echo "!! checksum mismatch for $asset"; exit 1; }
  echo "   sha256 ok"
  mkdir -p "app/src/main/jniLibs/$abi"
  unzip -p "$tmp/$abi.zip" xray > "app/src/main/jniLibs/$abi/libxray.so"
  chmod 755 "app/src/main/jniLibs/$abi/libxray.so"
done
echo "done"; ls -l app/src/main/jniLibs/*/libxray.so
