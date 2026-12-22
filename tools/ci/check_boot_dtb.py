#!/usr/bin/env python3
"""Check that the device trees of the TB-X605F in a boot.img declare the system partition.

LineageOS 16.0 mounts /system only through the fstab of the device tree. Every device tree of
msm-id 351 (SDA450) must have it.

  tools/ci/check_boot_dtb.py boot.img
"""
import struct
import sys
import zlib


def properties(dtb):
    """Yield (node path, property name, value)."""
    off_struct, off_strings = struct.unpack_from(">II", dtb, 8)
    pos, path = off_struct, []
    while True:
        token = struct.unpack_from(">I", dtb, pos)[0]
        pos += 4
        if token == 1:
            end = dtb.index(b"\0", pos)
            path.append(dtb[pos:end].decode())
            pos = (end + 4) & ~3
        elif token == 2:
            path.pop()
        elif token == 3:
            size, name = struct.unpack_from(">II", dtb, pos)
            name = dtb[off_strings + name:dtb.index(b"\0", off_strings + name)].decode()
            yield "/".join(path) or "/", name, dtb[pos + 8:pos + 8 + size]
            pos = (pos + 8 + size + 3) & ~3
        elif token == 9:
            return
        elif token != 4:
            raise ValueError("damaged device tree")


def main():
    data = open(sys.argv[1], "rb").read()
    if data[:8] != b"ANDROID!":
        sys.exit("not a boot image")
    size, page = struct.unpack_from("<I", data, 8)[0], struct.unpack_from("<I", data, 36)[0]
    gz = zlib.decompressobj(31)
    gz.decompress(data[page:page + size])
    rest, found, bad = gz.unused_data, 0, 0
    while rest[:4] == b"\xd0\x0d\xfe\xed":
        total = struct.unpack_from(">I", rest, 4)[0]
        props = {(path, name): value for path, name, value in properties(rest[:total])}
        rest = rest[total:]
        ids = props.get(("/", "qcom,msm-id"), b"")
        if 351 not in struct.unpack(">%dI" % (len(ids) // 4), ids)[::2]:
            continue
        found += 1
        dev = props.get(("/firmware/android/fstab/system", "dev"), b"")
        ok = dev.rstrip(b"\0").endswith(b"/by-name/system")
        bad += not ok
        print(props.get(("/", "model"), b"?").rstrip(b"\0").decode(), "system:", "declared" if ok else "MISSING")
    if not found or bad:
        sys.exit("::error::the device trees of the tablet do not declare /system: nothing would mount it")


main()
