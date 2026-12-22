#!/bin/bash
# GitHub release of a LineageOS build of this tree, as LibreHU publishes its ROM builds: one prerelease per build,
# tag lineage-<version>-<YYYYMMDD-HHMM of ro.build.date.utc>-<commit>, so that publishing the same build again
# reuses its release. With an OTA folder (signed zip of the ota input), the zip goes in the same release and the
# script writes entry.json in that folder, the entry of the version channel (branch ota, tools/ota_feed.py).
#
#   tools/ci/publish_release.sh <version> <images folder> <commit of the build> [<ota folder>]
#
# Called by the publish job of lineage-build.yml and by lineage-publish-existing.yml (artifacts kept 14 days).
# Every GitHub call is tried 3 times, 90 s apart; a release made by an earlier attempt only gets its files again.
set -euo pipefail
VERSION=$1 SHA=$3
DIR=$(realpath "$2")
OTA_DIR=${4:+$(realpath "$4")}
TOOLS=$(dirname "$(realpath "$0")")/..
R=$GITHUB_REPOSITORY

retry() {
	local i
	for i in 1 2 3; do
		"$@" && return 0
		echo "attempt $i of 3 failed: $*" >&2
		[ $i = 3 ] || sleep 90
	done
	return 1
}

(cd "$DIR" && sha256sum -c --quiet SHA256SUMS) || { echo "::error::images artifact damaged (SHA256SUMS)"; exit 1; }
DT=$(sed -n 's/^ro.build.date.utc=//p' "$DIR/build.prop")
VER=$(sed -n 's/^ro.lineage.build.version=//p' "$DIR/build.prop")
[ -n "$DT" ] || { echo "::error::no ro.build.date.utc in build.prop"; exit 1; }
[ "$VER" = "$VERSION" ] || { echo "::error::ro.lineage.build.version=$VER, not $VERSION: not published"; exit 1; }
TAG=lineage-$VERSION-$(date -u -d "@$DT" +%Y%m%d-%H%M)-${SHA::7}

# Files of the release, with one SHA256SUMS for all of them
REL=$(mktemp -d)
[ -s "$DIR/vendor.img.zst" ] || { echo "::error::no vendor.img.zst: the images of this build cannot start with another vendor partition"; exit 1; }
for f in boot.img system.img.zst vendor.img.zst build.prop manifest.xml; do ln "$DIR/$f" "$REL/$f"; done
KERNEL=
if [ -s "$DIR/kernel-4.19.txt" ]; then
	ln "$DIR/kernel-4.19.txt" "$REL/"
	KERNEL=" Kernel 4.19 ($(sed -n 's/^commit=//p' "$DIR/kernel-4.19.txt" | cut -c1-10)), experimental."
	TAG=$TAG-k4.19
fi
KEYS="AOSP test-keys"
if [ -n "$OTA_DIR" ]; then
	(cd "$OTA_DIR" && sha256sum -c --quiet SHA256SUMS) || { echo "::error::OTA artifact damaged (SHA256SUMS)"; exit 1; }
	Z=$(cd "$OTA_DIR" && ls lineage-*.zip)
	ln "$OTA_DIR/$Z" "$REL/$Z"
	KEYS="X605F release keys (signed OTA zip $Z; the images stay unsigned test builds)"
fi
(cd "$REL" && sha256sum -- * > SHA256SUMS)

TITLE="LineageOS $VERSION X605F, $(date -u -d "@$DT" +%Y-%m-%d) (${SHA::7})${KERNEL:+, kernel 4.19}"
NOTES="LineageOS $VERSION for the Lenovo Tab M10 TB-X605F, tree ${SHA::7}. Experimental: not tested on the tablet.$KERNEL Signing: $KEYS. Files: boot.img, system.img.zst and vendor.img.zst (zstd, flash the three together), build.prop, manifest.xml (pinned sources), SHA256SUMS. The images contain Lenovo and Qualcomm proprietary files."

# GitHub refuses the workflow token a new tag on a commit whose .github/workflows differ from the tip of its branch
# (HTTP 403 "Resource not accessible by integration", seen by LibreHU). The tag then goes on the tip, and the notes
# say if the ROM sources are the same (only files that are not in the ROM changed) or name the commit to use.
# Not in the ROM: .github/, tools/ci/, the OTA feed tools and their test, documentation (docs/, *.md).
BRANCH=lineage-$VERSION
TARGET=$SHA
CHANGED=$(gh api "repos/$R/compare/$SHA...$BRANCH" --jq 'if .status == "identical" then "" elif .status == "ahead" then ([.files[].filename] | join("\n")) else "DIVERGED" end' || echo FAILED)
if [ -n "$CHANGED" ] && grep -q '^\.github/workflows/' <<<"$CHANGED" && ! gh release view "$TAG" --repo "$R" >/dev/null 2>&1; then
	[ "$CHANGED" != DIVERGED ] && [ "$CHANGED" != FAILED ] || { echo "::error::cannot compare ${SHA::7} with $BRANCH: $CHANGED"; exit 1; }
	TARGET=$(gh api "repos/$R/commits/$BRANCH" --jq .sha)
	if ! grep -v -q -E '^(\.github/|tools/ci/|tools/ota_feed\.py$|tools/test_ota_feed\.py$|docs/)|\.md$' <<<"$CHANGED"; then
		NOTES="$NOTES Tag on ${TARGET::7}, tip of $BRANCH: same ROM sources as ${SHA::7}."
	else
		NOTES="$NOTES Warning: GitHub only allowed the tag on ${TARGET::7}, a later commit. The sources of this build are commit $SHA, not the source archives below."
	fi
fi

publish() {
	if gh release view "$TAG" --repo "$R" >/dev/null 2>&1; then
		gh release upload "$TAG" "$REL"/* --clobber --repo "$R"
	else
		gh release create "$TAG" "$REL"/* --repo "$R" --target "$TARGET" --prerelease --title "$TITLE" --notes "$NOTES"
	fi
}
retry publish

if [ -n "$OTA_DIR" ]; then
	python3 "$TOOLS/ota_feed.py" entry --build-prop "$DIR/build.prop" --zip "$OTA_DIR/$Z" \
		--url-base "https://github.com/$R/releases/download/$TAG" > "$OTA_DIR/entry.json"
	cat "$OTA_DIR/entry.json"
fi
echo "published: https://github.com/$R/releases/tag/$TAG"
