#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# KernelSU Next manager of the official release, for ksu-next/ (version in ksu-next/install.sh).
set -euo pipefail
cd "$(dirname "$0")/.."
version=$(sed -n 's/^version=//p' ksu-next/install.sh)
file=KernelSU_Next_${version}_33355-release.apk
sha256=774a5511f7034a4930e881114e202319cbdc34c5aaaa5c7c6b6d2902364e4c58
tmp=$(mktemp)
trap 'rm -f -- "$tmp"' EXIT
curl -fsSL --retry 4 --retry-all-errors -o "$tmp" "https://github.com/KernelSU-Next/KernelSU-Next/releases/download/$version/$file"
echo "$sha256  $tmp" | sha256sum -c --quiet || { echo "$file: wrong sha256" >&2; exit 1; }
install -m 644 "$tmp" ksu-next/KernelSU_Next.apk
echo "$file: $sha256"
