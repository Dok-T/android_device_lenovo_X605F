# Problems met, causes and fixes

The commits are the ones of this repository, or of the [kernel repository](https://github.com/Dok-T/android_kernel_lenovo_X605F/tree/4.19) when "kernel" is written. The kernel problems are in [its own page](https://github.com/Dok-T/android_kernel_lenovo_X605F/blob/4.19/docs/fixes.md).

## Start of Android

symptom | line of the log | cause | fix
:-------|:----------------|:------|:---
17.1 restarts every 102 s | `Fatal signal 11 … audio@2.0-servi`, `WATCHDOG KILLING SYSTEM PROCESS` | Lenovo audio library with the Android 9 layout of `audio_stream_in` | `542b25c`
17.1, no Wi-Fi | `wpa_supplicant` does not start | Lenovo library that wants `libclang_rt.ubsan_standalone-aarch64-android.so`, absent from Android 10 | `5fe75b3`, built from source
Turns off alone, starts TWRP | `CarrierConfigLoader … ArrayIndexOutOfBoundsException`, `--reason=RescueParty` | `config_sms_capable` at `false`: `com.android.phone` crashes in a loop, and `RescueParty` asks for the recovery. Hidden when a PC is connected | `81bdd0a` (16.0), `e0e8465` (17.1). The checks refuse the old value
No `/system` | `boot` stays on the logo | Android 9 mounts `system` from the `fstab` in the device tree, and the kernel source has the one of another tablet | `_m10` files copied before the build, `check_boot_dtb.py`

When `RescueParty` opens TWRP with a request to erase the data, do not erase: start the system again and read the log.

## Media

symptom | cause | fix
:-------|:------|:---
17.1, damaged videos during playback | the software codecs of Android 10 only look in `/system/lib64/vndk-sp-29`, absent from the ROM: `media.swcodec` crashes | `2f0ef67`
17.1, FM radio silent | the service was renamed (`fm_dl` to `vendor.fm`), and SELinux refused its properties | `795e234`
FM radio stops when turned off | notification channel deleted while the service is in the foreground | `afc61e0` (16.0), `5840ca5` (17.1)
Green photos | kernel, [`v4l2_buffer.reserved`](https://github.com/Dok-T/android_kernel_lenovo_X605F/blob/4.19/docs/fixes.md) | kernel r42

## Applications and settings

symptom | cause | fix
:-------|:------|:---
17.1, a Qualcomm application stops 32 times | `com.qualcomm.qcrilmsgtunnel` wants `android.hidl.manager@1.0-java`; Android 10 has another name | `213b9b5`, the old name is declared too
Setup wizard stops at its end | LineageOS opens the home screen before the wizard is off | `d567941` (16.0), `5177f48` (17.1). Harmless: the setup is saved
17.1, hotspot band grey | country empty | `3e90f6c`, see [system.md](system.md#country-of-the-wi-fi-and-5-ghz-hotspot)
Face unlock stops at each lock | permission missing for `getCurrentUser()` | `264a8e7` (16.0), `9983c6f` (17.1)
Low sound | Lenovo volume curve, made for Dolby | `98ab9bb` (16.0), `1eebcd7` (17.1)

## Build

message | cause | fix
:-------|:------|:---
`ValueError: invalid literal for int() with base 10: '0xC0000000'` | Android 10 wants partition sizes in decimal | `7aa3dc5`
`HAL "android.hardware.cas" has a conflict` | Android 10 declares it by itself | block removed from `manifest.xml` on 17.1
`searching for label "/firmware"` | root entry without a SELinux label on 17.1 | `4423e97`
`lineage.updater.uri cannot exceed 91 bytes` | limit of Android 9 on system properties | shorter address
`already in the channel` for a first ROM | `git diff --quiet` does not see a new file | `git add`, then `git diff --cached --quiet`

## Still open

- **GPS**: no position at the last report. The labels of the coprocessors were added; a log taken outdoors is needed.
- **Trails on the display**: cause not found. The fences, the backlight and the panel commands were compared with Lenovo 3.18 and are not the cause. A screenshot taken during a trail would tell whether the GPU or the panel is concerned.
- **Front flash**: see [system.md](system.md#flash-of-the-front-camera).
- **Lock screen code**: once, Android refused a new code after a hard restart. Cause open.

## Logs to join to a report

Take them just after the problem, and remove your serial number, addresses and network names before publishing them.

```bash
adb logcat -b all -d > logcat.txt
```

```bash
adb shell su -c dmesg > dmesg.txt
```

After a restart by itself, the last kernel log is in `/sys/fs/pstore/`.

Do not read `/sys/kernel/debug/gpio` or `/sys/kernel/debug/pinctrl` with the 4.19 kernel: the tablet restarted during that read, probably because some pins belong to the secure hardware.
