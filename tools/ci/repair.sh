#!/usr/bin/env bash
# The end of an Android 15 ROM job, with repairs. Nothing of a build with the Lenovo files may leave the job, so an error
# would lose hours of build. The job keeps the build instead, waits for a new commit of the branch, takes its changes and
# goes on from the step that failed (.github/actions/rom-try).
#
#   repair.sh wait    wait for a new commit, copy its changes in the tree of the build
#   repair.sh build   build again when the last build failed or a file of the tree changed
#
# Taken: the files of this repository, and the makefiles of the vendor repository at the commit that the workflow names.
# Not taken: a change in patches/, which are already applied.
set -euo pipefail
here=$(dirname "$(realpath "$0")")
ROOT=${SPLIT_ROOT:-/mnt/split}
TREE=$ROOT/src/$SPLIT_DEVICE
VENDOR=$ROOT/src/vendor/lenovo/X605F
TODO=$ROOT/build-again
COMPLETE=$ROOT/built-again
URL=${REPAIR_URL:-https://github.com}
TOP=$(git -C "$here" rev-parse --show-toplevel)

# The commit of the vendor tree in the workflow
pin() { sed -n 's/^ *vendor: \([0-9a-f]\{40\}\)$/\1/p' "$TOP/.github/workflows/lineage-22.2-trial.yml"; }

take_vendor() {
	local new=$1 f
	new=$(mktemp -d)
	git -C "$new" init -q
	git -C "$new" fetch -q --no-tags --depth=1 "$URL/Dok-T/android_vendor_lenovo_X605F.git" "$1"
	git -C "$new" checkout -q --detach FETCH_HEAD
	for f in "$new"/*.mk; do
		cmp -s "$f" "$VENDOR/${f##*/}" || { cp "$f" "$VENDOR/"; echo "vendor: ${f##*/}"; touch "$TODO"; }
	done
	rm -rf "$new"
}

take() {
	local old=$1 new=$2 vendor f
	vendor=$(pin)
	git -C "$TOP" fetch -q --no-tags --depth=1 "$URL/$GITHUB_REPOSITORY.git" "$new"
	git -C "$TOP" checkout -q -f --detach "$new"
	while read -r f; do
		case $f in patches/*) echo "::error::$f changed: the patches are already applied, not taken"; continue ;; esac
		if [ -e "$TOP/$f" ]; then
			mkdir -p "$TREE/$(dirname "$f")"
			cp -P "$TOP/$f" "$TREE/$f"
			touch -h "$TREE/$f"
		else
			rm -f "${TREE:?}/$f"
		fi
		echo "changed: $f"
		# These are not in the ROM
		case $f in .github/* | tools/* | docs/* | *.md) ;; *) touch "$TODO" ;; esac
	done < <(git -C "$TOP" diff --no-renames --name-only "$old" "$new")
	[ "${SPLIT_BRINGUP:-}" != true ] || sed -i 's/^X605F_BRINGUP := false$/X605F_BRINGUP := true/' "$TREE"/lineage_*.mk
	[ "$(pin)" = "$vendor" ] || take_vendor "$(pin)"
}

wait_commit() {
	local old new
	old=$(git -C "$TOP" rev-parse HEAD)
	echo "::warning::the ROM is kept. Push a fix on $GITHUB_REF_NAME, this job takes it and goes on"
	while [ "$(date +%s)" -lt $((SPLIT_START + ${REPAIR_MINUTES:-335} * 60)) ]; do
		new=$(git ls-remote "$URL/$GITHUB_REPOSITORY.git" "refs/heads/$GITHUB_REF_NAME" | cut -f1) || true
		if [ -n "$new" ] && [ "$new" != "$old" ]; then
			take "$old" "$new"
			return
		fi
		sleep "${REPAIR_SLEEP:-60}"
	done
	echo "::error::no fix in time, the ROM is lost"
	return 1
}

build() {
	local out goals
	if [ ! -e "$TODO" ]; then
		if [ "$BUILT" = 'done' ] || [ -e "$COMPLETE" ]; then echo "the build is complete"; return; fi
		# The first error: the same build would only fail again
		touch "$TODO"
		echo "::error::the build failed, a fix is needed"
		return 1
	fi
	# The checked zip of the last build is not the ROM any more
	rm -f "$COMPLETE" "$ROOT/unsigned-target_files.zip"
	# The analysis alone first: it needs all the memory. Then two compilers at a time, the first build already had its try
	# with every processor.
	for goals in nothing "$SPLIT_GOALS"; do
		out=$(mktemp)
		GITHUB_OUTPUT=$out SPLIT_GOALS=$goals SPLIT_JOBS="2 2 1" bash "$here/split/part.sh" build
		grep -qx 'result=done' "$out" || { echo "::error::the build failed"; return 1; }
	done
	touch "$COMPLETE"
	rm -f "$TODO"
}

case ${1:-} in
	wait) wait_commit; exit ;;
	build) build; exit ;;
	*) sed -n '2,11p' "$0" >&2; exit 2 ;;
esac
