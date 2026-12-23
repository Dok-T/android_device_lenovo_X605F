#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Apply patches/<project path>/*.patch to the Android tree given as argument. A patch that does not apply as it is
# (no fuzz) stops everything: the upstream file changed, so check the patch again.
set -euo pipefail
top=$(cd "$1" && pwd)
cd "$(dirname "$0")/../patches"
patches=$(find . -name '*.patch' | sort)
test -n "$patches"
while read -r patch; do
  project=$(dirname "${patch#./}")
  test -d "$top/$project" || { echo "$project is not in $top" >&2; exit 1; }
  patch -p1 --fuzz=0 --forward --batch --dry-run -d "$top/$project" < "$patch" >/dev/null ||
    { echo "::error::${patch#./} does not apply"; exit 1; }
  patch -p1 --fuzz=0 --forward --batch --no-backup-if-mismatch -d "$top/$project" < "$patch"
  echo "applied ${patch#./}"
done <<< "$patches"
