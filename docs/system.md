# System features

## Restart to EDL

State: compiled. EDL (emergency download) is the mode of the Qualcomm boot ROM that flashes a tablet that no longer starts.

- `restart_edl` in `config_restartActionsList` adds the entry to the advanced restart menu. A patch of SystemUI handles it: [`Power-menu-restart-to-EDL.patch`](../patches/frameworks/base).
- The entry does the same as `adb reboot edl`. The kernel (`drivers/power/reset/msm-poweroff.c`) then sets the download mode with a secure call, as the Lenovo 3.18 kernel does.
- The screen stays black: this is normal. Hold the power button to leave the mode. A PC sees the USB device `QUSB_BULK`.

## KSM: identical memory pages kept once

State: compiled. The merge of pages was seen in an emulator, the gain on the tablet is not measured. Needs kernel r48.

The C library of Android 9 and 10 already marks the private memory of the applications (`MADV_MERGEABLE`). So `init.qcom.rc` only turns the kernel thread on:

file in `/sys/kernel/mm/ksm/` | value | effect
-----------------------------:|:------|:------
`pages_to_scan` | 100 | 400 KiB for each pass
`sleep_millisecs` | 200 | five passes a second, so 2 MB of memory read per second
`run` | 1 | on. 0 stops it, 2 stops it and separates the pages

A kernel without KSM ignores these lines. To see the gain, `pages_sharing` × 4 KiB is the memory saved:

```bash
adb shell su -c 'grep . /sys/kernel/mm/ksm/*'
```

## Country of the Wi-Fi and 5 GHz hotspot

State: compiled, Android 10 only.

- **Symptom**: the band of the hotspot is grey on 17.1. `WifiTetherApBandPreferenceController` turns the choice off when `getCountryCode()` is empty.
- **Cause**: without a SIM card, Android takes the country from `ro.boot.wificountrycode`. `init/init_x605f.cpp` reads it from `/mnt/vendor/persist/nv/ccode`, but Android 10 calls `vendor_load_properties()` before `persist` is mounted. Android 9 calls it later and has the value.
- **Fix** (`3e90f6c`): `init.qcom.early_boot.sh` runs after the mount. It reads two capital letters into `vendor.x605f.wifi_country`, and `init.qcom.rc` copies them to `ro.boot.wificountrycode`, because SELinux does not let the script write `ro.boot.*`.

```bash
adb shell getprop ro.boot.wificountrycode
```

## WPA3 on 17.1

`wpa_supplicant` has `CONFIG_SAE` and the 4.19 driver announces SAE. The owner reports a working WPA3 connection on the tablet, but `key_mgmt=SAE` was not read in a log yet, and LineageOS turns SAE off on phones with the same driver. So:

- a network that accepts WPA2 and WPA3 is saved as WPA2 (`patches/frameworks/base/0002`);
- `pmf=0` by default: protected management frames [stop this driver on mixed networks](https://github.com/LineageOS/android_device_fairphone_FP3/commit/fb6f72c538aaf59c31b9297256e99d8d10165ab9). Android still asks for them on a WPA3 network.

## LED

`hardware/light/` replaces the Qualcomm library, which wrote to a `blink` file that only the red LED has with the 4.19 kernel, and turned the LED off when that failed. The service mixes the three colours, plays the effects and reads `persist.x605f.led.*`. It is the only one that writes to the LED. `config_deviceLightCapabilities` is 75, so that LineageOS offers the choice of colours. The hardware is in the [kernel documentation](https://github.com/Dok-T/android_kernel_lenovo_X605F/blob/4.19/docs/hardware.md#led).

## Flash of the front camera

State: does not work yet at the last report from the tablet.

The tablet has no flash. The kernel (r47 and later) makes one from the notification LED: the three colours together. Three things are needed:

1. the kernel driver `leds-x605f-flash`;
2. `<FlashName>pmic</FlashName>` for the four front modules in `camera_config.xml` (vendor repository). Without this name, the kernel puts the flash identifier back to -1;
3. a change of the camera library. In `camera.msm8953.so`, Lenovo replaced `QCameraParameters::setFlash()` by an error: `Invalid flash value,tab5_m10 not support flash`. The vendor repository has a library with the Qualcomm function written again in the same place.

In the last log, the camera application itself asked for `flash-mode=off`, because it was in HDR mode: Snap turns the flash off in every scene but "auto". Try with HDR off before looking further.

## Sound level

The Lenovo volume curve stops at -12 dB for the headphones and -8.6 dB for the speakers. Lenovo makes up for it with Dolby Atmos, which LineageOS does not have. The curve of this tree goes to -6 dB and -3.6 dB. Nothing changes under 60 % of the volume (`98ab9bb` on 16.0, `1eebcd7` on 17.1).

## Face unlock and other applications

The [README](../README.md#face-unlock) describes the parts. Technical notes:

- **Trust agent.** Android starts no trust agent before the first code after a restart. On Android 10, `trust_agents_extend_unlock` must be 0 for an agent to open a locked tablet.
- **Permission.** `ActivityManager.getCurrentUser()` needs `MANAGE_USERS` or `CREATE_USERS` on top of `INTERACT_ACROSS_USERS`. Without it, the application stopped each time the screen was locked, and Android then waited up to 30 minutes before it started the agent again. Robolectric does not check permissions, so the tests passed.
- **Other applications.** `BiometricPrompt` needs a sensor. `FaceService` (Android 10) or `FingerprintService` (Android 9) uses our application for the time of one look. A real HAL declared by the application is impossible: a `neverallow` rule forbids `hal_face_server` for `platform_app`.
- **Definite limit.** Nothing runs in the secure hardware: the authenticator identifier is 0 and there is no authentication token. The applications that bind a key to a biometric, like many banks, refuse. A token is signed with a key that never leaves the secure hardware ([Android documentation](https://source.android.com/docs/security/features/authentication)), so the face cannot become a strong (class 3) biometric. This tree will not make false tokens.
