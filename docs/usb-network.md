# USB Wi-Fi and Ethernet adapters

State: compiled with kernel r48, no adapter tried.

## What works and what does not

- **Ethernet**: Android 9 and 10 manage a USB Ethernet adapter by themselves (`eth0`), when its driver is in the kernel and its interface has a name in `eth`.
- **Wi-Fi**: Android 9 and 10 only manage one chip, the internal one. A USB adapter gets the interface `wlanusb0` and nothing in the Android settings. It is for root tools: `iw`, `wpa_supplicant` started by hand, capture and monitor tools.
- The kernel calls these interfaces `wlanusb%d` on purpose. With an adapter present at boot, `wlan0` could go to it, and the internal Wi-Fi would stop.
- The port must give enough current. Use a powered hub for a high power adapter.

## Wi-Fi chips

driver | chips | firmware in `/vendor/firmware`
------:|:------|:-----------------------------
`ath9k_htc` | Atheros AR9271, AR7010 | `ath9k_htc/`
`carl9170` | Atheros AR9170 | `carl9170-1.fw`
`ath6kl_usb` | Atheros AR6004 | `ath6k/AR6004/`
`ar5523` | Atheros AR5523 | `ar5523.bin`
`at76c50x` | Atmel AT76C503, AT76C505 | `atmel_at76c50*.bin`
`brcmfmac` | Broadcom and Cypress 43143, 43236, 43242, 43569, 4373 | `brcm/`
`p54usb` | Intersil Prism54 | **not included**: its licence does not allow it
`libertas`, `libertas_tf` | Marvell 8388, 8682 | `libertas/`, `lbtf_usb.bin`
`mwifiex_usb` | Marvell 8766, 8797, 8801, 8897, 8997 | `mrvl/`
`mt7601u` | MediaTek MT7601U | `mt7601u.bin`
`mt76x0u`, `mt76x2u` | MediaTek MT7610U, MT7612U, MT7662U | `mediatek/`
`rt2500usb`, `rt73usb`, `rt2800usb` | Ralink RT2500, RT73, RT2870, RT3070, RT3572, RT3573, RT5370, RT5572 | `rt73.bin`, `rt2870.bin`
`rtl8187` | Realtek RTL8187, RTL8187B | none needed
`rtl8192cu`, `rtl8xxxu` | Realtek RTL8188CU, RTL8192CU, RTL8192EU, RTL8723AU, RTL8723BU | `rtlwifi/`
`r8188eu`, `r8712u` | Realtek RTL8188EU, RTL8188SU, RTL8191SU, RTL8192SU | `rtlwifi/`
`rsi_usb` | Redpine RS9113 | `rsi/`
`zd1211rw` | ZyDAS ZD1211, ZD1211B | `zd1211/`
`rndis_wlan` | Broadcom 4320 | none needed

**Not possible with this kernel**: the Realtek AC and AX chips (RTL8812AU, RTL8821CU, RTL8852BU and others). Linux 4.19 has no driver for them; the ones on the Internet are outside the kernel and have not been added.

## Firmware files

[`prebuilt/usb-wifi-firmware/`](../prebuilt/usb-wifi-firmware) is copied to `/vendor/firmware` by `device.mk` (7.7 MB with the licences). The files come from `linux-firmware` and two Debian packages; the licences are in [`licenses/`](../prebuilt/usb-wifi-firmware/licenses).

## Look for a problem

```bash
adb shell su -c 'dmesg | grep -i -e firmware -e wlanusb -e "usb 1-"; ip link'
```

`Direct firmware load for … failed with error -2` names a file that is missing.
