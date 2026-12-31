# TB-X605F · LineageOS 17.1 bring-up

Experimental ROM for the Wi-Fi tablet. It starts and is used on one TB-X605F with the 4.19 kernel; several features are only tested on a PC. **[Technical documentation](docs/README.md)**: state of each feature, how it works, build, problems and causes.

Do not flash a Xiaomi kernel or a TB-X605FC image. The source tree follows [Yahoo-Mike's LineageOS 16.0 work](https://github.com/Yahoo-Mike/android_device_lenovo_X605F/tree/9e23ad352689905fffd448006658bbdf7d745527) with its original copyright and licensing. The inherited fingerprint is different from the September 2019 test unit.

### Kernel and Wi-Fi

The 4.19 kernel of the [kernel repository](https://github.com/Dok-T/android_kernel_lenovo_X605F/tree/4.19) is the default: run `bash tools/fetch-kernel-4.19.sh` in the device tree. The 3.18 source is still needed for the kernel headers of the HALs. `X605F_KERNEL_4_19 := false` builds the 3.18 kernel instead.

WPA3: LineageOS 17.1 builds wpa_supplicant with `CONFIG_SAE`, the manifest declares supplicant 1.2, which Android 10 needs to ask for WPA3, and the 4.19 Wi-Fi driver advertises SAE. The support of the Wi-Fi firmware is not proven, and LineageOS turns WPA3 off on phones with the same driver. So a network that accepts both WPA2 and WPA3 is saved as WPA2 (`patches/frameworks/base/0002`), and only a network with WPA3 alone uses it. Protected management frames are off by default (`pmf=0`) because they [stop this driver on mixed networks](https://github.com/LineageOS/android_device_fairphone_FP3/commit/fb6f72c538aaf59c31b9297256e99d8d10165ab9); Android still asks for them on a WPA3 network. 5 GHz is enabled.

### Models

One ROM for the Wi-Fi TB-X605F and the 4G TB-X605L. At boot, `init/init_x605f.cpp` reads `ro.boot.baseband`, which LK sets from the chip: `apq` for the SDA450 of the TB-X605F, `msm` for the SDM450 of the TB-X605L. On the TB-X605L it sets `ro.boot.product.hardware.sku` to `lte`, and Android then reads the files that [`x605l/`](x605l) installs: radio interfaces, telephony feature and SMS. On the TB-X605F it sets `ro.radio.noril`, and the tablet settings app disables the SMS, SIM toolkit and cell broadcast apps. The kernel image needs the device trees of both models, which `tools/ci/check_boot_dtb.py` checks.

The TB-X605L has never been tested. Owners report mobile data and SMS, but no voice calls, with [Ubuntu Touch](https://devices.ubuntu-touch.io/device/x605). Never write `modem`, `modemst1`, `modemst2`, `fsg` or `persist` on this model: they hold the IMEI and the radio calibration.

### Build

Actions → LineageOS 17.1 build → Run workflow, or push a commit containing `[build]`. Other pushes run the preflight only. The workflow adapts the [LibreHU Android 9 build](https://github.com/LibreHU/android_device_alps_ac8257_demo/blob/46130f29578b784d72475d99d450618fd27f3743/.github/workflows/lineage-build.yml) for X605F. It uses an enforcing kernel command line, ccache and Git LFS. Build outputs are boot.img, system.img.zst, a manifest and checksums, retained for 14 days. These images use the public test keys. No LibreHU keys are used.

### Releases

As LibreHU publishes its ROM builds, every successful build of `lineage-17.1` becomes a public prerelease, always, `lineage-17.1-<YYYYMMDD-HHMM>-<commit>` (build date from `ro.build.date.utc`). It holds the signed zip for TWRP (boot, system and vendor), build.prop, manifest.xml and SHA256SUMS; the zip contains Lenovo and Qualcomm proprietary files. `lineage-publish-existing.yml` publishes a build of the last 14 days from its artifacts; `lineage-delete-release.yml` deletes one build release. Not tested on the tablet.

### OTA

The job always builds target files, signs them with the private keys in the `X605F_SIGNING_KEYS` secret and makes a signed OTA zip, following the [LineageOS signing guide](https://wiki.lineageos.org/signing_builds). The zip joins the build release and its entry is added to the version channel on branch `ota`, always.

Each LineageOS version has its own channel. `lineage.updater.uri` in system.prop points this 17.1 tree at `17.1/{device}.json` (Android 9 caps a property value at 91 bytes), so a 17.1 tablet never receives another version. The OTA zip contains the system, vendor and boot images, so it redistributes Lenovo and Qualcomm proprietary files. 

**Do not flash `lineage-16.0-20261222-0721-1568fb2`:** it was built without these M10 files and most likely cannot start.

### Inputs

- Place the device tree in `device/lenovo/X605F` and run `bash tools/restore-prebuilts.sh` from that directory to fetch the two Wi-Fi files.
- Place [vendor](https://github.com/Dok-T/android_vendor_lenovo_X605F) in `vendor/lenovo/X605F` and run its fetch-blobs.sh.
- Use [official-3.18.120](https://github.com/Dok-T/android_kernel_lenovo_X605F/tree/official-3.18.120) at `kernel/lenovo/X605F`. The defconfig is m10_msmcortex_defconfig. Copy the `_m10`/`-m10` files over `msm8953.dtsi` and the two `dsi-panel-*-ft8201-1080p-video.dtsi`, as its AndroidKernel.mk does (the workflow does it): otherwise nothing mounts `/system`. Do not assume compatibility with stock WLAN modules.
- For iwpriv, populate hardware/iwpriv/src from LineageOS/android_external_wireless-tools at 91d69aa6978517b0bf615656b3bd7178585230d6 without its Android.mk. The workflow handles this automatically. Android 9 bionic lacks `<net/if_ether.h>`, so hardware/iwpriv adds a small compatibility header and builds with `-D_BSD_SOURCE`.
- Use `lunch lineage_X605F-userdebug` and `m systemimage bootimage` in an Android 10 build environment.

### Upstream notes

# device tree for Lenovo Smart Tab M10 wifi (TB-X605F)

## Release info
This is a work in progress.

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

To build:

```
source build/envsetup.sh
brunch lineage_X605F-eng
```

## Tablet settings

`parts/` adds a "Tablet settings" page to the Android settings. Settings that the running kernel lacks are hidden.

page | settings
----:|:-------
Profiles | standard, two battery savers, performance, games, own profiles, a quick settings tile, a profile while charging or on low battery
Monitor | live processor, graphics and memory graphs, temperatures
LED | modes and effects, two colours, brightness, colour and effect for each app, charging colours
Display | colour balance, saturation, contrast, brightness and hue (4.19 kernel)
Touch | double tap to wake, vibration strength
Processor | lowest and highest speed, governor and its delays, active cores, touch and app boost
Graphics | lowest and highest speed, governor, sleep delay
Memory, storage and network | swap, caches, write-back, disk scheduler and read-ahead, TCP
Battery | capacity, cycles, current, voltage, temperature, charge limit, charge current

- The app stores each choice in a `persist.x605f.*` property. `parts/init.x605f.settings.rc` writes it to the kernel, at the end of the boot and at each change.
- After three failed starts in a row, the settings are not applied until the user asks for it.
- `hardware/light/` is the light service: it mixes the red, green and blue LEDs, plays the effects and reads `persist.x605f.led.*`.
- Tested on a PC only (Robolectric tests of the app, unit tests of the light service). Not tested on the tablet.

## USB

Details: [docs/usb-tools.md](docs/usb-tools.md), [docs/usb-network.md](docs/usb-network.md).

`usbtools/` adds "USB tools" to the apps and to the connected devices of the Android settings. The tablet becomes one of these for a PC:

- a keyboard and a touchpad, with the US, UK, French, German and Spanish layouts. The PC makes the gestures, as with the touchpad of a laptop. Wheel and middle click. The touchpad goes above, below or beside the keyboard, in landscape and in portrait;
- a graphics tablet, with pressure, button and eraser. The area moves and changes size, and a hand may rest on the glass;
- a USB drive that starts the PC from an ISO or IMG file. ISO files without a hard disk part are shown as a CD drive;
- two webcams, front and back, 1280x720 or 640x480, with a microphone;
- speakers and a microphone, without the webcams;
- a game controller (Xbox 360 or common), a guitar for Guitar Hero and Clone Hero, or a keyboard for games. Tilt the tablet to steer or for Star Power;
- a MIDI piano, pads or a mixer for Ableton Live, FL Studio, Pro Tools and others, and shortcuts for Premiere Pro, Photoshop, Final Cut Pro, DaVinci Resolve and others. Live, FL Studio, Cubase, OBS, REAPER and Ardour also light the buttons and move the faders ([how, and the files for the PC](usbtools/pc/README.md)).

The 33 profiles can be copied and changed: move, resize, add or remove the buttons, sticks, knobs and faders.

The `x605f_usbd` daemon takes the USB port from Android for this, and gives it back at the end: file transfer and USB debugging stop meanwhile. Needs the 4.19 kernel.

With the 4.19 kernel, USB Wi-Fi adapters get a `wlanusb0` interface. Android 9 and 10 only manage the internal Wi-Fi: these adapters are for root tools. Their firmware is in `prebuilt/usb-wifi-firmware/`.

Tested on a PC only: the app with Robolectric on Android 9 and 10, the daemon with the 4.19 kernel in QEMU against a virtual computer (keyboard, touchpad, mouse, graphics tablet, CD drive, USB drive, webcams, sound, controllers, MIDI). On the tablet, the keyboard, the mouse and the webcam with the front camera work. Two webcams at once and the Xbox controller need a newer kernel than r50.

## No Android Developer Verifier

`verifier-placeholder/` is an empty application with the name of this Google service, so the Play Store cannot install the real one. This Android version has no verification of its own: only the Play Store looks for the service. Not tested on the tablet.

## CDs and DVDs

Details: [docs/cd-dvd.md](docs/cd-dvd.md).

A USB CD or DVD drive on the OTG port, often with its own power supply or a powered hub:

- discs with files are in the Files app, read-only, and visible to the apps. A patch of `vold` mounts them (ISO 9660, Joliet, Rock Ridge, UDF). Android has no player for the menus of DVD video and none is included; nothing here removes a copy protection;
- `cdplayer/` adds "CD player" to the apps, for audio CDs: tracks, pause, seek, eject, sound with the screen off. The `x605f_cdd` daemon reads the sound from the drive;
- the button of the drive unmounts the disc and opens the tray. Files on a CD that starts with music (CD-Extra) are not shown.

Tested on a PC only: the changed `vold` code of both Android versions and the daemon with the 4.19 kernel in QEMU against a virtual USB drive (CD, DVD video, UDF, audio CD with a scratch, eject button, cable pulled out), the app with Robolectric on Android 9 and 10. Not tested on the tablet, nor with a real drive.

## Face unlock

`faceunlock/` adds "Face unlock" to Settings > Security, and a patch of the Settings app lists it with the pattern, the PIN and the password. A patch of the setup wizard offers it at the first start: screen lock, then face. It works on the tablet only, without Google services: no network permission, no picture kept, only 128 numbers for each sample of the face.

part | role
----:|:----
`jni/` | small engine for the models: YuNet finds the face, SFace measures it, MiniFASNet looks for the signs of a photo or a screen
`FaceTrustService` | Android trust agent: looks for the owner for 8 seconds when the screen turns on, never when another app uses a camera
`AppCheckService` | one check for an app that asks Android for a biometric, through `AppFaceDaemon` in the face service of Android (`patches/frameworks/base`). Off until "Use in other apps" is on
`LockHint` | says on the lock screen what happens: looking, not recognized, camera in use, code needed. A tap tries again
`SetupActivity` | the step of the setup wizard: asks for a screen lock, or its code, then opens `EnrollActivity`
`EnrollActivity` | takes 10 samples, up to three looks (glasses, beard, other light)
`tools/convert_models.py` | writes `assets/` from the ONNX files, whose SHA-256 it checks

- Less safe than a code: the front camera has no depth sensor. A photo, a look-alike or a sleeping owner can open the tablet. The photo check only makes it harder, and turns itself off at the enrolment when it does not work with the face and the camera.
- "Use in other apps" is for the apps that only ask who is there. Apps with keys that need a biometric, like many banks, refuse the face: nothing runs in the secure hardware, so Android gets no proof to open these keys. Compiled and simulated on a PC, not tested on the tablet.
- Android asks for the code after a restart: until it is typed once, Android runs no trust agent, so the lock screen shows nothing about the face. It also asks for it after 5 refused faces, and by its own rules: 72 hours at most, and 4 hours after a face unlock on Android 10.
- On Android 10 the app sets `trust_agents_extend_unlock` to 0, without which a trust agent cannot open a locked tablet. It gives the old value back when face unlock is turned off.
- The setup step is only in the setup wizard of LineageOS. With a GApps package that brings Google's own wizard, use Settings > Security.
- Tested on a PC only: engine against ONNX Runtime and OpenCV, 300 pairs of public photos, Robolectric tests of the app on Android 9 and 10. On the tablet, a face could be added on Android 10 (25/12/2026). The unlock itself, the text on the lock screen and the setup step are not tested there.
- Sources and licences of the models: `faceunlock/NOTICE`.
