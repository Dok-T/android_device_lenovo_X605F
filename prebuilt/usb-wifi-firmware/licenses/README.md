# Firmware of USB Wi-Fi and Ethernet adapters

The kernel drivers load these files from `/vendor/firmware`. All of them may be redistributed: the licences are in this folder.

- From [linux-firmware](https://git.kernel.org/pub/scm/linux/kernel/git/firmware/linux-firmware.git), 27/12/2026: everything that is not listed below. Its `WHENCE` file gives the version and the licence of each file. `ath9k_htc` and `carl9170-1.fw` are free software: [open-ath9k-htc-firmware](https://github.com/qca/open-ath9k-htc-firmware), [carl9170fw](https://github.com/chunkeey/carl9170fw).
- `atmel_*.bin`: Debian package `atmel-firmware` 1.3-7.
- `zd1211/`: Debian package `firmware-zd1211` 1.5-13.

Missing: `isl3886usb` and `isl3887usb` of the old Prism54 adapters (`p54usb`). Nobody has the right to redistribute them.
