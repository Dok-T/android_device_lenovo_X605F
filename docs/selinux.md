# SELinux rules

The ROM is always enforcing. `BoardConfig.mk` compiles two folders:

folder | policy | use
------:|:-------|:---
[`sepolicy/x605f/`](../sepolicy/x605f) | vendor (`BOARD_SEPOLICY_DIRS`) | hardware, Qualcomm and Lenovo services
[`sepolicy/private/`](../sepolicy/private) | system, private (`BOARD_PLAT_PRIVATE_SEPOLICY_DIR`) | our applications and daemons in `/system`, labels of `/system` and of `/dev`

The `.te` files directly in `sepolicy/` come from the original tree and are not compiled.

## Two kernels, two sets of paths

A device is under `/devices/soc/` with the 3.18 kernel and under `/devices/platform/soc/` with the 4.19 kernel. Each `sysfs` label therefore has two lines. The names of the coprocessors (`subsys0` to `subsys4`) depend on the order of the probes: all the pairs are listed, except the ones that the Qualcomm policy already has, because a duplicate stops the build.

## Our daemons

domain | may | who may connect
------:|:----|:---------------
`x605f_usbd` | write in `configfs`, use `/dev/hidg*`, `/dev/video*` and the FunctionFS files of the touchpad, read the state of the USB controller, read the file that the application opened | `platform_app`
`x605f_cdd` | read `/dev/block/sr*` (`cdrom_device`), `net_admin` for a large socket buffer | `platform_app`

Their sockets have the mode 0666, but SELinux only lets `platform_app` in: both applications are signed with the platform key.

## Android 10 lists the ioctls of the disks

Android 10 has an `allowxperm` rule for all the domains on `dev_type:blk_file`. From then on, each ioctl of a disk needs its own rule, otherwise it is refused even with `ioctl` allowed. Android 9 has no such list. On 17.1 only:

number | name | user
------:|:-----|:----
`0x5305`, `0x5306` | `CDROMREADTOCHDR`, `CDROMREADTOCENTRY` | `x605f_cdd`
`0x5309` | `CDROMEJECT` | `x605f_cdd`, `vold`
`0x530e` | `CDROMREADAUDIO` | `x605f_cdd`
`0x5322` | `CDROM_SELECT_SPEED` | `x605f_cdd`
`0x5326`, `0x5327` | `CDROM_DRIVE_STATUS`, `CDROM_DISC_STATUS` | `x605f_cdd` (the first), `vold` (both)

`iso9660` and `udf` have no label in AOSP. They get `vfat`, so that the applications read a disc as they read a USB drive.

## Checks before a build

- Compile the policy with the real settings of the ROM: `ro.treble.enabled` is `false`, so the `neverallow` rules for full Treble devices do not apply.
- Compile the vendor part alone too. A rule in `sepolicy/x605f/` cannot name a private type of the system. With all the files together, the mistake does not show, and the build stops after an hour.
- On 17.1, each entry of the root needs a label, `/firmware` included. Otherwise: `e2fsdroid … searching for label "/firmware"`.

## Look for a refusal

```bash
adb shell su -c 'dmesg | grep "avc: *denied"'
```
