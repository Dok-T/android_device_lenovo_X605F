#!/system/bin/sh
# SPDX-License-Identifier: Apache-2.0
# Install the KernelSU Next manager once, as a user app: the kernel looks for it in /data/app only.
# The version has the API of the driver in the 4.19 kernel (KERNEL_SU_UAPI_VERSION 5): change both together.
version=v3.4.2

apk=/system/etc/ksu-next/KernelSU_Next.bin
package=com.rifsxd.ksunext
key=x605f_ksu_next

# No KernelSU in the 3.18 kernels
case $(uname -r) in 4.19.*) ;; *) exit 0 ;; esac
# Encrypted tablet that waits for its password: /data is temporary
[ "$(getprop vold.decrypt)" != trigger_restart_min_framework ] || exit 0

installed=$(settings get global $key) || exit 1
[ "$installed" != $version ] || exit 0
# The user removed it: a ROM update does not bring it back
if [ "$installed" != null ] && ! pm path $package > /dev/null; then exit 0; fi

result=$(pm install -r -S "$(stat -c %s $apk)" < $apk 2>&1)
case $result in
  Success*|*INSTALL_FAILED_VERSION_DOWNGRADE*) settings put global $key $version ;;
esac
log -t ksu-next "manager $version: $result"
