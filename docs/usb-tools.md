# USB tools: the tablet as a USB device for a PC

State: the keyboard, the mouse and the webcam with the front camera work on the tablet. The rest is only tested on a PC. Needs the 4.19 kernel, r48 or later for the webcam and for images above 2.3 GB. Two webcams at once and the controller for Xbox need r51 or later: without it the daemon starts one webcam, and a common USB controller. Several tools at once and the second screen are only tested on a PC.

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

Since Android 10, `adbd` ends when it finds no USB port, and `init` starts it again every second. The daemon therefore sets `vendor.x605f.usb_mode`: `1` during a tool, `adb` when ADB must come back, `0` when it is off in the settings. `x605f_usbd.rc` stops and starts `adbd` with it. It leaves `adbd` alone when ADB also works over the network.

## Protocol

The application connects to the `x605f_usbd` stream socket. SELinux only lets `platform_app` in. A message is one byte for the type, the size of the data in 4 bytes (big endian), then the data.

from the application | data | effect
--------------------:|:-----|:------
`H` | none | start the keyboard, the touchpad and the mouse
`B` | none | start the graphics tablet and the keyboard
`K` | 8 bytes | state of the keyboard, in the boot protocol format of USB HID
`M` | 5 bytes | buttons, x, y, wheel, sideways wheel
`P` | 28 bytes | touchpad: 5 fingers (state, x, y), time in 100 µs, number of fingers
`G` | 7 bytes | pen: state (1 draws, 2 button, 4 eraser, 8 erases, 16 near), x and y from 0 to 32767, pressure from 0 to 1023
`D` | 2 bytes and a file descriptor (`SCM_RIGHTS`) | start the drive. First byte: 1 for a CD drive. Second byte: 1 to let the PC write
`V` | 1 byte | start 1: the two webcams, 2: the microphone and the speakers, 3: both. 4 more for one webcam only
`F` | number of the webcam (0 front, 1 back) and one JPEG, 1 MiB at most | one picture
`A` | sound, 48 kHz, 16 bits, one channel | what the microphone hears
`C` | 2 bytes, low byte first | press a media key and let it go: its number in the consumer page of HID. Only with the sound
`J` | 2 bytes | start a game controller. First byte: 1 for a gamepad, 7 for a guitar. Second byte: 1 to be one for Xbox 360
`X` | 12 bytes | state of the controller: buttons, triggers, sticks, in the order of a report of Xbox 360
`Y` | none | start the MIDI controller, with the keyboard and the mouse
`I` | MIDI bytes | to the PC
`W` | none | start the network of the cable, for the second screen
`N` | 1 byte, and a file descriptor for a drive | what comes beside the next start, and only that one: 1 the webcams, 2 the sound, 4 one webcam only, 8 a drive, 16 a CD drive, 32 the PC can write, 64 the network. 128 leaves ADB alone

to the application | data | meaning
------------------:|:-----|:-------
`O` | 4 bytes | started: number of webcams, sound, drive, network. What the USB port has no room for is missing
`E` | text | did not start
`S` | 1 byte | 1 when the PC has configured the device (`/sys/class/udc/*/state`)
`L` | 1 byte | keyboard lights: 1 num lock, 2 caps lock, 4 scroll lock
`T` | 1 byte | 1 when the PC reads the fingers of the touchpad itself, 0 when it only knows a mouse
`R` | 7 bytes | the PC opens a webcam: number, width, height, pictures per second. The last six are 0 when it closes it
`Q` | 1 byte | 1: the PC listens to the microphone, 2: it plays something, 3: both
`A` | sound, 48 kHz, 16 bits, two channels | what the PC plays
`X` | 1 byte | 1 when the controller is one for Xbox 360, 0 when it is a common one
`U` | 2 bytes | the game wants the controller to shake: heavy motor, light motor
`I` | MIDI bytes | from the PC, such as the positions of the faders
`N` | 4 bytes | address that the PC took on the network of the cable

## What the PC sees

All of them use the vendor `0x1d6b` (Linux Foundation). The product number changes with the tool, so that Windows does not mix up the drivers.

tool | product | function | details
----:|:--------|:---------|:-------
keyboard, touchpad and mouse | `0x0107` | `hid.0`, `hid.1`, `ffs.x605f` | keyboard and mouse with the HID boot protocol, no OUT endpoint, as a common keyboard: a BIOS expects that. The touchpad is a Windows Precision Touchpad
graphics tablet | `0x0108` | `hid.2`, `hid.0` | an external pen (HID digitizer): position, 1024 levels of pressure, button, eraser. With a keyboard for the shortcuts
drive | `0x0105` | `mass_storage.0` | CD drive, or removable disk, read-only unless asked
one webcam | `0x0106` | `uvc.0` | UVC 1.0, MJPEG, 1280x720 and 640x480, 30, 20 and 10 pictures per second
two webcams | `0x010d` | `uvc.0`, `uvc.1` | "TB-X605F front camera" and "TB-X605F back camera"
microphone and speakers | `0x0111` | `uac2.0`, `hid.4` | UAC2, 48 kHz, 16 bits: microphone in mono, speakers in stereo. The media keys of a common keyboard. `0x0110` was the same without them: Windows remembers the drivers of a number
controller for Xbox 360 | `0x0109` | `ffs.x605f_pad` | the interface of the controller of Microsoft, with vibration. Windows finds its driver by the name `XUSB10`
common controller | `0x010a`, `0x010b` for a guitar | `hid.3` | HID gamepad
MIDI controller | `0x010c` | `midi.0`, `hid.0`, `hid.1` | one MIDI port each way, with a keyboard and a mouse for the programs without MIDI
second screen | `0x0112` | `rndis.usb0` | a network between the PC and the tablet
several at once | `0x1000` and up | the ones above | one number for each combination

- **Keyboard**: US, UK, French, German and Spanish layouts. A lost key release would repeat a key for ever, so the daemon waits up to 100 ms for the PC to take each report, and releases all keys at the end.
- **Touchpad**: the PC gets the position of each finger, up to 5, and makes the gestures itself, as with the touchpad of a laptop. It asks for that with HID feature reports, which the `f_hid` driver of the kernel cannot answer: the daemon answers them itself through FunctionFS. `init` mounts its files, because SELinux keeps `mount` for it. If the PC never asks (a BIOS, an old system), the application makes the gestures: taps with 1, 2 or 3 fingers, scrolling both ways, zoom (Ctrl and wheel), and Windows shortcuts for 3 fingers.
- **Graphics tablet**: a USB device of its own, so that the PC lists a graphics tablet and not a mouse. On Windows, it works with the programs that use Windows Ink. A program that only knows WinTab needs the driver of a brand, and this tablet does not pretend to be of another brand. The screen does not see a pen that is only near: "Move only" moves without drawing. The pressure comes from the size of the contact, unless the stylus gives its own.
- **Older Linux**: before 6.4, the kernel ignores an external pen alone in its interface. The interface therefore also has an empty mouse, as Microsoft documents for its own needs.
- **Drive**: the application opens the file and passes the descriptor. The daemon gives `/proc/self/fd/N` to the kernel, so it needs no path. An ISO without the start code of a disk (bytes `55 AA` at 510), like the ones of Windows, is shown as a CD drive. The others, Linux images among them, are shown as a USB drive, which works on more computers. A CD needs 600 KiB at least.
- **Webcam**: the application takes the pictures with the Camera API 1 and compresses them (JPEG, quality 80 at first). The daemon answers the UVC questions: format negotiation, automatic exposure and brightness. A PC that changes the size closes the webcam and opens it again at once: the application keeps the camera for one more second, and tries again for 10 seconds if another application has it. The kernel offers UVC 1.5 by default, whose answers are longer than ours: a Linux PC then refuses the webcam, so the daemon writes `0x0100` in `bcdUVC`.

- **One webcam**: with "Both cameras at once" off. "Change camera", in the app and in its notification, changes the camera while the PC films. The USB stream stays open, as in the [webcam of Android 14](https://android.googlesource.com/platform/packages/services/DeviceAsWebcam/): the PC keeps the last picture until the other camera starts.
- **Several tools at once**: one of the keyboard, the graphics tablet, a controller or MIDI, and beside it the webcams, the sound, a drive and the second screen. If the USB controller refuses, the daemon tries again without the sound, then with one webcam, then with none, then without the drive and the network. The tool itself is never dropped. The app says what is missing. The webcams come first in the configuration, because their two interfaces are known by an even and an odd number, and the sound comes before MIDI, because Linux looks for its parts in the first audio function.
- **Second screen**: the cable carries a network (RNDIS, which Windows knows without a driver), and the picture comes with programs that already exist: [Apollo](https://github.com/ClassicOldSong/Apollo) on Windows, which adds a virtual screen, or [Sunshine](https://github.com/LizardByte/Sunshine), and [Moonlight](https://github.com/moonlight-stream/moonlight-android) or Artemis on the tablet. The tablet is `192.168.205.1`, the PC gets `192.168.205.2` from a small DHCP server in the daemon, without router and without name server: the Internet of the PC does not change. The interface is called `x605f0`, so that Android does not take it for its own USB tethering, and its route goes in table 97 (`local_network`), which every app may use. A Mac has no driver for RNDIS.
- **Two webcams**: the PC lists both cameras. If the hardware refuses two at once, the last one that the PC opens films. The daemon tries everything first, then without sound, then with one webcam: how much the USB controller of the tablet has room for is not measured yet.
- **Sound**: the PC hears the microphone, and plays on the speakers of the tablet or on what is plugged into it. The application records and plays, the daemon passes the sound to the sound card of the gadget. SELinux cannot tell this card from the one of the tablet: the daemon looks for its name.
- **Media keys**: with the sound, the notification and a widget send previous, play or pause, next, mute and volume to the PC, which sees a common keyboard. No driver and no program. The tablet does not know whether the PC plays, so one button does both. The notification has the look of a music player (`Notification.MediaStyle`) without a `MediaSession`: a session would also take the buttons of a Bluetooth headset away from the music of the tablet.
- **Controller for Xbox 360**: most games only know this one. It does not take a number of Microsoft: Windows accepts the name `XUSB10` instead ([Microsoft OS descriptors](https://learn.microsoft.com/en-us/windows-hardware/drivers/usbcon/microsoft-defined-usb-descriptors)). A Linux PC only looks at the number: switch "Xbox 360 controller" off there. Not tested with Windows.
- **Tilt**: the tablet has an accelerometer and no gyroscope. The angle for the wheel of a car and for Star Power comes from gravity.
- **MIDI**: mixers in the Mackie Control protocol (Ableton Live, FL Studio, Logic, Cubase, Studio One, Bitwig, Reaper, Premiere Pro, Audition) and HUI (Pro Tools), with the names, meters and faders that the program sends. Final Cut Pro, Photoshop, Lightroom and After Effects have no MIDI of their own: these profiles send keyboard shortcuts.

## Profiles

Games, gamepads, guitars, music and editing use the same screen: buttons, sticks, faders, knobs, wheels, pads, piano keys, touchpad. [`res/raw/profiles.txt`](../usbtools/res/raw/profiles.txt) has the 45 profiles of the application. Each one can be copied and changed on the tablet: move and resize the controls on a grid of 64 x 40, change their name, colour and action, add and remove some. Actions are keys, a place on the keyboard whatever its layout (`pos:1a` is W on a US keyboard and Z on a French one), mouse, controller, MIDI notes and controls, the functions of a mixer, those of OBS and any OSC message. A button can hold, toggle, or go through several states.

## Languages of the programs

A program that answers lights the buttons, names the tracks, moves the faders and shows its levels.

language | programs | on the PC | tried with
--------:|:---------|:----------|:----------
Akai APC mini (MIDI) | Ableton Live: clips, scenes, faders | nothing | messages only
own script (MIDI) | FL Studio: step sequencer, mixer. Cubase and Nuendo 12: mixer, quick controls, commands | a file of [`usbtools/pc`](../usbtools/pc) | an imitation of the program, made from its published interface
[obs-websocket 5](https://github.com/obsproject/obs-websocket/blob/release/5.0.0/docs/generated/protocol.md) (Wi-Fi) | OBS 28 and newer: scenes, sources, sound, recording, studio mode | nothing | OBS 30.0.2
[OSC](https://www.reaper.fm/sdk/osc/osc.php) (Wi-Fi) | REAPER, [Ardour](https://manual.ardour.org/using-control-surfaces/controlling-ardour-with-osc/) | nothing | REAPER 7 and Ardour 8.4
Mackie Control, HUI (MIDI) | the others, and Fairlight in DaVinci Resolve | nothing | messages only
MIDI with feedback | DJ programs, with a mapping for Mixxx. Lightroom with MIDI2LR | a file for Mixxx | messages only
MPE (MIDI) | synthesizers that know it | nothing | messages only

- The scale pads only have the notes of the chosen scale (11 scales, any root). The pads of MPE give each finger its own channel, for the bend and the sound.
- The screen does not measure how hard a pad is hit: the height of the finger on the pad gives the velocity.
- The application has the `INTERNET` permission for OBS, REAPER and Ardour. It connects to the address that the user writes, and to nothing else. For OSC it listens on the UDP port 9000 while such a profile is open, and only takes the packets of that address.
- UDP does not say when the program is closed or not started yet: after 5 seconds of silence the application asks again.
- REAPER answers from another port than the one where it listens. The sender is therefore checked by its address, without its port.
- Not possible: Pro Tools with EUCON needs an agreement with Avid. Final Cut Pro has no such language. These keep HUI and shortcuts.

## Kernel defects found by the test, fixed in r48

- Removing our gadget also removed the device that Android watches (`android0`), because all of them have the number 0:0. Details in the [kernel documentation](https://github.com/Dok-T/android_kernel_lenovo_X605F/blob/4.19/docs/usb.md).
- The webcam announced 20 camera controls that nothing answers.
- An emulated CD stopped at 2.3 GB.

Found later, fixed in r51: two webcams crash the kernel (the groups of configfs are shared, solved in Linux 4.20), both have the same name (solved in Linux 5.19), and FunctionFS refuses the 17-byte descriptor of the controller for Xbox 360.

## Test

A 4.19 kernel in QEMU, with `dummy_hcd`: the same virtual machine is the tablet and the PC. 56 checks, 0 failure: 200 key strokes, mouse, caps lock light, CD drive, last block of a 4 GB image, drive in read and write, webcam in both sizes, sudden end of the application and of the daemon. 71 more, 0 failure, for the touchpad, the wheel and the graphics tablet.

The programs of a Linux desktop then looked at the same devices in that virtual machine (udev 255, libinput of Ubuntu 24.04):

device | udev | libinput
------:|:-----|:--------
graphics tablet | `ID_INPUT_TABLET=1`, 217 x 135 mm | capability `tablet`: pen near, tip, pressure, button, eraser
touchpad | `ID_INPUT_TOUCHPAD=1` | tap with 1 and 2 fingers, swipe with 3 and 4 fingers

The new modes have their own checks, 0 failure: both controllers with vibration, MIDI both ways, two webcams at once, sound both ways without a gap on the way to the speakers, sound and picture together.

Several tools at once, 0 failure: keyboard, touchpad, two webcams, sound, CD drive and network together, then seven other combinations one after the other. For the network: DHCP, 3000 wrong messages, a connection from the tablet to a program of the PC through table 97. The speed of the network is not measured: this virtual port is slow. With 15, 13, 11, 9, 7, 5 and 3 endpoints, something always starts. From 7 down, this needs a kernel after r52: before, a start that fails with a webcam leaves the port off, for ADB too.

Not tested with Windows.

`dummy_hcd` has no isochronous transfer: the test adds them to a private copy, never to this kernel. The application has 38 Robolectric tests, on SDK 28 and 29.

## Look for a problem

```bash
adb shell su -c 'ls /config/usb_gadget; cat /config/usb_gadget/*/UDC; cat /sys/class/udc/*/state'
```

`adb` over USB stops while a tool is on: use `adb` over Wi-Fi, or read the log afterwards.

```bash
adb logcat -d -s x605f_usbd X605FUsbTools
```
