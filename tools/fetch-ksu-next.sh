#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# KernelSU Next manager of the official release, for ksu-next/ (version in ksu-next/install.sh).
set -euo pipefail
cd "$(dirname "$0")/.."
version=$(sed -n 's/^version=//p' ksu-next/install.sh)
file=KernelSU_Next_${version}_33355-release.apk
tmp=$(mktemp)
trap 'rm -f -- "$tmp"' EXIT
curl -fsSL --retry 4 --retry-all-errors -o "$tmp" "https://github.com/KernelSU-Next/KernelSU-Next/releases/download/$version/$file"
install -m 644 "$tmp" ksu-next/KernelSU_Next.apk
echo "$file: $(stat -c %s ksu-next/KernelSU_Next.apk) bytes, sha256 $(sha256sum < ksu-next/KernelSU_Next.apk | cut -d' ' -f1)"
