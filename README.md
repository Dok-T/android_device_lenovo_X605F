# TB-X605F · LineageOS 22.2 (Android 15) bring-up

**Work in progress. This branch has never made an image, and nothing of it has run on the tablet.** For a ROM, take the [releases](https://github.com/Dok-T/android_device_lenovo_X605F/releases) of LineageOS 16.0.

Wi-Fi tablet Lenovo Tab M10 TB-X605F (SDA450, sources for msm8953), with the 4.19 kernel of the [kernel repository](https://github.com/Dok-T/android_kernel_lenovo_X605F/tree/4.19).

### Where the port is

step | state
----:|:-----
Product configuration (`lunch lineage_X605F-bp1a-userdebug`) | passes on a PC
Analysis of the whole source tree | to do, in the CI
SELinux policy, light service, touch service, libinit | written, never compiled
Images | to do
Start on the tablet | to do

Not ported yet, the files are here but not built: `parts/` (tablet settings), `viper/`, `ksu-next/`, `bootanimation/`, `x605l/` (4G model). The empty `Android.mk` of this folder keeps the build away from them.

### Known obstacles

- **Partition table in the kernel image.** The device tree of the 4.19 kernel has an `android,fstab` node with `vendor` only. The first stage of init reads that node before `fstab.qcom`, and then does not mount `/system`. The boot image of this version needs device trees without that node.
- **Lenovo files of Android 9.** Camera, sound, GPS, Bluetooth and DRM come from the stock ROM. How they behave on Android 15 is unknown.
- **Partitions.** The table of the tablet stays as it is: 3 GB for `system`, with `product` and `system_ext` inside, and 1 GB for `vendor`.
- **Data.** `/data` must be formatted. It is not encrypted: there is no `metadata` partition.

### Build

- Device tree in `device/lenovo/X605F`, then `bash tools/fetch-kernel-4.19.sh` there: it downloads the kernel image and checks it.
- [Kernel source](https://github.com/Dok-T/android_kernel_lenovo_X605F/tree/4.19) in `kernel/lenovo/X605F`, for the headers only.
- Lenovo files in `vendor/lenovo/X605F`. The tree is analysed without them, but the result cannot start.
- `source build/envsetup.sh && lunch lineage_X605F-bp1a-userdebug`

`bash tools/ci/check_tree.sh` checks this tree without the Android sources.

Actions → LineageOS 22.2 trial → Run workflow, on this branch: analysis, then the parts written for the tablet. It uses the free GitHub computers, which stop after 6 hours: `tools/ci/split/` keeps the state of a build for the next job. No release and no signing key.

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
