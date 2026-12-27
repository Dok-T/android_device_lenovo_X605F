# USB tools: the tablet as a USB device for a PC

State: tested on a PC, never on the tablet. Needs the 4.19 kernel, r48 or later for the webcam and for images above 2.3 GB.

part | path
----:|:----
Application `X605FUsbTools`, package `org.lineageos.x605f.usbtools` | [`usbtools/src/`](../usbtools/src)
Root daemon `x605f_usbd` | [`usbtools/daemon/x605f_usbd.c`](../usbtools/daemon/x605f_usbd.c)
SELinux rules | [`sepolicy/private/x605f_usbd.te`](../sepolicy/private/x605f_usbd.te)

The application is in the launcher and in the connected devices of the Android settings (`com.android.settings.category.ia.connect`).

## Why a daemon

Only one USB gadget can hold the USB controller. Android configures its own one (`g1`) in configfs for MTP and ADB. An application cannot write there, so the daemon:

1. builds a second gadget, `/config/usb_gadget/x605f`;
2. writes `none` in the `UDC` file of the gadget of Android, which frees the controller;
3. writes the name of the controller in the `UDC` file of ours;
4. does the opposite when the application disconnects, stops or crashes.

If the daemon itself dies, `init` starts it again. It then finds the old gadget, removes it and gives the port back to `g1`. File transfer and USB debugging stop while a tool is on.

## Protocol

The application connects to the `x605f_usbd` stream socket. SELinux only lets `platform_app` in. A message is one byte for the type, the size of the data in 4 bytes (big endian), then the data.

from the application | data | effect
--------------------:|:-----|:------
`H` | none | start the keyboard and the mouse
`K` | 8 bytes | state of the keyboard, in the boot protocol format of USB HID
`M` | 4 bytes | buttons, x, y, wheel
`D` | 2 bytes and a file descriptor (`SCM_RIGHTS`) | start the drive. First byte: 1 for a CD drive. Second byte: 1 to let the PC write
`V` | none | start the webcam
`F` | one JPEG, 1 MiB at most | one picture

to the application | data | meaning
------------------:|:-----|:-------
`O` | none | started
`E` | text | did not start
`S` | 1 byte | 1 when the PC has configured the device (`/sys/class/udc/*/state`)
`L` | 1 byte | keyboard lights: 1 num lock, 2 caps lock, 4 scroll lock
`R` | 6 bytes | the PC opens the webcam: width, height, pictures per second. All 0 when it closes it

## What the PC sees

All three use the vendor `0x1d6b` (Linux Foundation). The product number changes with the tool, so that Windows does not mix up the drivers.

tool | product | function | details
----:|:--------|:---------|:-------
keyboard and mouse | `0x0104` | `hid.0`, `hid.1` | HID boot protocol, no OUT endpoint, as a common keyboard: a BIOS expects that
drive | `0x0105` | `mass_storage.0` | CD drive, or removable disk, read-only unless asked
webcam | `0x0106` | `uvc.0` | UVC 1.0, MJPEG, 1280x720 and 640x480, 30, 20 and 10 pictures per second, no sound

- **Keyboard**: US, UK, French, German and Spanish layouts. A lost key release would repeat a key for ever, so the daemon waits up to 100 ms for the PC to take each report, and releases all keys at the end.
- **Drive**: the application opens the file and passes the descriptor. The daemon gives `/proc/self/fd/N` to the kernel, so it needs no path. An ISO without the start code of a disk (bytes `55 AA` at 510), like the ones of Windows, is shown as a CD drive. The others, Linux images among them, are shown as a USB drive, which works on more computers. A CD needs 600 KiB at least.
- **Webcam**: the application takes the pictures with the Camera API 1 and compresses them (JPEG, quality 80 at first). The daemon answers the UVC questions: format negotiation, automatic exposure and brightness. The kernel offers UVC 1.5 by default, whose answers are longer than ours: a Linux PC then refuses the webcam, so the daemon writes `0x0100` in `bcdUVC`.

## Kernel defects found by the test, fixed in r48

- Removing our gadget also removed the device that Android watches (`android0`), because all of them have the number 0:0. Details in the [kernel documentation](https://github.com/Dok-T/android_kernel_lenovo_X605F/blob/4.19/docs/usb.md).
- The webcam announced 20 camera controls that nothing answers.
- An emulated CD stopped at 2.3 GB.

## Test

A 4.19 kernel in QEMU, with `dummy_hcd`: the same virtual machine is the tablet and the PC. 56 checks, 0 failure: 200 key strokes, mouse, caps lock light, CD drive, last block of a 4 GB image, drive in read and write, webcam in both sizes, sudden end of the application and of the daemon.

`dummy_hcd` has no isochronous transfer: the test adds them to a private copy, never to this kernel. The application has 7 Robolectric tests, on SDK 28 and 29.

## Look for a problem

```bash
adb shell su -c 'ls /config/usb_gadget; cat /config/usb_gadget/*/UDC; cat /sys/class/udc/*/state'
```

`adb` over USB stops while a tool is on: use `adb` over Wi-Fi, or read the log afterwards.

```bash
adb logcat -d -s x605f_usbd X605FUsbTools
```
