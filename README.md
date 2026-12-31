# TB-X605F · LineageOS 22.2 (Android 15) bring-up

**Work in progress. Nothing of this branch has run on the tablet.** For a ROM, take the [releases](https://github.com/Dok-T/android_device_lenovo_X605F/releases) of LineageOS 16.0.

Wi-Fi tablet Lenovo Tab M10 TB-X605F (SDA450, sources for msm8953), with the 4.19 kernel of the [kernel repository](https://github.com/Dok-T/android_kernel_lenovo_X605F/tree/4.19).

### Where the port is

step | state
----:|:-----
Product configuration (`lunch lineage_X605F-bp1a-userdebug`) | passes on a PC
Analysis of the whole source tree | passes in the CI, [run 51514082654](https://github.com/Dok-T/android_device_lenovo_X605F/actions/runs/51514082654), every package of `device.mk` exists
SELinux policy with its `neverallow` rules, light service, touch service, libinit | compiled in the same run, never executed
`system`, `vendor` and `boot`, without the Lenovo files | compiled in the CI, [run 51686452157](https://github.com/Dok-T/android_device_lenovo_X605F/actions/runs/51686452157), interfaces declared compatible
ROM with the Lenovo files, signed | written (`rom` input of the workflow, `tools/ci/rom.sh`). Compiled once in full, then refused by a wrong check. An error now waits for a fix (`tools/ci/repair.sh`)
Additions of the LineageOS 17.1 ROM (next section) | checked on a PC, not compiled by the CI yet
Start on the tablet | to do

### What this tree adds

addition | where | on Android 15
:--------|:------|:-------------
Tablet settings: profiles, screen, sound, memory | `parts/` | the charge limit is gone, LineageOS has its own
Tablet as a keyboard, a USB drive or a webcam for a PC | `usbtools/` | the daemon is in `vendor`: Android keeps the USB gadget from the system image
CD and DVD drives, audio CD player | `cdplayer/`, `patches/system/vold` | LineageOS 22.2 reads a disc that already turns when the drive is plugged in. The patch adds the change of disc and the eject button
Face unlock | `faceunlock/`, `patches/frameworks/base/0004` | the application is the face sensor of Android: lock screen, Settings, setup wizard and applications use it as they are. Weak biometric (class 2): applications that ask for a strong one, such as many banks, refuse it
ViPER4Android | `viper/` | replaces AudioFX
KernelSU Next manager | `ksu-next/` |
Applications compiled one minute after each start | `dexopt/` | Android 15 only does it on a tablet that is idle and charging, so applications stayed without compiled code after a ROM update
Types of `.apkm`, `.apks` and `.xapk` files | `patches/frameworks/base/0011` | without a type, the Files application called them "BIN file"
No Android Developer Verifier | `verifier-placeholder/` | an empty application has its name, so the Play Store cannot install the real one. Android 15 has no verification of its own: only the Play Store looks for this service
Restart to EDL | `patches/frameworks/base/0001`, `overlay-lineage/` |
Charging current and voltage on the lock screen | `patches/frameworks/base/0002` |
Landscape boot animation | `patches/vendor/lineage` | changes the script of LineageOS
Firmware of USB Wi-Fi adapters | `prebuilt/usb-wifi-firmware/` |
Wi-Fi country of the tablet, for the 5 GHz hotspot | `rootdir/bin/init.x605f.persist.sh` |

LineageOS 22.2 already has these, so nothing is added: charge limit (`vendor.lineage.health`), hotspot band, touch gestures, extended restart menu, aptX and aptX HD, RGB LED settings. Its FM radio application turns with the tablet and has its own speaker button. This tree only opens the channel of the chip for it (`rootdir/etc/init.x605f.rc`).

Left out:

- **KSM**, the sharing of identical memory pages. The C library of Android 15 does not mark memory for it any more, so it would find nothing to share.
- **`x605l/`**, the 4G model TB-X605L. Its radio service speaks version 1.2 of the radio interface and Android 15 needs [1.4 or later](https://github.com/LineageOS/android_frameworks_opt_telephony/blob/lineage-22.2/src/java/com/android/internal/telephony/RIL.java). The files are here but not built.

### Updates

The Updater of LineageOS reads [`22.2/X605F.json`](https://github.com/Dok-T/android_device_lenovo_X605F/blob/ota/22.2/X605F.json) of the `ota` branch. The publish job adds each ROM to it, always, the ROMs for the first starts (`bringup`) too.

### Changes of the Android sources

The camera, GPS, Bluetooth, DRM and GPU files come from the stock ROM, Android 9. `tools/apply-patches.sh` applies `patches/` so that they load on Android 15:

project | change | without it
:-------|:-------|:----------
`vendor/qcom/opensource/commonsys-intf/display` | the graphics buffers keep the layout of Android 9 | the GPU driver maps a wrong address
`frameworks/native` | `Parcel` keeps the size of Android 9 | memory of the camera service overwritten
`system/libhidl` | the constructor tables of Android 9 are back | 16 services do not start, with Bluetooth, GPS and display colours
`system/core` | the vendor `libcutils` loads `libprocessgroup` | the GPS service does not start
`frameworks/base` (`0006`) | the zygote keeps the register `x18` while it loads the GPU driver | Bluetooth stops at each start
`frameworks/base` (`0008`) | the wallpaper is drawn again when the screen turns | the GPU composes the home screen in each frame of an animation
`hardware/qcom-caf/msm8953/audio` | version 1.1 of the interface with the sound trigger library | the audio processor cannot detect a word
`hardware/google/pixel` | an empty list of cooling devices is not an error | the log fills with errors of the thermal service

The other patches belong to the additions above.

The first line of each patch is its date. Change it when you change the patch, otherwise a build that goes on from an older state does not compile the file again.

### Known obstacles

- **Lenovo files of Android 9.** On paper, those that the tablet starts find every library and function that they ask for. A few test programs do not. How they behave on Android 15 is unknown.
- **Temperature.** The thermal service only reads: Android sees the temperatures, and the kernel and `thermal-engine` of Lenovo protect the tablet. It declares no cooling device (`patches/hardware/google/pixel`).
- **Wi-Fi.** The driver is built in the kernel and only starts when the Wi-Fi service loads `pronto_wlan.ko` (`WIFI_DRIVER_MODULE_PATH`), as on LineageOS 16.0 and 17.1. Not tried on Android 15. Management frame protection is off by default (`pmf=0`), as on the other phones with this driver, where the driver stops on mixed WPA2/WPA3 networks. Android still asks for it on a WPA3 network.
- **Partitions.** The table of the tablet stays as it is: 3 GB for `system`, with `product` and `system_ext` inside, and 1 GB for `vendor`.
- **Data.** `/data` must be formatted. It is not encrypted: there is no `metadata` partition.

### Build

- Device tree in `device/lenovo/X605F`, then `bash tools/fetch-kernel-4.19.sh` there: it downloads the kernel image and checks it.
- `bash device/lenovo/X605F/tools/apply-patches.sh .` from the top of the Android sources, once.
- [Kernel source](https://github.com/Dok-T/android_kernel_lenovo_X605F/tree/4.19) in `kernel/lenovo/X605F`, for the headers only.
- Lenovo files in `vendor/lenovo/X605F`. The tree is analysed without them, but the result cannot start.
- `source build/envsetup.sh && lunch lineage_X605F-bp1a-userdebug`

`bash tools/ci/check_tree.sh` checks this tree without the Android sources.

Actions → LineageOS 22.2 trial → Run workflow, on this branch: analysis, then the parts written for the tablet. It uses the free GitHub computers, which stop after 6 hours: `tools/ci/split/` keeps the state of a build for the next job. No release and no signing key.

With `rom` ticked and `from` set to the state of a trial (`<run id>/<part>`), the same workflow adds the Lenovo files, signs the ROM, publishes a prerelease and adds it to the update channel. The state of that job is never saved: it would be public. `bringup` is ticked by default, for the first starts: SELinux only reports. Untick it for a ROM of every day.

### Sources

- The choice of the services, the init scripts and the audio policy follow [mithorium-common](https://github.com/LineageOS/android_device_xiaomi_mithorium-common/tree/lineage-22.2) and [Mi8937](https://github.com/LineageOS/android_device_xiaomi_Mi8937/tree/lineage-22.2) of LineageOS, which run the same Qualcomm sources with a 4.19 kernel.
- The first tree of this tablet is [Yahoo-Mike's LineageOS 16.0 work](https://github.com/Yahoo-Mike/android_device_lenovo_X605F/tree/9e23ad352689905fffd448006658bbdf7d745527), with its original copyright and licensing.

### About Device

![Lenovo Smart Tab M10](https://static.lenovo.com/ww/campaigns/2019/smarttab/lenovo-smart-tab-gallery-5.jpg "Lenovo Smart Tab M10 (TB-X605F)")

## tablet
Recovery Device Tree for Lenovo Tab/Smart Tab M10 wifi (TB-X605F)
=================================================================
Component   | Specs
-------:|:-------------------------
Chipset| Qualcomm Snapdragon 450 (SDM450)
CPU | ARM Cortex-A53, Octa-Core, 1.8 GHz
GPU     | Qualcomm Adreno 506, 650 MHz
Memory  | 3 GB (soldered)
Shipped Android Version | 8.0 (Oreo), upgrade to 9.0 (Pie)
Storage | 32 GB (eMPC)
MicroSD | Up to 256 GB
Battery | 4850 mAh, Li-Po (non-removable)
Display | 1920x1200 pixels, 10.1", 224 px/in
Front Camera | 2.0 MP, fixed focus
Rear Camera  | 5.0 MP, auto focus
Wifi | dual band, 802.11a/ac/b/g/n 802.11n 5GHz
Bluetooth | v4.2
USB | USB-C charging/storage/OTG
Release Date | August 2018

## dock (with Alexa)
Component   | Specs
-------:|:-------------------------
audio | 2 x 3W full-range speakers
microphone | 3 fair-field mics (DSP DBMD5VT181P4BNl)
bluetooth | Actions Semiconductor ATS2825
power | 12V 2A
