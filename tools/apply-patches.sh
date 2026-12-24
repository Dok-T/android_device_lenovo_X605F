#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Apply patches/<project path>/*.patch to the Android tree given as argument. A patch that does not apply as it is
# (no fuzz) stops everything: the upstream file changed, so check the patch again.
#
# The files get the date written in the patch, and their folders keep theirs. A build that goes on from an older state
# (tools/ci/split) then compiles again what uses them, and only once. Change the date when you change a patch.
set -euo pipefail
top=$(cd "$1" && pwd)
cd "$(dirname "$0")/../patches"
patches=$(find . -name '*.patch' | sort)
test -n "$patches"
while read -r patch; do
	project=$(dirname "${patch#./}")
	date=$(sed -n '1s/^Date: //p' "$patch")
	test -n "$date" || { echo "::error::${patch#./} has no date" >&2; exit 1; }
	test -d "$top/$project" || { echo "::error::$project is not in $top" >&2; exit 1; }
	files=$(sed -n 's/^+++ b\/\([^\t]*\).*/\1/p' "$patch")
	declare -A folders=()
	while read -r f; do
		d=$(dirname "$top/$project/$f")
		folders[$d]=$(stat -c %Y "$d")
	done <<< "$files"
	patch -p1 --fuzz=0 --forward --batch --dry-run -d "$top/$project" < "$patch" > /dev/null ||
		{ echo "::error::${patch#./} does not apply" >&2; exit 1; }
	patch -p1 --fuzz=0 --forward --batch --no-backup-if-mismatch -d "$top/$project" < "$patch"
	while read -r f; do touch -d "$date" "$top/$project/$f"; done <<< "$files"
	for d in "${!folders[@]}"; do touch -d "@${folders[$d]}" "$d"; done
	unset folders
	echo "applied ${patch#./}"
done <<< "$patches"
