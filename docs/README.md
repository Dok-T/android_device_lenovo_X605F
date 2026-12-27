# Technical documentation of the TB-X605F ROM

These pages describe what this device tree adds to LineageOS 16.0 (Android 9) and 17.1 (Android 10). They are the same on both branches; a difference between the two versions is written where it matters. The kernel has [its own pages](https://github.com/Dok-T/android_kernel_lenovo_X605F/tree/4.19/docs).

page | content
----:|:-------
[usb-tools.md](usb-tools.md) | the tablet as a keyboard, a touchpad, a graphics tablet, a drive or a webcam for a PC: daemon, protocol, USB gadget
[cd-dvd.md](cd-dvd.md) | CDs and DVDs in a USB drive: changes of `vold`, audio daemon, player
[usb-network.md](usb-network.md) | USB Wi-Fi and Ethernet adapters: chips, firmware files, limits
[system.md](system.md) | restart to EDL, KSM, Wi-Fi country, camera flash, LED, sound, face unlock
[android-patches.md](android-patches.md) | every patch of the Android sources, and why
[selinux.md](selinux.md) | where the rules go, labels, Android 10 ioctl lists, how to check them
[build.md](build.md) | build, kernel, signature, publication, checks before a build
[troubleshooting.md](troubleshooting.md) | problems met on this tablet, their cause and their fix

## Words used for the state of a feature

- **Confirmed**: seen on a real TB-X605F.
- **Tested on a PC**: run in an emulator, or in unit tests, with the real source code. Never on the tablet.
- **Compiled**: only built, or read in the code.

## State on 27 December 2026

feature | state
-------:|:-----
Display, touch, Bluetooth, internal Wi-Fi, video, photos, FM radio, headphones, MTP | confirmed with the 4.19 kernel, on one tablet
USB OTG | broken up to kernel r47. Cause found in the code, fixed in r48, not tried yet
USB tools, CD and DVD | tested on a PC
USB Wi-Fi and Ethernet adapters | compiled
EDL entry, KSM, 5 GHz hotspot on 17.1 | compiled; the merge of KSM was seen in an emulator
Face unlock | a face can be added on the tablet. The unlock itself is not confirmed
Front camera flash | not working yet on the tablet at the last report
GPS | not working at the last report, cause not proven
4G model TB-X605L | never tried
