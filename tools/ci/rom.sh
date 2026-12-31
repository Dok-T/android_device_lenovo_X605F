#!/usr/bin/env bash
# After the build of an Android 15 ROM (tools/ci/split/part.sh, goals target-files-package otatools):
#
#   rom.sh check   the boot image and the vendor partition of the target-files zip, and the files of the release
#   rom.sh sign    sign the zip with the keys of $SIGNING_KEYS, and make the zip for TWRP
#
# LineageOS signing guide: sign_target_files_apks -o -d, then ota_from_target_files -k releasekey --block --backup=true.
# The APEX packages keep the payload keys of AOSP, as every unofficial build: they only come with the ROM.
set -euo pipefail
here=$(dirname "$(realpath "$0")")
ROOT=${SPLIT_ROOT:-/mnt/split}
OUT=$ROOT/out
UNSIGNED=$ROOT/unsigned-target_files.zip
FLASH=$RUNNER_TEMP/flash

check() {
	local tree=$ROOT/src/device/lenovo/X605F images f fail=0
	local kernel=$tree/prebuilt/kernel-4.19
	# A second try, after an error in the signature
	if [ -s "$UNSIGNED" ]; then echo "already checked"; return; fi
	set -- "$OUT"/target/product/X605F/obj/PACKAGING/target_files_intermediates/*-target_files*.zip
	test "$#" -eq 1 && test -s "$1"
	images=$(mktemp -d -p "$ROOT")
	unzip -q -j "$1" IMAGES/boot.img SYSTEM/build.prop -d "$images"
	test "$(stat -c %s "$images/boot.img")" -le 67108864
	python3 "$here/check_boot_dtb.py" "$images/boot.img"
	# The kernel in boot.img is the prebuilt one
	python3 -c 'import struct, sys; b = open(sys.argv[1], "rb").read(); n, p = struct.unpack_from("<I", b, 8)[0], struct.unpack_from("<I", b, 36)[0]; sys.exit(b[p:p + n] != open(sys.argv[2], "rb").read())' "$images/boot.img" "$kernel/Image.gz-dtb"
	python3 "$here/check_vendor.py" "$1"
	# The files of ViPER4Android are only in the tree of the build: part.sh downloads them there, not in this checkout
	python3 "$tree/tools/ci/check_viper.py" "$1"
	# The additions of this tree
	unzip -Z1 "$1" > "$images/files.txt"
	for f in SYSTEM/app/{X605FSettings/X605FSettings,X605FUsbTools/X605FUsbTools,X605FCdPlayer/X605FCdPlayer,X605FFaceUnlock/X605FFaceUnlock}.apk \
		SYSTEM/bin/x605f_cdd SYSTEM/etc/init/{x605f_cdd,x605f-dexopt,x605f-ksu-next}.rc SYSTEM/etc/dexopt/dexopt.sh SYSTEM/etc/ksu-next/{install.sh,KernelSU_Next.bin} \
		VENDOR/bin/x605f_usbd VENDOR/bin/hw/vendor.lineage.health-service.default \
		VENDOR/etc/init/{x605f_usbd,init.x605f.settings}.rc; do
		grep -qx "$f" "$images/files.txt" || { echo "::error::$f is not in the ROM"; fail=1; }
	done
	# TWRP takes a zip with an updater, and not a payload for A/B slots
	grep -qx OTA/bin/updater "$images/files.txt" || { echo "::error::OTA/bin/updater is not in the package"; fail=1; }
	! unzip -p "$1" META/misc_info.txt | grep -x 'ab_update=true' || { echo "::error::the package is made for A/B slots"; fail=1; }
	test "$fail" = 0
	unzip -p "$1" SYSTEM/build.prop | grep -qx 'lineage.updater.uri=.*/ota/22\.2/{device}\.json'
	rm -rf "$FLASH"
	mkdir -p "$FLASH"
	cp "$images/build.prop" "$FLASH/"
	cp "$ROOT/lock.json" "$FLASH/sources.json"
	cp "$kernel/release.txt" "$FLASH/kernel-4.19.txt"
	(cd "$FLASH" && sha256sum -- * > SHA256SUMS)
	# Signing needs room. From here only this zip, the host tools and the sources are needed.
	mv "$1" "$UNSIGNED"
	rm -rf "$images" "$OUT/target"
	df -h "$ROOT" /
}

sign() {
	local archive=$SIGNING_KEYS keys host=$OUT/host/linux-x86 signed=$ROOT/signed-target_files.zip version name
	# Not exported any more: envsetup and lunch do not see the keys
	unset SIGNING_KEYS
	cd "$ROOT/src"
	export OUT_DIR=$OUT LC_ALL=C TMPDIR=$ROOT/tmp
	mkdir -p "$TMPDIR"
	# The Java of the tree, which signapk needs, is only in the PATH after lunch
	set +eu
	source build/envsetup.sh > /dev/null
	lunch "${SPLIT_LUNCH:-lineage_X605F-bp1a-userdebug}" > /dev/null || exit 1
	set -eu
	command -v java
	# In memory, never on the disk
	keys=$(mktemp -d -p /dev/shm)
	# shellcheck disable=SC2064
	trap "rm -rf '$keys'" EXIT
	printf '%s' "$archive" | base64 -di | tar -xz -C "$keys"
	unset archive
	# The unsigned zip stays until the end: after an error, repair.sh starts again from it
	rm -f "$signed"
	"$host/bin/sign_target_files_apks" -p "$host" -o -d "$keys/x605f" "$UNSIGNED" "$signed"
	version=$(unzip -p "$signed" SYSTEM/build.prop | sed -n 's/^ro.lineage.version=//p')
	test -n "$version"
	mkdir -p "$RUNNER_TEMP/ota"
	name=lineage-$version.zip
	# Apart from the zip: an old HAL that Android 15 does not list any more must be read, and must not lose the ROM
	"$host/bin/check_target_files_vintf" -p "$host" "$signed" ||
		echo "::warning::the HAL list of the vendor partition does not match Android 15, see above"
	"$host/bin/ota_from_target_files" -p "$host" -k "$keys/x605f/releasekey" --block --backup=true \
		--skip_compatibility_check "$signed" "$ROOT/$name"
	python3 "$here/signing.py" rom "$keys/x605f" "$signed" "$ROOT/$name"
	rm -f "$UNSIGNED" "$signed"
	mv "$ROOT/$name" "$RUNNER_TEMP/ota/"
	# The signature changes the tags of the build properties
	unzip -p "$RUNNER_TEMP/ota/$name" META-INF/com/android/metadata
	(cd "$RUNNER_TEMP/ota" && sha256sum "$name" > SHA256SUMS)
	df -h "$ROOT" /
}

case ${1:-} in
	check | sign) "$1" ;;
	*) sed -n '2,8p' "$0" >&2; exit 2 ;;
esac
