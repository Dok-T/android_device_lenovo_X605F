#!/vendor/bin/sh
# SPDX-License-Identifier: Apache-2.0
#
# Lenovo keeps the Bluetooth address and the Wi-Fi country of the tablet in the persist partition, as text. The Bluetooth
# service reads the first property. init.x605f.rc copies the second one to ro.boot.wificountrycode, which this script may
# not set: Android hides the 5 GHz band of the hotspot without a country. libwcnss_qmi reads the Wi-Fi address by itself.
# This script only reads the partition.
country=
[ -r /mnt/vendor/persist/nv/ccode ] && read -r country < /mnt/vendor/persist/nv/ccode
country=${country%"${country#??}"}
case "$country" in
    [A-Z][A-Z]) setprop vendor.x605f.wifi_country "$country" ;;
esac

file=/mnt/vendor/persist/nv/bt
[ -r "$file" ] || exit 0
read -r mac < "$file"
case "$mac" in
    00:00:00:00:00:00) ;;
    [0-9A-Fa-f][0-9A-Fa-f]:[0-9A-Fa-f][0-9A-Fa-f]:[0-9A-Fa-f][0-9A-Fa-f]:[0-9A-Fa-f][0-9A-Fa-f]:[0-9A-Fa-f][0-9A-Fa-f]:[0-9A-Fa-f][0-9A-Fa-f]*)
        setprop ro.vendor.bt.boot.macaddr "$(echo "$mac" | cut -c1-17)" ;;
esac
