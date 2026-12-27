# Build, sign and publish

## With GitHub Actions

`.github/workflows/lineage-build.yml`. A push runs short checks only. A build is started by hand:

```bash
gh workflow run lineage-build.yml -R Dok-T/android_device_lenovo_X605F --ref lineage-16.0 -f ota=true -f kernel_4_19=true
```

Replace the branch by `lineage-17.1` for Android 10. A commit message with `[build]` also starts a build, without the signed zip.

option | on | off
------:|:---|:---
`ota` | signed zip for TWRP and for the updater | unsigned `boot.img` and `system.img` only
`kernel_4_19` | 4.19 kernel of the kernel repository | 3.18 kernel built from source, without Wi-Fi

A build takes about 50 minutes on 16.0 and 1 h 50 on 17.1 with the compiler cache, more without it. A new push on the same branch stops a running build, except a documentation commit with `[skip ci]`.

## What the build job does

1. Downloads the kernel with `tools/fetch-kernel-4.19.sh`: release `latest-4.19`, sums checked, options `KSU`, `PRONTO_WLAN`, `USB_CONFIGFS` and `NETFILTER_XT_MATCH_QTAGUID` required, device trees of both models required.
2. Downloads the KernelSU Next manager and ViPER4Android, and checks their certificates.
3. Checks the signing keys before the long work, not after.
4. Makes room: a GitHub machine has 16 GB of memory and little free disk. The job removes unused tools and adds 8 GiB of swap.
5. Syncs the sources, applies the [patches](android-patches.md), and builds with a `ccache` of 6 GB. The compilation stops by itself before the 6 hours of GitHub, so that the cache is saved.
6. Checks the result: size of `boot.img` (64 MiB at most), device trees, files of `vendor`, ViPER. On 16.0, `check_kernel.py` also checks that the kernel is the downloaded one, before and after the signature.
7. Signs the ROM in a separate step, so that the build commands never see the keys: `sign_target_files_apks`, then `ota_from_target_files --block --backup=true`.
8. Publishes: every successful build becomes a public prerelease and, with `ota`, an entry in the update channel of its version (branch `ota`).

**The kernel comes first.** The ROM takes the kernel that is published when the build starts. To put a new kernel in a ROM, wait until `release.txt` of [`latest-4.19`](https://github.com/Dok-T/android_kernel_lenovo_X605F/releases/tag/latest-4.19) has its commit. `tools/fetch-kernel-4.19.sh <commit>` refuses any other one.

## Partitions

partition | size | content
---------:|:-----|:-------
`boot` | 64 MiB | kernel, device trees, ramdisk (16.0: with the root of the system)
`recovery` | 64 MiB | TWRP. Not in the ROM zip
`system` | 3 GiB | system
`vendor` | 1 GiB | Lenovo and Qualcomm libraries, our services
`cache` | 256 MiB |
`persist` | 32 MiB | calibration and addresses of the tablet. Never erase or write it

One slot only, no A/B, no `super` partition. Android 10 wants these sizes in decimal in `BoardConfig.mk`: `verity_utils.py` does not read hexadecimal and stops at the end of the build.

## Install

Bootloader unlocked, TWRP, and a backup of `boot`, `system`, `vendor` and `data` on a PC. From Android 9 to Android 10, or back, format `data`. The zip writes `boot`, `system` and `vendor`.

## Check a zip

```bash
sha256sum -c SHA256SUMS
```

`release.txt` or `kernel-4.19.txt` in the release names the commit of the kernel. On the tablet:

```bash
adb shell 'cat /proc/version; getprop ro.lineage.version; getprop ro.build.date'
```

## Test without the tablet

what | how
----:|:---
applications | Robolectric 4.11.1, SDK 28 and 29. It does not check permissions: compare the calls with the manifest
daemons | `clang -Wall -Wextra -Werror` with the bionic headers of both versions, then in QEMU with the 4.19 kernel
patches | `patch --fuzz=0 --dry-run` on the exact files of the branch, then compile the changed file
SELinux | [selinux.md](selinux.md#checks-before-a-build)
TWRP zips | with the real tools of TWRP: its `dd`, `unzip` and shell differ from those of Ubuntu
