#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Official releases of the ViPERFX_RE driver (GPL-2.0) and of the ViPER4Android application (GPL-3.0), for viper/.
set -euo pipefail
cd "$(dirname "$0")/../viper"
version=2.1.2
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT

fetch() {
  curl -fsSL --retry 4 --retry-all-errors -o "$tmp/$1" "https://github.com/likelikeslike/$2/$1"
  echo "$3  $tmp/$1" | sha256sum -c --quiet || { echo "$1: wrong sha256" >&2; exit 1; }
}
driver=ViPER4Android-RE-v$version.zip
app=ViPER4Android-$version.apk
fetch "$driver" "ViPERFX_RE/releases/download/v$version" 16155702c772c4ba68b2dd0bd8c0b3cc5c0d2811b8e9bf4fca99ebd1343342f3
fetch "$app" "ViPER4Android/releases/download/$version" e53c3b9d6594e74961e66997a1b8b54736dfc0748f283a2ad47a384e8d3d9bae
unzip -q "$tmp/$driver" 'common/files/libv4a_re_arm*.so' -d "$tmp"
install -Dm 644 "$tmp/common/files/libv4a_re_armeabi-v7a.so" lib/libv4a_re.so
install -Dm 644 "$tmp/common/files/libv4a_re_arm64-v8a.so" lib64/libv4a_re.so
install -m 644 "$tmp/$app" ViPER4Android.apk
echo "ViPER4Android $version: driver and application"
