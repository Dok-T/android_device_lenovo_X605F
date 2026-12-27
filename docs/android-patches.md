# Patches of the Android sources

`tools/apply-patches.sh <Android tree>` applies every `patches/<project>/NNNN-name.patch`, in order, with `patch -p1 --fuzz=0`. A patch that does not apply exactly stops the build: the upstream file changed, so the patch must be read again. Each file explains itself in its header.

## On both versions

project | patch | why
-------:|:------|:---
`frameworks/base` | SystemUI, charging current and voltage | mA and V on the lock screen, read every 5 seconds, not with TalkBack
`frameworks/base` | face in `FingerprintService` (16.0) or `FaceService` (17.1) | `BiometricPrompt` can use the face
`frameworks/base` | power menu, restart to EDL | see [system.md](system.md#restart-to-edl)
`frameworks/base` | StorageManager, discs visible to apps | see [cd-dvd.md](cd-dvd.md)
`frameworks/base` | landscape by default | the rotation of our overlay was never read on a new installation, and one app in portrait turned the whole tablet for good
`system/vold` | CD and DVD drives | see [cd-dvd.md](cd-dvd.md)
`packages/apps/Settings` | list the face unlock with the screen locks | Android only lists its own methods
`packages/apps/Settings` | leave the face to the application | the pages of a real sensor would not work
`packages/apps/Settings` | start in landscape | the page shown while Android starts and the one that asks for the code of an encrypted tablet were always in portrait
`packages/apps/SetupWizard` | disable the wizard before going home | `ActivityNotFoundException` for `com.android.wizard.LOAD` at the end of the setup. LineageOS defect
`packages/apps/SetupWizard` | offer the face unlock | the page only shows for a known sensor
`packages/services/Telephony` | emergency dialer turns with the tablet | it was locked in portrait
FM radio (`hardware/qcom/fm` on 16.0, `vendor/qcom/opensource/fm-commonsys` on 17.1) | leave the foreground before deleting the channel | `SecurityException` when the radio goes off. Forbidden since Android 9
same | stay on the speakers with the headphones plugged in | the headphones are the antenna, and all sounds share one output of the codec
same | turn with the tablet | locked in portrait

## On 17.1 only: Lenovo libraries made for Android 9

The Lenovo libraries were built for Android 9. Android 10 changed the size or the order of structures that they share with the system.

project | patch | what broke without it
-------:|:------|:---------------------
`hardware/libhardware` | keep the Android 9 layout of `audio_stream_in` | Android 10 adds two functions in the middle. The audio service read `update_sink_metadata` at 0x64 instead of 0x5c and crashed at each recording. `system_server` waited for it and restarted every 102 seconds: boot loop
`hardware/interfaces` | call an Android 9 audio library; clear the buffer description | the same library, and a `flags` field that it does not fill
`frameworks/native` | keep the Android 9 size of `Parcel` | 104 bytes became 120. The library reserves 104 on its stack: `stack corruption detected` in `mm-pp-dpps`
`frameworks/base` | `idmap2` honours `requiredSystemPropertyName` | the overlay of the 4G model would also apply on the Wi-Fi model. Code of Android 11
`frameworks/base` | use WPA2 on a mixed network | see [system.md](system.md#wpa3-on-171)

A comparison of 256 C structures and 117 C++ classes between the two versions found one more: `GraphicBuffer`, 240 bytes then 264. Its only user, `libgpu_tonemapper.so`, is built from source instead.

## Change a patch

1. Get the exact file of the LineageOS branch.
2. Change it, make the patch with `diff -u`, and write the reason in the header.
3. Check it: `patch -p1 --fuzz=0 --dry-run`.
4. Compile at least the changed file. A full build takes one to two hours.
