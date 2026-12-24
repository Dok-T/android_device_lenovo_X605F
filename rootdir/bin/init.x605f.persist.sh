#!/vendor/bin/sh
# SPDX-License-Identifier: Apache-2.0
#
# Lenovo keeps the Bluetooth address of the tablet in the persist partition, as text. The Bluetooth service reads the
# property. libwcnss_qmi reads the Wi-Fi address by itself. This script only reads the partition.
file=/mnt/vendor/persist/nv/bt
[ -r "$file" ] || exit 0
read -r mac < "$file"
case "$mac" in
    00:00:00:00:00:00) ;;
    [0-9A-Fa-f][0-9A-Fa-f]:[0-9A-Fa-f][0-9A-Fa-f]:[0-9A-Fa-f][0-9A-Fa-f]:[0-9A-Fa-f][0-9A-Fa-f]:[0-9A-Fa-f][0-9A-Fa-f]:[0-9A-Fa-f][0-9A-Fa-f]*)
        setprop ro.vendor.bt.boot.macaddr "$(echo "$mac" | cut -c1-17)" ;;
esac
