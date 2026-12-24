#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Checks of this tree that need no Android source: seconds, before the hour of the analysis.
set -euo pipefail
cd "$(dirname "$0")/../.."
fail=0
error() { echo "::error::$*"; fail=1; }

# XML files
while read -r f; do
	python3 -I -c 'import sys, xml.dom.minidom; xml.dom.minidom.parse(sys.argv[1])' "$f" || error "$f is not valid XML"
done < <(git ls-files '*.xml')

# Scripts
while read -r f; do bash -n "$f" || error "$f"; done < <(git ls-files '*.sh')

# A property that is twice in a file stops the build
for f in system.prop vendor.prop; do
	d=$(grep -vE '^(#|$)' $f | sed 's/?*=.*//' | sort | uniq -d)
	[ -z "$d" ] || error "$f, twice: $d"
done

# Files of device.mk
while read -r f; do [ -e "$f" ] || error "device.mk: $f is missing"; done \
	< <(grep -oE '\$\(LOCAL_PATH\)/[A-Za-z0-9_./-]+' device.mk BoardConfig.mk | cut -d/ -f2- | sort -u)

# Files of the init modules
while read -r f; do [ -f "rootdir/$f" ] || error "rootdir/Android.bp: $f is missing"; done \
	< <(sed -n 's/^ *src: "\(.*\)",$/\1/p' rootdir/Android.bp)
for f in rootdir/bin/*.sh; do grep -q "\"${f#rootdir/}\"" rootdir/Android.bp || error "$f has no module"; done

# Patches of the Android sources: without its date, a patched file is not compiled again from an older state
while read -r f; do
	sed -n 1p "$f" | grep -qE '^Date: .+[0-9]{4}' && date -d "$(sed -n '1s/^Date: //p' "$f")" > /dev/null || error "$f: no date on the first line"
	grep -q '^--- a/' "$f" || error "$f changes nothing"
done < <(find patches -name '*.patch')

# A service that is twice in the manifest stops the build
d=$(sed -n 's/^ *<name>\(.*\)<\/name>$/\1/p' manifest.xml | sort | uniq -d)
[ -z "$d" ] || error "manifest.xml, twice: $d"

# Without the counted phone, com.android.phone crashes in a loop on the Wi-Fi model
grep -q '"config_sms_capable">true<' overlay/frameworks/base/core/res/res/values/config.xml || error "config_sms_capable"

# The first stage of init must find /system and /vendor
for m in /system /vendor; do
	grep -qE "^/dev/block/platform/soc/7824900.sdhci/by-name/${m#/} +$m +.*first_stage_mount" rootdir/etc/fstab.qcom || error "fstab.qcom: $m"
done
[ $fail = 0 ] && echo "All checks passed"
exit $fail
