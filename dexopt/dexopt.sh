#!/system/bin/sh
# SPDX-License-Identifier: Apache-2.0
# Compile the applications one minute after each start. Android 15 waits for a tablet that is idle and charging, so after
# a ROM update they stayed without compiled code for a whole day. This runs the same job of Android, which skips what is
# up to date. Android 9 and 10 have a job at that moment too (JOB_POST_BOOT_UPDATE), but it only verifies.

# Encrypted tablet that waits for its password: /data is temporary
[ "$(getprop vold.decrypt)" != trigger_restart_min_framework ] || exit 0

sleep 60

# Low battery warning level of Android, the limit of Android 9 and 10 too
level=$(cmd battery get level)
if [ "${level:-0}" -lt 15 ]; then
  log -t x605f-dexopt "battery at ${level:-unknown} %: not now"
  exit 0
fi

begin=$(date +%s)
result=$(pm bg-dexopt-job 2>&1)
log -t x605f-dexopt "${result##*
} ($(($(date +%s) - begin)) s)"
