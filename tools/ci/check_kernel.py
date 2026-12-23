#!/usr/bin/env python3
"""Stop when a boot image does not have the 4.19 kernel, or the command line that this kernel needs.

  tools/ci/check_kernel.py <boot.img or OTA zip> <Image.gz-dtb>
"""
import struct
import sys
import zipfile


def main():
    path = sys.argv[1]
    if zipfile.is_zipfile(path):
        with zipfile.ZipFile(path) as z:
            boot = z.read("boot.img")
    else:
        with open(path, "rb") as f:
            boot = f.read()
    with open(sys.argv[2], "rb") as f:
        wanted = f.read()
    errors = []
    if boot[:8] != b"ANDROID!":
        sys.exit("::error::no boot image")
    size, page = struct.unpack_from("<I", boot, 8)[0], struct.unpack_from("<I", boot, 36)[0]
    if boot[page:page + size] != wanted:
        errors.append("the kernel of the boot image is not the 4.19 kernel of prebuilt/")
    cmdline = (boot[64:576].rstrip(b"\0") + boot[608:1632].rstrip(b"\0")).decode().split()
    # No android_usb gadget in this kernel: neither ADB nor MTP without configfs
    if [a for a in cmdline if a.startswith("androidboot.usbconfigfs=")] != ["androidboot.usbconfigfs=true"]:
        errors.append("the command line does not have androidboot.usbconfigfs=true")
    for e in errors:
        print(f"::error::{e}")
    print("Kernel 4.19:", "wrong" if errors else f"checked, {size} bytes")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
