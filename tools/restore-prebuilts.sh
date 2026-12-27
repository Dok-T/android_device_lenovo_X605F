#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
cd "$(dirname "$0")/.."
rev=9e23ad352689905fffd448006658bbdf7d745527
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
git -C "$tmp" init -q
git -C "$tmp" fetch --no-tags --depth=1 https://github.com/Yahoo-Mike/android_device_lenovo_X605F.git "$rev"
test "$(git -C "$tmp" rev-parse FETCH_HEAD)" = "$rev"
while read -r sha file; do
  mkdir -p "$(dirname "$file")"
  if [[ ! -e "$file" ]]; then
    git -C "$tmp" show "$rev:$file" > "$tmp/blob"
    test "$(git hash-object "$tmp/blob")" = "$sha"
    install -m 755 "$tmp/blob" "$file"
  fi
  test "$(git hash-object "$file")" = "$sha" || { echo "Unexpected blob: $file"; exit 1; }
done <<'FILES'
453161e976d8a26da845bd99eb6558527490f0ba configs/wifi/WCNSS_qcom_wlan_nv.bin
328f0c7108e8548ecd3915ae36ae0882a6614bb0 configs/wifi/WCNSS_wlan_dictionary.dat
FILES
