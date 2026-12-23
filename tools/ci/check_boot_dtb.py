#!/usr/bin/env python3
"""Check that a boot.img has the device trees of the TB-X605F and of the TB-X605L, with the system partition.

LineageOS 17.1 mounts /system only through the fstab of the device tree. Every device tree
of the board <8 0> with msm-id 351 (SDA450, Wi-Fi TB-X605F) or 338 (SDM450, 4G TB-X605L) must have it.

  tools/ci/check_boot_dtb.py <boot.img or Image.gz-dtb>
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
    if data[:8] == b"ANDROID!":
        size, page = struct.unpack_from("<I", data, 8)[0], struct.unpack_from("<I", data, 36)[0]
        data = data[page:page + size]
    if data[:2] != bytes((0x1f, 0x8b)):
        sys.exit("neither a boot image nor an Image.gz-dtb")
    gz = zlib.decompressobj(31)
    gz.decompress(data)
    rest, found, bad = gz.unused_data, {351: 0, 338: 0}, 0
    while rest[:4] == b"\xd0\x0d\xfe\xed":
        total = struct.unpack_from(">I", rest, 4)[0]
        props = {(path, name): value for path, name, value in properties(rest[:total])}
        rest = rest[total:]
        ids = props.get(("/", "qcom,msm-id"), b"")
        chips = found.keys() & set(struct.unpack(">%dI" % (len(ids) // 4), ids)[::2])
        if not chips or props.get(("/", "qcom,board-id")) != struct.pack(">2I", 8, 0):
            continue
        for chip in chips:
            found[chip] += 1
        dev = props.get(("/firmware/android/fstab/system", "dev"), b"")
        ok = dev.rstrip(b"\0").endswith(b"/by-name/system")
        bad += not ok
        print(props.get(("/", "model"), b"?").rstrip(b"\0").decode(), "system:", "declared" if ok else "MISSING")
    if bad:
        sys.exit("::error::a device tree of the tablet does not declare /system: nothing would mount it")
    missing = [name for chip, name in ((351, "TB-X605F"), (338, "TB-X605L")) if not found[chip]]
    if missing:
        sys.exit("::error::no device tree for the " + " and the ".join(missing))


main()
