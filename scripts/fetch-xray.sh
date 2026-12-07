#!/usr/bin/env bash
# Downloads Xray-core for Android and puts it at app/src/main/jniLibs/<abi>/libxray.so
#
# Usage: scripts/fetch-xray.sh            the version pinned below (what releases ship)
#        scripts/fetch-xray.sh v26.12.1   another version, to try it before pinning
#
# The pinned hashes are the point: the .dgst file comes from the same release as the zip,
# so on its own it only catches a broken download, not a replaced one. A release build takes
# exactly the binary recorded here. To move to a new Xray, run the script with that version,
# test it, then copy the printed hashes into XRAY_VERSION and the SHA256_* lines.
set -euo pipefail
cd "$(dirname "$0")/.."

XRAY_VERSION="v26.11.9"
SHA256_arm64_v8a="edcefc25b9b3195b11e18624c8269a969d6aabc39c6298a9a5ab29de15d46f3b"
SHA256_x86_64="48c266cdb9660dade968814e2f91d84e6aff534b7c3762ca3e385fb8aa475bd8"

VER="${1:-$XRAY_VERSION}"
BASE="https://github.com/XTLS/Xray-core/releases/download/$VER"
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
for pair in "arm64-v8a:arm64-v8a" "x86_64:amd64"; do
  abi=${pair%%:*}; asset=${pair##*:}
  echo ">> $abi  ($asset, $VER)"
  curl -fsSL -o "$tmp/$abi.zip" "$BASE/Xray-android-$asset.zip"
  curl -fsSL -o "$tmp/$abi.dgst" "$BASE/Xray-android-$asset.zip.dgst"
  dgst=$(sed -n 's/^SHA2-256= *//p' "$tmp/$abi.dgst" | tr -d '[:space:]')
  got=$(sha256sum "$tmp/$abi.zip" | cut -d' ' -f1)
  [ -n "$dgst" ] && [ "$dgst" = "$got" ] || { echo "!! checksum mismatch with the release .dgst for $asset"; exit 1; }
  if [ "$VER" = "$XRAY_VERSION" ]; then
    var="SHA256_${abi//-/_}"
    [ "${!var}" = "$got" ] || { echo "!! $asset does not match the hash pinned in this script"; exit 1; }
    echo "   sha256 ok (pinned)"
  else
    echo "   sha256 ok (release .dgst only, NOT pinned): $got"
  fi
  mkdir -p "app/src/main/jniLibs/$abi"
  unzip -p "$tmp/$abi.zip" xray > "app/src/main/jniLibs/$abi/libxray.so"
  chmod 755 "app/src/main/jniLibs/$abi/libxray.so"
done
echo "done"; ls -l app/src/main/jniLibs/*/libxray.so
