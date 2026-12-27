# CDs and DVDs in a USB drive

State: tested on a PC with a virtual drive, never on the tablet nor with a real drive. The drive goes on the OTG port, so it needs a kernel r48 or later. Many drives take more current than the tablet gives: use a powered hub or the power supply of the drive.

disc | where it appears | how
----:|:-----------------|:---
files (CD-ROM, DVD-ROM) | Files application, read-only, and all applications with the storage permission | `vold` patch
DVD video | the files (`VIDEO_TS`) as above. No player with menus. Nothing here decrypts a protected film | `vold` patch
audio CD | "CD player" application | `x605f_cdd` daemon
CD-Extra (music, then files) | the music only | `x605f_cdd` daemon

VLC for Android does not read a `VIDEO_TS` folder as a DVD, only an ISO image or a single `.VOB` file ([VideoLAN issue 2351](https://code.videolan.org/videolan/vlc-android/-/issues/2351)).

## Discs with files: `vold`

[`patches/system/vold/0001-CD-and-DVD-drives.patch`](../patches/system/vold/0001-CD-and-DVD-drives.patch). Without it, `Disk.cpp` ignores the block major 11 (`sr`), so a disc does nothing even with the kernel drivers.

1. The kernel sends a uevent when the disc changes. `init.qcom.rc` sets `/sys/module/block/parameters/events_dfl_poll_msecs` to 2000, so the kernel asks the drive every 2 seconds.
2. `Disk::readDisc()` opens the drive with `O_NONBLOCK`, which neither needs a disc nor locks the door, and reads `CDROM_DRIVE_STATUS` and `CDROM_DISC_STATUS`.
3. If the disc still spins up, a thread looks every 500 ms, for 30 seconds at most, then sends a `change` uevent to scan again.
4. A disc with ISO 9660 or UDF becomes a `PublicVolume`, mounted with `MS_RDONLY | MS_NODEV | MS_NOSUID | MS_NOEXEC | MS_NOATIME`. Its state is `kMountedReadOnly`.
5. A patch of `StorageManagerService` gives this volume the visible flag, as for a microSD card. By default, Android shows USB disks in the Files application only.

Choices that are not obvious:

- **Volume number.** `blkid` has no UUID for these file systems, and Android hides a volume without one. `DiscUuid()` makes one from an FNV-1a hash of 32 KiB at sector 16, plus the UDF descriptors that sector 256 points to, in the `XXXX-XXXX` format of FAT.
- **Size 0.** Reading the size opens the drive, which closes the tray that was just opened. And Android offers to format a disk that has a size but no volume, such as an audio CD.
- **Same disc, no second scan.** Drives report a new disc more than once. The volume stays when `DiscUuid()` gives the same number; otherwise Android would show a disc pulled out.
- **Mount options.** `iso9660` reads the modes in decimal, `udf` in octal. `overriderockperm` ignores the owners written on Rock Ridge discs.
- **Button of the drive.** The door is locked while the disc is mounted. The button gives `DISK_EJECT_REQUEST`: `Disk::eject()` unmounts, then opens the tray.
- Formatting and partitioning return `EROFS`.

## Audio CDs: `x605f_cdd`

[`cdplayer/daemon/x605f_cdd.c`](../cdplayer/daemon/x605f_cdd.c). The application sends one line to the `x605f_cdd` socket, the daemon answers and closes the connection. Each request has its own process, so the track list can be read while the music plays.

request | answer
-------:|:------
`T` | state, then for a disc with sound one line for each track: number, first sector, sectors, 1 for sound or 0 for files
`P start count` | the sound of these sectors: 44100 Hz, 16 bits little endian, stereo. 2352 bytes for a sector, 75 sectors for a second
`E` | `O` tray open, `B` disc in use, `X` refused

States of `T`: `N` no drive, `D` no disc, `W` the disc starts, `F` a disc without sound, `A` a disc with sound.

- **Reading**: `CDROMREADAUDIO`, 25 sectors at once (58,800 bytes), a third of a second.
- **Reserve**: 6 seconds of sound wait in the socket (`SO_SNDBUFFORCE`), for a scratch or a slow drive.
- **Scratch**: the block is read again sector by sector, each one twice at most, and an unreadable sector is replaced by silence.
- **Speed**: `CDROM_SELECT_SPEED` 8, to be quiet. Many drives ignore it.
- **CD-Extra**: 11,400 sectors separate the music from the files. They are taken off the length of the last music track.
- **Eject**: `O_EXCL` refuses a disc that `vold` has mounted. The kernel does not check this by itself.

The application (`org.lineageos.x605f.cdplayer`) plays in a foreground service: tracks, pause, seek, eject, media notification, audio focus, screen off, pause when the headphones are pulled out. "Previous" goes back to the start of the track after 3 seconds.

## Kernel

`BLK_DEV_SR`, `ISO9660_FS` with Joliet, `UDF_FS`, `CHR_DEV_SG`, and since r48 `CDROM_PKTCDVD` for rewritable discs. No application of the ROM writes discs.

## Test

QEMU with the 4.19 kernel, the real `vold` code of each Android version compiled with a small manager around it, and a virtual USB drive written with FunctionFS. 128 checks, 0 failure, 64 for each version: Joliet, Rock Ridge, DVD video, UDF, audio, scratch, mixed CD, slow start, eject button, cable pulled out. The application has 6 Robolectric tests, on SDK 28 and 29.

The test found four defects, all fixed before the first ROM: the tray closed by itself after an eject, a disc was scanned two or three times, a tap on another track resumed the old one, and the name of the active track was hard to read.

## Look for a problem

```bash
adb logcat -d -s vold x605f_cdd
```

```bash
adb shell su -c 'ls -lZ /dev/block/sr0; dmesg | grep -i -e "sr 0" -e cdrom -e "usb 1-"'
```
