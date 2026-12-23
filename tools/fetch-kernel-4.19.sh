#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Kernel 4.19 built by the CI of the kernel repository (prerelease latest-4.19), for X605F_KERNEL_4_19 := true.
#   tools/fetch-kernel-4.19.sh [<commit>]   refuse another commit than this one
set -euo pipefail
cd "$(dirname "$0")/.."
url=https://github.com/Dok-T/android_kernel_lenovo_X605F/releases/download/latest-4.19
out=prebuilt/kernel-4.19
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
for f in Image.gz-dtb kernel.config release.txt SHA256SUMS; do
  curl -fsSL --retry 4 --retry-all-errors -o "$tmp/$f" "$url/$f"
done
# The files are replaced one by one when a kernel is published: the sums tell a mix of two builds.
(cd "$tmp" && grep -E ' \*?(Image\.gz-dtb|kernel\.config)$' SHA256SUMS > sums && test "$(wc -l < sums)" -eq 2 && sha256sum -c --quiet sums) \
  || { echo "latest-4.19: the files do not match SHA256SUMS" >&2; exit 1; }
grep -qx 'branch=4.19' "$tmp/release.txt" || { echo "latest-4.19: not the 4.19 branch" >&2; exit 1; }
if [ -n "${1:-}" ]; then grep -qx "commit=$1" "$tmp/release.txt" || { echo "latest-4.19 is not $1" >&2; exit 1; }; fi
for o in KSU PRONTO_WLAN USB_CONFIGFS NETFILTER_XT_MATCH_QTAGUID; do grep -qx "CONFIG_$o=y" "$tmp/kernel.config"; done
# Both models, the TB-X605F (Wi-Fi) and the TB-X605L (4G): said here, not after the hours of build
python3 tools/ci/check_boot_dtb.py "$tmp/Image.gz-dtb"
mkdir -p "$out"
install -m 644 "$tmp/Image.gz-dtb" "$tmp/release.txt" "$out/"
cat "$out/release.txt"
